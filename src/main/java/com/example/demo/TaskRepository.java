package com.example.demo;

import java.util.*;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.JpaRepository;

interface TaskRepository extends JpaRepository<Task, Long> {
    List<Task> findByOwner_Id(UUID owner);
    Optional<Task> findByIdAndOwner_Id(long id, UUID owner);

    // Nimmt alle Aufgaben aus einer Liste heraus (category_id = null), bevor die Liste gelöscht wird.
    // flushAutomatically: offene Änderungen werden vorher geschrieben. clearAutomatically: der Persistence-Context
    // wird danach geleert, damit keine veralteten Task-Objekte mit alter categoryId im Speicher bleiben.
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update Task t set t.category = null where t.category.id = :id")
    void clearCategory(@Param("id") long id);
}
