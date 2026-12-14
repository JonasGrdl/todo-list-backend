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
                 @Pattern(regexp="daily|weekly|monthly|yearly") String recurrence,
                 @Valid @Size(max=50) List<SubtaskDraft> subtasks,
                 // Ort als Freitext, höchstens 200 Zeichen. Koordinaten: Breite -90..90, Länge -180..180 Grad.
                 @Size(max=200) String location,
                 @DecimalMin("-90") @DecimalMax("90") Double latitude,
                 @DecimalMin("-180") @DecimalMax("180") Double longitude) {}
    /** Eingabe eines Untertasks; Titel nicht leer und höchstens 120 Zeichen; done fehlt = false (Boolean, da fehlende Primitive in Records null ergeben). */
    record SubtaskDraft(@NotBlank @Size(max=120) String title, Boolean done) {}
    record SubtaskView(String title, boolean done) {}
    record View(long id, String name, String description, String priority, String status, boolean done,
                LocalDate dueDate, Instant createdAt, Instant updatedAt, Long categoryId,
                String recurrence, Instant lastCompletedAt, List<SubtaskView> subtasks,
                String location, Double latitude, Double longitude) {
        View(Task t) {
            this(t.id, t.name, t.description, t.priority, t.done ? "erledigt" : "offen", t.done,
                    t.dueDate, t.createdAt, t.updatedAt, t.categoryId, t.recurrence, t.lastCompletedAt,
                    t.subtasks.stream().map(s -> new SubtaskView(s.title, s.done)).toList(),
                    t.location, t.latitude, t.longitude);
        }
    }
    /** Zeitzone für "heute": Termine sind Kalendertage in Deutschland, nicht in UTC. */
    static final ZoneId ZONE = ZoneId.of("Europe/Berlin");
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
    /**
     * Lädt eine Aufgabe zum Ändern mit Schreibsperre und prüft erst danach den Besitzer. Existiert die Aufgabe
     * nicht oder gehört sie jemand anderem, kommt in beiden Fällen dasselbe 404 (keine Information über fremde IDs).
     * Die Prüfung läuft über findByIdAndOwner_Id; die Aufgabe liegt schon im Persistence-Context, es ist dasselbe
     * Objekt. (t.owner direkt zu lesen wäre ein LAZY-Proxy, dessen Feld id leer ist.)
     */
    private Task lockedOwned(UUID owner, long id) {
        Task t = tasks.lock(id).orElseThrow(() -> new ApiError(404, "Aufgabe nicht gefunden."));
        owned(owner, id);
        return t;
    }
    public List<View> list(UUID owner) { return tasks.findByOwner_Id(owner).stream().map(View::new).toList(); }
    public View get(UUID owner, long id) { return new View(owned(owner, id)); }
    public View save(UUID owner, Long id, Draft d) {
        // Update: erst sperren, dann alte Werte lesen (sonst könnten zwei Abschlüsse gleichzeitig denselben alten Stand sehen)
        Task t = id == null ? new Task() : lockedOwned(owner, id);
        boolean isNew = id == null;
        boolean wasDone = t.done;
        String oldRule = t.recurrence;
        LocalDate oldDue = t.dueDate;
        // Regel 1: Wiederholung ohne Fälligkeitsdatum ergibt keinen Sinn
        if (d.recurrence() != null && d.dueDate() == null) {
            throw new ApiError(400, "Wiederholende Aufgaben brauchen ein Fälligkeitsdatum.");
        }
        boolean wantsDone = d.status() == null ? Boolean.TRUE.equals(d.done()) : "erledigt".equals(d.status());
        // Regel 3: Abschluss einer offenen wiederholenden Aufgabe schiebt den Termin weiter
        boolean rollForward = !isNew && !wasDone && wantsDone && d.recurrence() != null;
        if (rollForward && !d.dueDate().equals(oldDue)) {
            // Der Client kennt einen veralteten Stand (z. B. Doppelklick): nichts speichern. Die Transaktion wird
            // zurückgerollt, weil ApiError eine RuntimeException ist; es wurde bis hierhin nichts verändert.
            throw new ApiError(409, "Die Aufgabe wurde inzwischen geändert. Bitte lade die Liste neu.");
        }
        t.updatedAt = clock.instant();
        if (id == null) {
            t.owner = accounts.getReferenceById(owner);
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
        if (rollForward) {
            // Aufgabe bleibt offen, der Termin springt zum nächsten Tag der Regel; "heute" nach Berliner Zeit
            LocalDate today = LocalDate.ofInstant(clock.instant(), ZONE);
            t.done = false;
            t.dueDate = Recurrence.next(d.recurrence(), t.recurrenceAnchor, oldDue, today);
            for (Subtask s : t.subtasks) s.done = false;
            t.lastCompletedAt = clock.instant();
        }
        // View innerhalb der Transaktion bauen (open-in-view=false): die Untertasks sind LAZY.
        return new View(tasks.save(t));
    }
    public void delete(UUID owner, long id) { tasks.delete(owned(owner, id)); }
}
