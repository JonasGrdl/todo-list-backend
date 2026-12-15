package com.example.demo;

import jakarta.persistence.*;
import java.time.*;
import java.util.*;
import org.hibernate.annotations.BatchSize;

@Entity
// Indizes auf den Fremdschlüsselspalten: Sichtbarkeitsabfragen filtern nach Besitzer, Gruppe und Liste.
@Table(name = "task", uniqueConstraints = {
        @UniqueConstraint(name="uq_task_slot", columnNames={"series_id","slot_date"}),
        @UniqueConstraint(name="uq_task_request", columnNames={"owner_id","request_id"})}, indexes = {
        @Index(name = "idx_task_owner", columnList = "owner_id"),
        @Index(name = "idx_task_team", columnList = "team_id"),
        @Index(name = "idx_task_category", columnList = "category_id")})
public class Task {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "owner_id", updatable = false)
    Account owner;
    // Nur-Lese-Spiegel von owner_id (LAZY-Proxy-Falle, siehe categoryId). Wird beim Anlegen vom Service
    // mitgesetzt, damit "mine" auch direkt nach dem Speichern stimmt.
    @Column(name = "owner_id", insertable = false, updatable = false)
    UUID ownerId;
    // Gruppe, mit der die Aufgabe geteilt ist (optional, null = nicht geteilt). LAZY; die Spalte ist nullable,
    // damit ddl-auto=update sie auch bei Bestandsdaten anlegen kann.
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "team_id")
    Team team;
    // Nur-Lese-Spiegel von team_id; geschrieben wird nur über "team" (der Service setzt beides).
    @Column(name = "team_id", insertable = false, updatable = false)
    Long teamId;
    // Liste, zu der die Aufgabe gehört (optional). LAZY, damit die Liste nicht bei jeder Aufgabe mitgeladen wird.
    // Die Spalte category_id ist bewusst nullable: ddl-auto=update muss sie auch bei Bestandsdaten anlegen können.
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "category_id")
    Category category;
    // Nur-Lese-Spiegel derselben Spalte. Grund: bei einer LAZY-Beziehung ist t.category ein Proxy,
    // dessen id man nicht sicher auslesen kann. Geschrieben wird nur über "category".
    @Column(name = "category_id", insertable = false, updatable = false)
    Long categoryId;
    String name;
    @Column(length = 2000)
    String description;
    boolean done;
    @Convert(converter = TaskPriorityConverter.class)
    String priority;
    // Bestehende Render-Tabellen verlangen auch diese Spalten beim Schreiben.
    private String title;
    private String status;
    @PrePersist @PreUpdate
    void synchronizeLegacyColumns() {
        title = name;
        status = done ? "DONE" : "OPEN";
    }
    LocalDate dueDate;
    String dueTime;
    UUID seriesId;
    // Unveränderlicher Serientermin, auch wenn ein einzelnes Vorkommen verschoben wird.
    LocalDate slotDate;
    // Nur interne Vorlagen tragen den Cursor des nächsten noch nicht erzeugten Termins.
    Boolean seriesTemplate;
    UUID requestId;
    LocalDate nextSlot;
    // Verschiebung der zukünftigen Fälligkeiten relativ zum ursprünglichen Serienraster.
    Long shiftDays;
    // Wiederholungsregel (daily|weekly|monthly|yearly), null = keine Wiederholung. Alle drei neuen Spalten sind
    // bewusst nullable, damit ddl-auto=update sie auch bei Bestandsdaten anlegen kann.
    String recurrence;
    // Startdatum der Regel; von hier aus werden alle Termine berechnet (siehe Recurrence.next). Bleibt intern.
    LocalDate recurrenceAnchor;
    // Zeitpunkt des letzten Abschlusses einer wiederholenden Aufgabe
    Instant lastCompletedAt;
    // Optionaler Ort als Freitext (höchstens 200 Zeichen). Null = kein Ort. Nullable, damit ddl-auto=update
    // die Spalte auch bei Bestandsdaten anlegen kann.
    @Column(length = 200)
    String location;
    // Optionale Koordinaten in Grad (Breite, Länge). Wrapper-Typen (Double statt double), damit "keine
    // Koordinate" als null gespeichert werden kann. Es gilt immer: beide gesetzt oder beide null.
    Double latitude;
    Double longitude;
    Instant createdAt;
    Instant updatedAt;
    // Untertasks: eigene Tabelle task_subtask, Reihenfolge bleibt über die Spalte "position" erhalten.
    // BatchSize: beim Laden mehrerer Aufgaben werden die Untertasks gebündelt (je 50 Aufgaben eine Abfrage)
    // statt pro Aufgabe einzeln (N+1-Problem).
    @ElementCollection
    @CollectionTable(name = "task_subtask", joinColumns = @JoinColumn(name = "task_id"))
    @OrderColumn(name = "position")
    @BatchSize(size = 50)
    List<Subtask> subtasks = new ArrayList<>();
}
