package com.example.demo;

import jakarta.persistence.LockModeType;
import java.util.*;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

/** Datenbankzugriff für Gruppen. */
interface Teams extends JpaRepository<Team, Long> {
    // Sperrt die Gruppenzeile für die Dauer der Transaktion (für spätere Limits bei Einladungen).
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from Team t where t.id = :id")
    Optional<Team> lock(@Param("id") long id);

    // Wie viele Gruppen jemand leitet (Limit 10).
    long countByOwnerId(UUID owner);

    // Alle Gruppen, die jemand leitet (für die Account-Löschung).
    List<Team> findByOwnerId(UUID owner);

    // Nur die IDs der geleiteten Gruppen: kein Entity, also nie ein LAZY-Proxy mit leeren Feldern.
    @Query("select t.id from Team t where t.ownerId = :owner")
    List<Long> idsByOwner(@Param("owner") UUID owner);
}

/** Datenbankzugriff für Mitgliedschaften und Einladungen. */
interface Memberships extends JpaRepository<Membership, Long> {
    List<Membership> findByAccountIdAndStatus(UUID account, String status);
    List<Membership> findByAccountId(UUID account);
    List<Membership> findByTeamId(Long team);
    // Alle Mitglieder mehrerer Gruppen in einer Abfrage (verhindert N+1 beim Auflisten).
    List<Membership> findByTeamIdIn(Collection<Long> teams);
    Optional<Membership> findByTeamIdAndAccountIdAndStatus(Long team, UUID account, String status);
    Optional<Membership> findByTeamIdAndEmail(Long team, String email);
    List<Membership> findByEmailAndStatus(String email, String status);
    long countByTeamId(Long team);
}
