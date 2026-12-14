package com.example.demo;

import java.time.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

@Service
@Transactional
class TaskService {
    record Draft(@NotBlank @Size(max=120) String name, @Size(max=2000) String description,
                 @Pattern(regexp="niedrig|mittel|hoch") String priority,
                 @Pattern(regexp="offen|erledigt") String status, LocalDate dueDate, Boolean done, Long categoryId,
                 @Valid @Size(max=50) List<SubtaskDraft> subtasks) {}
    /** Eingabe eines Untertasks; Titel nicht leer und höchstens 120 Zeichen; done fehlt = false (Boolean, da fehlende Primitive in Records null ergeben). */
    record SubtaskDraft(@NotBlank @Size(max=120) String title, Boolean done) {}
    record SubtaskView(String title, boolean done) {}
    record View(long id, String name, String description, String priority, String status, boolean done,
                LocalDate dueDate, Instant createdAt, Instant updatedAt, Long categoryId,
                List<SubtaskView> subtasks) {
        View(Task t) {
            this(t.id, t.name, t.description, t.priority, t.done ? "erledigt" : "offen", t.done,
                    t.dueDate, t.createdAt, t.updatedAt, t.categoryId,
                    t.subtasks.stream().map(s -> new SubtaskView(s.title, s.done)).toList());
        }
    }
    private final TaskRepository tasks;
    private final Accounts accounts;
    private final Categories categories;
    private final Clock clock;
    TaskService(TaskRepository tasks, Accounts accounts, Categories categories, Clock clock) {
        this.categories = categories;
        this.tasks = tasks;
        this.accounts = accounts;
        this.clock = clock;
    }
    private Task owned(UUID owner, long id) {
        return tasks.findByIdAndOwner_Id(id, owner).orElseThrow(() -> new ApiError(404, "Aufgabe nicht gefunden."));
    }
    public List<View> list(UUID owner) { return tasks.findByOwner_Id(owner).stream().map(View::new).toList(); }
    public View get(UUID owner, long id) { return new View(owned(owner, id)); }
    public View save(UUID owner, Long id, Draft d) {
        Task t = id == null ? new Task() : owned(owner, id);
        t.updatedAt = clock.instant();
        if (id == null) {
            t.owner = accounts.getReferenceById(owner);
            t.createdAt = t.updatedAt;
        }
        t.name = d.name().strip();
        t.description = d.description() == null ? "" : d.description();
        t.priority = d.priority() == null ? "mittel" : d.priority();
        t.done = d.status() == null ? Boolean.TRUE.equals(d.done()) : "erledigt".equals(d.status());
        t.dueDate = d.dueDate();
        // Liste zuordnen: null = keine Liste (volle Ersetzung). Sonst nur eigene Listen; fremde oder
        // unbekannte ID -> 400, damit man fremde IDs nicht erraten kann. Beziehung und Spiegelfeld gemeinsam setzen.
        if (d.categoryId() == null) {
            t.category = null;
            t.categoryId = null;
        } else {
            t.category = categories.findByIdAndOwner_Id(d.categoryId(), owner)
                    .orElseThrow(() -> new ApiError(400, "Liste nicht gefunden."));
            t.categoryId = d.categoryId();
        }
        // Untertasks vollständig ersetzen. Die vorhandene Collection wird geleert und neu befüllt (nicht neu
        // zugewiesen), sonst würde Hibernate bei verwalteten Entities Probleme mit der ersetzten Collection melden.
        // null = keine Untertasks. Titel werden getrimmt; danach leer oder zu lang -> 400.
        t.subtasks.clear();
        if (d.subtasks() != null) {
            for (SubtaskDraft sd : d.subtasks()) {
                String title = sd.title() == null ? "" : sd.title().strip();
                if (title.isEmpty() || title.length() > 120) throw new ApiError(400, "Ungültiger Untertask.");
                t.subtasks.add(new Subtask(title, Boolean.TRUE.equals(sd.done())));
            }
        }
        // View innerhalb der Transaktion bauen (open-in-view=false): die Untertasks sind LAZY.
        return new View(tasks.save(t));
    }
    public void delete(UUID owner, long id) { tasks.delete(owned(owner, id)); }
}
