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
