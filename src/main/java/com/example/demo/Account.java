package com.example.demo;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "todo_account")
class Account {
    @Id @GeneratedValue(strategy = GenerationType.UUID)
    UUID id;
    @Column(nullable = false, unique = true, updatable = false, length = 254)
    String email;
    @Column(nullable = false)
    String displayName;
    @Column(nullable = false)
    String passwordHash;
    boolean verified;
    Instant lastAttempt;
    Instant windowStart;
    int attempts;
    /** Zähler für Passwortwechsel; bewusst nullable (null = 0), weil die Spalte in bestehenden Datenbanken neu entsteht (ddl-auto=update). */
    Long credentialsVersion;
    /** Erinnerungen an fällige Aufgaben; bewusst nullable (null = aus), weil die Spalte in bestehenden Datenbanken neu entsteht (ddl-auto=update). */
    Boolean notificationsEnabled;
}
