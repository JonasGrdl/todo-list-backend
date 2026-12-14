package com.example.demo;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Set;

/**
 * Berechnet den nächsten Termin einer wiederholenden Aufgabe. Reine Rechenklasse ohne Datenbank und ohne Spring,
 * damit sie einfach mit JUnit getestet werden kann.
 */
final class Recurrence {

    // Erlaubte Wiederholungsregeln in der API (englisch, siehe Entscheidung 8 im Plan)
    static final Set<String> RULES = Set.of("daily", "weekly", "monthly", "yearly");

    // Obergrenze für k: verhindert eine Endlosschleife, falls etwas unerwartet schiefläuft
    private static final long MAX_STEPS = 100_000L;

    // Hilfsklasse ohne Objekte: der Konstruktor ist privat, es wird nur die statische Methode next benutzt
    private Recurrence() {}

    /**
     * Liefert den nächsten Termin nach der Regel.
     *
     * Gesucht wird das kleinste k (k >= 1), bei dem der Kandidat "anchor + k Einheiten" sowohl nach dem
     * bisherigen Fälligkeitsdatum (due) als auch nach heute (today) liegt.
     * Der Kandidat wird immer vom Anker aus gerechnet, nie vom vorherigen Kandidaten. So driftet die Rechnung
     * nicht ab (ein Termin am 31. wird im Februar zum 28. und im März wieder zum 31.).
     *
     * @param rule   Regel: "daily", "weekly", "monthly" oder "yearly"
     * @param anchor Startdatum, das beim Einrichten der Wiederholung gesetzt wurde
     * @param due    bisheriges Fälligkeitsdatum
     * @param today  heutiges Datum
     * @return der nächste Fälligkeitstermin
     * @throws IllegalArgumentException bei unbekannter oder fehlender Regel und bei fehlenden Datumswerten
     * @throws IllegalStateException    wenn kein Termin innerhalb von 100.000 Schritten gefunden wird
     */
    static LocalDate next(String rule, LocalDate anchor, LocalDate due, LocalDate today) {
        // Set.of(...).contains(null) würde eine NullPointerException werfen, deshalb zuerst prüfen
        if (rule == null || !RULES.contains(rule)) {
            throw new IllegalArgumentException("Unbekannte Wiederholungsregel.");
        }
        if (anchor == null || due == null || today == null) {
            throw new IllegalArgumentException("Datum fehlt.");
        }

        ChronoUnit unit = unitOf(rule);

        // Der Kandidat muss nach dem späteren der beiden Daten liegen (due oder today)
        LocalDate base = due.isAfter(today) ? due : today;

        // Schnellstart: Wie viele volle Einheiten liegen zwischen Anker und base?
        // Bis dahin liegt jeder Kandidat sicher nicht nach base. Ein Sicherheitsabstand von 1 schadet nicht.
        // Bei einem weit zurückliegenden Anker spart das sonst Tausende Schleifendurchläufe.
        long elapsed = unit.between(anchor, base);
        long k = Math.max(1, elapsed - 1);

        while (true) {
            if (k > MAX_STEPS) {
                throw new IllegalStateException("Kein nächster Termin gefunden.");
            }
            // Immer vom Anker aus rechnen. LocalDate.plus clamped den Monatstag (31. -> 28./29.) selbst.
            LocalDate candidate = anchor.plus(k, unit);
            if (candidate.isAfter(due) && candidate.isAfter(today)) {
                return candidate;
            }
            k++;
        }
    }

    // Übersetzt die Regel in die passende Zeiteinheit (Tag, Woche, Monat oder Jahr)
    private static ChronoUnit unitOf(String rule) {
        return switch (rule) {
            case "daily" -> ChronoUnit.DAYS;
            case "weekly" -> ChronoUnit.WEEKS;
            case "monthly" -> ChronoUnit.MONTHS;
            case "yearly" -> ChronoUnit.YEARS;
            default -> throw new IllegalArgumentException("Unbekannte Wiederholungsregel.");
        };
    }
}
