package com.example.demo;

import java.time.*;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.context.event.EventListener;
import org.springframework.boot.context.event.ApplicationReadyEvent;

@org.springframework.stereotype.Component
record SeriesSchedule(Series series, TaskRepository tasks, Clock clock) {
    @EventListener(ApplicationReadyEvent.class)
    @Scheduled(cron = "0 0 0 * * *", zone = "Europe/Berlin")
    public void run() {
        // Testkontexte initialisieren ihre simulierte Uhr erst nach dem Start.
        Instant now = clock.instant();
        if (now == null) return;
        tasks.pendingOwners(LocalDate.ofInstant(now, TaskService.ZONE).plusDays(89)).forEach(series::replenish);
    }
}
