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
}
