package com.example.demo;

import jakarta.persistence.*;
import java.time.*;

@Entity
public class Task {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "owner_id", updatable = false)
    Account owner;
    String name;
    // The existing Render schema requires both legacy columns on writes.
    private String title;
    private String status;

    @Column(length = 2000)
    String description;
    boolean done;
    @Convert(converter = TaskPriorityConverter.class)
    String priority;
    LocalDate dueDate;
    Instant createdAt;
    Instant updatedAt;

    String statusFromDone() {
        return done ? "erledigt" : "offen";
    }

    @PrePersist @PreUpdate
    void synchronizeLegacyColumns() {
        title = name;
        status = done ? "DONE" : "OPEN";
    }
}
