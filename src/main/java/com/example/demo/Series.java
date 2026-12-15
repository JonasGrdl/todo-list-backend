package com.example.demo;

import java.time.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class Series {
    private final TaskRepository tasks;
    private final Accounts accounts;
    private final Clock clock;

    Series(TaskRepository tasks, Accounts accounts, Clock clock) {
        this.tasks = tasks;
        this.accounts = accounts;
        this.clock = clock;
    }

    private LocalDate today() { return LocalDate.ofInstant(clock.instant(), TaskService.ZONE); }
    private LocalDate horizon() { return today().plusDays(89); }

    // Vorlage und Vorkommen nutzen dieselben Beziehungen. Listen-, Gruppen- und
    // Accountlöschung erfassen so auch noch nicht materialisierte Termine.
    private Task copy(Task from) {
        Task t = new Task();
        t.owner = from.owner;
        t.ownerId = from.ownerId;
        t.seriesId = from.seriesId;
        t.recurrence = from.recurrence;
        t.recurrenceAnchor = from.recurrenceAnchor;
        t.createdAt = t.updatedAt = clock.instant();
        applyFields(from, t, true);
        return t;
    }

    private void applyFields(Task from, Task to, boolean checklist) {
        to.name = from.name;
        to.description = from.description;
        to.priority = from.priority;
        to.team = from.team;
        to.teamId = from.teamId;
        to.category = from.category;
        to.categoryId = from.categoryId;
        to.location = from.location;
        to.latitude = from.latitude;
        to.longitude = from.longitude;
        to.dueTime = from.dueTime;
        to.updatedAt = clock.instant();
        if (checklist) {
            to.subtasks.clear();
            for (Subtask s : from.subtasks) to.subtasks.add(new Subtask(s.title, s.done));
        }
    }

    private LocalDate next(Task template, LocalDate slot) {
        return Recurrence.next(template.recurrence, template.recurrenceAnchor, slot, slot);
    }

    Task start(Task first, LocalDate until, Integer count, UUID requestId) {
        if (until != null && (count != null || until.isBefore(first.dueDate) || until.isAfter(TaskService.MAX_DUE)))
            throw new ApiError(400, "Bitte wähle ein gültiges Serienende ab dem ersten Termin.");
        if (count != null && first.dueDate.plus(count - 1L, Recurrence.unitOf(first.recurrence)).isAfter(TaskService.MAX_DUE))
            throw new ApiError(400, "Die Serie reicht über das Jahr 2200 hinaus.");
        first.seriesId = UUID.randomUUID();
        first.slotDate = first.dueDate;
        Task template = copy(first);
        template.seriesTemplate = true;
        template.requestId = requestId;
        template.dueDate = first.dueDate;
        boolean open = count == null && until == null;
        if (open && first.dueDate.isAfter(horizon()) && first.id == null) {
            template.nextSlot = first.dueDate;
            return tasks.save(template);
        }
        tasks.save(first);
        template.nextSlot = next(template, first.dueDate);
        if (open && template.nextSlot.isBefore(today()))
            template.nextSlot = next(template, today().minusDays(1));
        tasks.save(template);
        generate(template, open ? horizon() : until, count == null ? null : count - 1);
        if (!open) template.nextSlot = null;
        return first;
    }

    private void generate(Task template, LocalDate end, Integer remaining) {
        while (template.nextSlot != null && (remaining == null || remaining > 0)
                && (end == null || !template.nextSlot.isAfter(end))) {
            if (template.nextSlot.isAfter(TaskService.MAX_DUE)) {
                if (remaining != null) throw new ApiError(400, "Die Serie reicht über das Jahr 2200 hinaus.");
                template.nextSlot = null;
                break;
            }
            Task item = copy(template);
            long shift = template.shiftDays == null ? 0 : template.shiftDays;
            item.dueDate = template.nextSlot;
            item.slotDate = item.dueDate.minusDays(shift);
            tasks.save(item);
            template.nextSlot = next(template, item.slotDate).plusDays(shift);
            if (remaining != null) remaining--;
        }
    }

    // Ein Cursor pro Serie. Die Kontosperre serialisiert Auffüllen, POST-Wiederholungen,
    // Änderungen und Löschungen, auch auf mehreren Serverinstanzen.
    @Transactional
    public void replenish(UUID owner) {
        if (accounts.lock(owner).isEmpty()) return;
        for (Task t : tasks.pending(owner, horizon())) {
            if (t.seriesId == null) {
                if (t.recurrenceAnchor == null) t.recurrenceAnchor = t.dueDate;
                start(t, null, null, null);
            } else generate(t, horizon(), null);
        }
    }

    void updateFollowing(Task current, LocalDate previous, boolean checklist, boolean status) {
        long days = java.time.temporal.ChronoUnit.DAYS.between(previous, current.dueDate);
        for (Task t : tasks.findBySeriesIdOrderBySlotDate(current.seriesId)) {
            if (t.slotDate != null && !t.slotDate.isAfter(current.slotDate)) continue;
            applyFields(current, t, checklist);
            if (status && t.slotDate != null) t.done = current.done;
            if (days != 0 && t.slotDate == null && t.nextSlot != null) {
                t.shiftDays = (t.shiftDays == null ? 0 : t.shiftDays) + days;
                t.nextSlot = t.nextSlot.plusDays(days);
                generate(t, horizon(), null);
            } else if (days != 0 && t.slotDate != null) {
                t.dueDate = t.dueDate.plusDays(days);
                if (t.dueDate.isAfter(TaskService.MAX_DUE) || t.dueDate.isBefore(TaskService.MIN_DUE))
                    throw new ApiError(400, "Die verschobene Serie liegt außerhalb von 1900–2200.");
            }
        }
    }

    void truncate(Task current) {
        for (Task t : tasks.findBySeriesIdOrderBySlotDate(current.seriesId)) {
            if (t.slotDate == null) t.nextSlot = null;
            else if (!t.slotDate.isBefore(current.slotDate)) tasks.delete(t);
        }
    }
}
