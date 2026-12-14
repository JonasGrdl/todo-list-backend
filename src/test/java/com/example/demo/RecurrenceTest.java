package com.example.demo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeout;

import java.time.Duration;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class RecurrenceTest {

    private static LocalDate d(String iso) {
        return LocalDate.parse(iso);
    }

    @Test
    void dailyNextDay() {
        assertEquals(d("2026-02-01"),
                Recurrence.next("daily", d("2026-01-31"), d("2026-01-31"), d("2026-01-31")));
    }

    @Test
    void weeklySkipsMissedWeeks() {
        assertEquals(d("2026-01-26"),
                Recurrence.next("weekly", d("2026-01-05"), d("2026-01-05"), d("2026-01-20")));
    }

    @Test
    void monthlyClampsWithoutDrift() {
        assertEquals(d("2026-02-28"),
                Recurrence.next("monthly", d("2026-01-31"), d("2026-01-31"), d("2026-01-31")));
        assertEquals(d("2026-03-31"),
                Recurrence.next("monthly", d("2026-01-31"), d("2026-02-28"), d("2026-02-28")));
    }

    @Test
    void monthlyCompletedEarly() {
        assertEquals(d("2026-02-15"),
                Recurrence.next("monthly", d("2026-01-15"), d("2026-01-15"), d("2026-01-10")));
    }

    @Test
    void yearlyLeapDay() {
        assertEquals(d("2025-02-28"),
                Recurrence.next("yearly", d("2024-02-29"), d("2024-02-29"), d("2024-02-29")));
        assertEquals(d("2028-02-29"),
                Recurrence.next("yearly", d("2024-02-29"), d("2027-02-28"), d("2027-02-28")));
    }

    @Test
    void unknownRuleThrows() {
        assertThrows(IllegalArgumentException.class,
                () -> Recurrence.next("hourly", d("2026-01-01"), d("2026-01-01"), d("2026-01-01")));
    }

    @Test
    void nullRuleThrows() {
        assertThrows(IllegalArgumentException.class,
                () -> Recurrence.next(null, d("2026-01-01"), d("2026-01-01"), d("2026-01-01")));
    }

    @Test
    void farPastAnchorIsFast() {
        assertTimeout(Duration.ofMillis(200), () ->
                assertEquals(d("2026-12-15"),
                        Recurrence.next("daily", d("1900-01-01"), d("1900-01-01"), d("2026-12-14"))));
    }

    @Test
    void anchorInFutureGivesFirstStep() {
        assertEquals(d("2026-03-09"),
                Recurrence.next("weekly", d("2026-03-02"), d("2026-03-02"), d("2026-02-01")));
    }

    @Test
    void monthlyEndOfMonthAcrossLongGap() {
        assertEquals(d("2026-05-31"),
                Recurrence.next("monthly", d("2026-01-31"), d("2026-01-31"), d("2026-04-30")));
    }

    @Test
    void yearlyFromLeapDayAfterManyYears() {
        assertEquals(d("2032-02-29"),
                Recurrence.next("yearly", d("2024-02-29"), d("2024-02-29"), d("2031-03-01")));
    }
}
