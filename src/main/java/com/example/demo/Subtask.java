package com.example.demo;

import jakarta.persistence.*;

/**
 * Untertask (Teilschritt) einer Aufgabe. Embeddable, also ohne eigene ID und ohne eigenen Lebenszyklus:
 * Er wird in der Tabelle task_subtask gespeichert und verschwindet automatisch mit seiner Aufgabe.
 */
@Embeddable
public class Subtask {
    @Column(nullable = false, length = 120)
    String title;
    boolean done;

    protected Subtask() {} // von JPA benötigt

    Subtask(String title, boolean done) {
        this.title = title;
        this.done = done;
    }
}
