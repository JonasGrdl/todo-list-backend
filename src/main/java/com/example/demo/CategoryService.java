package com.example.demo;

import java.time.Clock;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import jakarta.validation.constraints.*;

/**
 * Geschäftslogik für die Listen eines Nutzers: anlegen, auflisten, umbenennen, löschen.
 * Jede Methode prüft, dass die Liste dem angemeldeten Nutzer gehört. Fremde oder unbekannte
 * Listen werden wie nicht vorhandene behandelt (404), damit niemand fremde IDs ausprobieren kann.
 */
@Service
@Transactional
class CategoryService {
    // Eingabe beim Anlegen und Umbenennen. @NotBlank lehnt leere Namen schon bei der Prüfung ab;
    // die Länge wird erst nach dem Kürzen (strip) in save() geprüft.
    record Draft(@NotBlank String name) {}
    // Antwort an den Client: nur ID und Name, keine internen Felder.
    record View(long id, String name) {
        View(Category c) { this(c.id, c.name); }
    }

    // Höchstzahl an Listen pro Nutzer.
    static final int LIMIT = 50;
    // Höchstlänge eines Listennamens nach dem Kürzen.
    static final int NAME_MAX = 60;

    private final Categories categories;
    private final Accounts accounts;
    private final Clock clock;
    private final TaskRepository tasks;

    CategoryService(Categories categories, Accounts accounts, Clock clock, TaskRepository tasks) {
        this.tasks = tasks;
        this.categories = categories;
        this.accounts = accounts;
        this.clock = clock;
    }

    // Holt eine eigene Liste oder wirft 404. Wird von rename und delete benutzt.
    private Category owned(UUID owner, long id) {
        return categories.findByIdAndOwner_Id(id, owner).orElseThrow(() -> new ApiError(404, "Liste nicht gefunden."));
    }

    // Kürzt den Namen (führende und folgende Leerzeichen weg) und prüft die Länge.
    // codePointCount zählt echte Zeichen, nicht Java-Zeichen (wichtig bei Emojis).
    private static String cleanName(String raw) {
        String name = raw.strip();
        int length = name.codePointCount(0, name.length());
        if (length < 1 || length > NAME_MAX) throw new ApiError(400, "Der Listenname muss 1–60 Zeichen lang sein.");
        return name;
    }

    /** Gibt alle Listen des Nutzers zurück, alphabetisch sortiert. */
    public List<View> list(UUID owner) {
        return categories.findByOwner_IdOrderByNameAsc(owner).stream().map(View::new).toList();
    }

    /** Legt eine neue Liste an. Ist das Limit von 50 schon erreicht, kommt 400 zurück. */
    public View create(UUID owner, Draft d) {
        if (categories.countByOwner_Id(owner) >= LIMIT) throw new ApiError(400, "Du kannst höchstens 50 Listen anlegen.");
        Category c = new Category();
        // Der Besitzer wird nur als Verweis gesetzt; der Account muss dafür nicht geladen werden.
        c.owner = accounts.getReferenceById(owner);
        c.name = cleanName(d.name());
        c.createdAt = clock.instant();
        return new View(categories.save(c));
    }

    /** Benennt eine eigene Liste um. Fremde oder unbekannte ID -> 404. */
    public View rename(UUID owner, long id, Draft d) {
        Category c = owned(owner, id);
        c.name = cleanName(d.name());
        return new View(c);
    }

    /** Löscht eine eigene Liste (ihre Aufgaben bleiben, ohne Liste). Fremde oder unbekannte ID -> 404. */
    public void delete(UUID owner, long id) {
        Category c = owned(owner, id);
        // Aufgaben der Liste werden nicht gelöscht, sondern verlieren nur die Zuordnung.
        tasks.clearCategory(id);
        categories.delete(c);
    }
}
