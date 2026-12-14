package com.example.demo;

import jakarta.persistence.*;
import java.time.Instant;

/**
 * Eine Liste (Kategorie) eines Nutzers, zum Beispiel "Uni" oder "Privat".
 * Jede Liste gehört genau einem Account; fremde Listen sind für andere nicht sichtbar.
 * Die Tabelle heißt todo_category, weil "category" in keiner Datenbank als Name reserviert ist.
 */
@Entity
@Table(name = "todo_category")
class Category {
    // Technische ID, die die Datenbank beim Anlegen vergibt (Auto-Increment).
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;
    // Besitzer der Liste. LAZY heißt: der Account wird erst geladen, wenn man ihn wirklich braucht.
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_id", nullable = false, updatable = false)
    Account owner;
    // Anzeigename der Liste, höchstens 60 Zeichen.
    @Column(nullable = false, length = 60)
    String name;
    Instant createdAt;
}
