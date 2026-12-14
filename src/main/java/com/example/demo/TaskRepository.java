package com.example.demo;

import jakarta.persistence.LockModeType;
import java.util.*;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.JpaRepository;

interface TaskRepository extends JpaRepository<Task, Long> {
    List<Task> findByOwner_Id(UUID owner);
    Optional<Task> findByIdAndOwner_Id(long id, UUID owner);

    // Lädt die Aufgabe mit Schreibsperre (SELECT ... FOR UPDATE; läuft in H2 und PostgreSQL). Eine zweite
    // gleichzeitige Änderung wartet, bis die erste Transaktion fertig ist, und liest dann den neuen Stand.
    // Nur so kann ein doppelter Abschluss den Termin nicht zweimal weiterschieben.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from Task t where t.id = :id")
    Optional<Task> lock(@Param("id") long id);

    // Nimmt alle Aufgaben aus einer Liste heraus (category_id = null), bevor die Liste gelöscht wird.
    // flushAutomatically: offene Änderungen werden vorher geschrieben. clearAutomatically: der Persistence-Context
    // wird danach geleert, damit keine veralteten Task-Objekte mit alter categoryId im Speicher bleiben.
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update Task t set t.category = null where t.category.id = :id")
    void clearCategory(@Param("id") long id);

    // Sichtbar = eigene Aufgaben ODER Aufgaben einer Gruppe, in der der Nutzer AKTIVES Mitglied ist
    // (nur eingeladen reicht nicht). Parameter per Bindung, nie per String-Bau.
    @Query("select t from Task t where t.ownerId = :me or t.teamId in "
            + "(select m.teamId from Membership m where m.accountId = :me and m.status = 'active')")
    List<Task> findVisible(@Param("me") UUID me);

    // Wie oben, aber nur eine Aufgabe; leer = nicht vorhanden oder nicht sichtbar (beides gleich -> 404).
    @Query("select t from Task t where t.id = :id and (t.ownerId = :me or t.teamId in "
            + "(select m.teamId from Membership m where m.accountId = :me and m.status = 'active'))")
    Optional<Task> findVisible(@Param("id") long id, @Param("me") UUID me);

    // Hebt das Teilen für alle Aufgaben einer Gruppe auf (vor dem Löschen der Gruppe). Flush/Clear wie clearCategory.
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update Task t set t.team = null where t.teamId = :team")
    void clearTeam(@Param("team") long team);

    // Hebt das Teilen nur für die Aufgaben eines Mitglieds in dieser Gruppe auf (beim Verlassen/Entfernen).
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update Task t set t.team = null where t.teamId = :team and t.ownerId = :owner")
    void clearTeamForOwner(@Param("team") long team, @Param("owner") UUID owner);
}
