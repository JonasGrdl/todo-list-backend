package com.example.demo;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

/**
 * Mitgliedschaft (oder offene Einladung) einer Person in einer Gruppe.
 * Pro Gruppe und E-Mail-Adresse gibt es höchstens einen Eintrag (Unique-Constraint). Eine Einladung
 * hängt an der E-Mail-Adresse, nicht am Account: So verraten wir nie, ob es die Adresse als
 * Account gibt. Erst bei der Annahme wird der Account eingetragen.
 */
@Entity
@Table(name = "todo_membership", uniqueConstraints = @UniqueConstraint(columnNames = {"team_id", "email"}),
        indexes = {@Index(name = "idx_membership_account", columnList = "account_id"),
                   @Index(name = "idx_membership_email", columnList = "email")})
class Membership {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "team_id", nullable = false)
    Team team;
    // Spiegel-Spalte (siehe Team.ownerId): sicher lesbar, auch wenn team ein Proxy ist.
    @Column(name = "team_id", insertable = false, updatable = false)
    Long teamId;
    // Leer, solange die Einladung nicht angenommen wurde.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "account_id")
    Account account;
    @Column(name = "account_id", insertable = false, updatable = false)
    UUID accountId;
    // Normalisiert (klein geschrieben, ohne Leerzeichen), genau wie bei Account.
    @Column(nullable = false, length = 254)
    String email;
    // "owner" oder "member"
    @Column(nullable = false, length = 10)
    String role;
    // "invited" oder "active"
    @Column(nullable = false, length = 10)
    String status;
    Instant invitedAt;
}
