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
                 @Pattern(regexp="offen|erledigt") String status, LocalDate dueDate, Boolean done, Long categoryId, Long teamId,
                 @Pattern(regexp="daily|weekly|monthly|yearly") String recurrence,
                 @Size(max=50) List<@NotNull @Valid SubtaskDraft> subtasks,
                 // Ort als Freitext, höchstens 200 Zeichen. Koordinaten: Breite -90..90, Länge -180..180 Grad.
                 @Size(max=200) String location,
                 @DecimalMin("-90") @DecimalMax("90") Double latitude,
                 @DecimalMin("-180") @DecimalMax("180") Double longitude,
                 @Pattern(regexp="([01][0-9]|2[0-3]):[0-5][0-9]") String dueTime,
                 LocalDate recurrenceUntil, @Min(1) Integer recurrenceCount, Boolean following, UUID requestId) {}
    /** Eingabe eines Untertasks; Titel nicht leer und höchstens 120 Zeichen; done fehlt = false (Boolean, da fehlende Primitive in Records null ergeben). */
    record SubtaskDraft(@NotBlank @Size(max=120) String title, Boolean done) {}
    record SubtaskView(String title, boolean done) {}
    record View(long id, String name, String description, String priority, String status, boolean done,
                LocalDate dueDate, Instant createdAt, Instant updatedAt, Long categoryId,
                String recurrence, Instant lastCompletedAt, List<SubtaskView> subtasks,
                String location, Double latitude, Double longitude,
                Long teamId, String teamName, boolean mine, String dueTime, UUID seriesId) {
        // categoryId nur für den Ersteller: Listen sind privat und gehören nicht in fremde Antworten.
        View(Task t, UUID me, Map<Long, String> teamNames) {
            this(t.id, t.name, t.description, t.priority, t.done ? "erledigt" : "offen", t.done,
                    t.dueDate, t.createdAt, t.updatedAt, me.equals(t.ownerId) ? t.categoryId : null, t.recurrence, t.lastCompletedAt,
                    t.subtasks.stream().map(s -> new SubtaskView(s.title, s.done)).toList(),
                    t.location, t.latitude, t.longitude,
                    t.teamId, t.teamId == null ? null : teamNames.get(t.teamId), me.equals(t.ownerId), t.dueTime, t.seriesId);
        }
    }
    /** Zeitzone für "heute": Termine sind Kalendertage in Deutschland, nicht in UTC. */
    static final ZoneId ZONE = ZoneId.of("Europe/Berlin");
    static final LocalDate MIN_DUE = LocalDate.of(1900, 1, 1);
    static final LocalDate MAX_DUE = LocalDate.of(2200, 12, 31);
    private final TaskRepository tasks;
    private final Accounts accounts;
    private final Categories categories;
    private final Clock clock;
    private final Teams teams;
    private final Memberships memberships;
    private final Series series;
    TaskService(Series series, TaskRepository tasks, Accounts accounts, Categories categories, Clock clock,
                Teams teams, Memberships memberships) {
        this.series = series;
        this.teams = teams;
        this.memberships = memberships;
        this.categories = categories;
        this.tasks = tasks;
        this.accounts = accounts;
        this.clock = clock;
    }
    /** Sichtbare Aufgabe (eigene oder aktive Gruppe), sonst 404 - für Fremde und Nichtexistente gleich. */
    private Task visible(UUID me, long id) {
        return tasks.findVisible(id, me).orElseThrow(() -> new ApiError(404, "Aufgabe nicht gefunden."));
    }
    private Task lockedVisible(UUID me, long id) {
        UUID owner = tasks.visibleOwner(id, me).orElseThrow(() -> new ApiError(404, "Aufgabe nicht gefunden."));
        accounts.lock(owner).orElseThrow();
        return visible(me, id);
    }
    // Namen der Gruppen des Aufrufers in einer Abfrage. unproxy: Task.team-Proxys liegen evtl. schon im
    // Persistence-Context, auf ihnen wäre der Feldzugriff leer.
    private Map<Long, String> teamNames(UUID me) {
        List<Long> ids = memberships.findByAccountIdAndStatus(me, "active").stream().map(m -> m.teamId).toList();
        Map<Long, String> names = new HashMap<>();
        if (ids.isEmpty()) return names;
        for (Team t : teams.findAllById(ids)) {
            Team real = (Team) org.hibernate.Hibernate.unproxy(t);
            names.put(real.id, real.name);
        }
        return names;
    }
    @Transactional(readOnly = true)
    public List<View> list(UUID me) {
        Map<Long, String> names = teamNames(me);
        return tasks.findVisible(me).stream().map(t -> new View(t, me, names)).toList();
    }
    @Transactional(readOnly = true)
    public View get(UUID me, long id) { return new View(visible(me, id), me, teamNames(me)); }
    public View save(UUID owner, Long id, Draft d) {
        // Fälligkeitsdatum begrenzen, damit die Wiederholungsrechnung nicht überläuft (vor jeder weiteren Logik).
        if (d.dueDate() != null && (d.dueDate().isBefore(MIN_DUE) || d.dueDate().isAfter(MAX_DUE))) {
            throw new ApiError(400, "Das Fälligkeitsdatum muss zwischen 1900 und 2200 liegen.");
        }
        if (d.dueTime() != null && d.dueDate() == null)
            throw new ApiError(400, "Eine Uhrzeit braucht ein Datum.");
        if (d.recurrence() == null && (d.recurrenceUntil() != null || d.recurrenceCount() != null))
            throw new ApiError(400, "Bitte wähle eine Wiederholung.");
        if (id == null && d.requestId() != null) {
            accounts.lock(owner).orElseThrow();
            var existing = tasks.findByOwnerIdAndRequestId(owner, d.requestId());
            if (existing.isPresent()) {
                Task template = existing.get();
                Task first = tasks.findBySeriesIdOrderBySlotDate(template.seriesId).stream()
                        .filter(item -> item.slotDate != null).findFirst().orElse(template);
                return new View(first, owner, teamNames(owner));
            }
        }
        // Update: erst sperren, dann alte Werte lesen (sonst könnten zwei Abschlüsse gleichzeitig denselben alten Stand sehen)
        Task t = id == null ? new Task() : lockedVisible(owner, id);
        boolean isNew = id == null;
        // Nur der Ersteller ändert Gruppe und Liste; neue Aufgaben gehören immer dem Aufrufer.
        boolean creator = isNew || owner.equals(t.ownerId);
        boolean wasDone = t.done;
        String oldRule = t.recurrence;
        LocalDate oldDue = t.dueDate;
        // Regel 1: Wiederholung ohne Fälligkeitsdatum ergibt keinen Sinn
        if (d.recurrence() != null && d.dueDate() == null) {
            throw new ApiError(400, "Wiederholende Aufgaben brauchen ein Fälligkeitsdatum.");
        }
        boolean wantsDone = d.status() == null ? Boolean.TRUE.equals(d.done()) : "erledigt".equals(d.status());
        boolean following = Boolean.TRUE.equals(d.following()) && t.seriesId != null;
        if (following && (!creator || !Objects.equals(oldRule, d.recurrence())))
            throw new ApiError(400, "Nur der Ersteller kann die Serie mit gleicher Wiederholung ändern.");
        if (t.seriesId != null && d.recurrence() != null && !Objects.equals(oldRule, d.recurrence()))
            throw new ApiError(400, "Bitte lege für einen anderen Rhythmus eine neue Serie an.");
        var previousSteps = t.subtasks.stream().map(s -> new SubtaskView(s.title, s.done)).toList();
        t.dueTime = d.dueTime();
        t.updatedAt = clock.instant();
        if (id == null) {
            t.owner = accounts.getReferenceById(owner);
            t.ownerId = owner;
            t.createdAt = t.updatedAt;
        }
        t.name = d.name().strip();
        t.description = d.description() == null ? "" : d.description();
        t.priority = d.priority() == null ? "mittel" : d.priority();
        t.done = wantsDone;
        t.dueDate = d.dueDate();
        // Standort: Leerzeichen am Rand weg. Leer oder nur Leerzeichen heißt "kein Ort" (null).
        // Die Länge von höchstens 200 Zeichen prüft schon @Size am Draft.
        t.location = d.location() == null || d.location().isBlank() ? null : d.location().strip();
        // Koordinaten nur paarweise: entweder beide Werte oder keiner.
        if ((d.latitude() == null) != (d.longitude() == null)) {
            throw new ApiError(400, "Bitte gib Breiten- und Längengrad gemeinsam an.");
        }
        // NaN und Unendlich sind keine Koordinaten. Die Bereichsprüfung am Draft lässt sie je nach
        // Eingabe durch, deshalb hier ausdrücklich ablehnen.
        if ((d.latitude() != null && !Double.isFinite(d.latitude()))
                || (d.longitude() != null && !Double.isFinite(d.longitude()))) {
            throw new ApiError(400, "Ungültige Koordinaten.");
        }
        t.latitude = d.latitude();
        t.longitude = d.longitude();
        // Regel 2: Anker neu setzen bei Neuanlage, Regeländerung oder manueller Terminänderung; ohne Regel kein Anker.
        // Defensiv: fehlt der Anker trotz Regel, gilt das gespeicherte Datum.
        t.recurrence = d.recurrence();
        if (d.recurrence() == null) {
            t.recurrenceAnchor = null;
        } else if (isNew || !d.recurrence().equals(oldRule) || !d.dueDate().equals(oldDue)) {
            t.recurrenceAnchor = d.dueDate();
        } else if (t.recurrenceAnchor == null) {
            t.recurrenceAnchor = oldDue;
        }
        if (creator) {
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
            // Teilen: null = nicht geteilt. Sonst nur mit einer Gruppe, in der man aktives Mitglied ist;
            // alles andere -> 400 (verrät nicht, ob die Gruppe existiert).
            if (d.teamId() == null) {
                t.team = null;
                t.teamId = null;
            } else {
                memberships.findByTeamIdAndAccountIdAndStatus(d.teamId(), owner, "active")
                        .orElseThrow(() -> new ApiError(400, "Gruppe nicht gefunden."));
                t.team = teams.getReferenceById(d.teamId());
                t.teamId = d.teamId();
            }
        }
        // Nicht-Ersteller: teamId und categoryId aus dem Draft werden ignoriert, die alten Werte bleiben.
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
        if (t.done && !wasDone && t.recurrence != null) t.lastCompletedAt = clock.instant();
        if (t.recurrence != null && t.seriesId == null) {
            t = series.start(t, d.recurrenceUntil(), d.recurrenceCount(), isNew ? d.requestId() : null);
        } else if (following) {
            boolean changed = !previousSteps.equals(t.subtasks.stream().map(s -> new SubtaskView(s.title, s.done)).toList());
            series.updateFollowing(t, oldDue, changed, wasDone != t.done);
        } else if (t.recurrence == null) {
            t.seriesId = null;
            t.slotDate = null;
        }
        return new View(tasks.save(t), owner, teamNames(owner));
    }
    public void delete(UUID owner, long id, boolean following) {
        Task t = lockedVisible(owner, id);
        if (!owner.equals(t.ownerId)) throw new ApiError(403, "Nur wer die Aufgabe erstellt hat, darf sie löschen.");
        if (following && t.seriesId != null) series.truncate(t);
        else tasks.delete(t);
    }
}
