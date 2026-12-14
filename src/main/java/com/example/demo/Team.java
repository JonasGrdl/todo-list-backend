package com.example.demo;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

/**
 * Eine Gruppe (zum Beispiel "Familie" oder "WG"). Sie heißt im Code Team, weil GROUP in SQL
 * reserviert ist. Jede Gruppe gehört genau einer Leitung (owner). Die Tabelle ist neu, deshalb
 * darf sie nullable = false nutzen (nur bei bestehenden Tabellen ist das verboten).
 */
@Entity
@Table(name = "todo_team")
class Team {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;
    // Leitung der Gruppe. LAZY: der Account wird nur geladen, wenn man ihn wirklich braucht.
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_id", nullable = false, updatable = false)
    Account owner;
    // Spiegel-Spalte: Bei einem LAZY-Proxy liefert owner.id wegen Feldzugriff keinen sicheren Wert.
    // Dieses Feld liest dieselbe Spalte nur lesend; der Service setzt Beziehung und Spiegel zusammen.
    @Column(name = "owner_id", insertable = false, updatable = false)
    UUID ownerId;
    @Column(nullable = false, length = 60)
    String name;
    Instant createdAt;
}
