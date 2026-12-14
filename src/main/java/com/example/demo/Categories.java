package com.example.demo;

import java.util.*;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Datenbankzugriff für die Listen. Spring erzeugt die Abfragen aus den Methodennamen:
 * "OwnerId" heißt "owner.id", also die ID des Besitzer-Accounts.
 */
interface Categories extends JpaRepository<Category, Long> {
    // Alle Listen eines Nutzers, alphabetisch nach Name sortiert.
    List<Category> findByOwner_IdOrderByNameAsc(UUID owner);

    // Eine Liste nur dann, wenn sie dem Nutzer gehört. Sonst leer, also "nicht gefunden".
    Optional<Category> findByIdAndOwner_Id(long id, UUID owner);

    // Wie viele Listen der Nutzer schon hat (für das Limit von 50).
    long countByOwner_Id(UUID owner);
}
