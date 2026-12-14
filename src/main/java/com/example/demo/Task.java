package com.example.demo;

import jakarta.persistence.*;
import java.time.*;

@Entity
public class Task {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "owner_id", updatable = false)
    Account owner;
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
    String priority;
    LocalDate dueDate;
    Instant createdAt;
    Instant updatedAt;
}
