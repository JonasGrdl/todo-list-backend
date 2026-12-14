package com.example.demo;

import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockHttpSession;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class TaskFeaturesApiTests extends ApiTestSupport {

    long createList(MockHttpSession s, String name) throws Exception {
        return read(mvc.perform(call(HttpMethod.POST, "/categories", s, Map.of("name", name)))
                .andExpect(status().isCreated())).get("id").asLong();
    }

    /** Draft-Body; categoryId darf null sein (Map.of erlaubt kein null). */
    Map<String, Object> draft(String name, Long categoryId, String status) {
        Map<String, Object> body = new HashMap<>();
        body.put("name", name);
        body.put("description", "");
        body.put("priority", "mittel");
        body.put("status", status);
        body.put("categoryId", categoryId);
        return body;
    }

    @Test void assignTaskToList() throws Exception {
        var s = signedIn(newEmail());
        long list = createList(s, "Uni");
        mvc.perform(call(HttpMethod.POST, "/todos", s, draft("Lernen", list, "offen")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.categoryId").value(list));
        mvc.perform(call(HttpMethod.GET, "/todos", s, null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].categoryId").value(list));
    }

    @Test void foreignListRejected() throws Exception {
        var a = signedIn(newEmail());
        var b = signedIn(newEmail());
        long listOfA = createList(a, "Privat");
        mvc.perform(call(HttpMethod.POST, "/todos", b, draft("Fremd", listOfA, "offen")))
                .andExpect(status().isBadRequest());
        mvc.perform(call(HttpMethod.GET, "/todos", b, null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test void deletingListKeepsTasks() throws Exception {
        var s = signedIn(newEmail());
        long list = createList(s, "Weg");
        long task = createTask(s, draft("Bleibt", list, "offen"));
        mvc.perform(call(HttpMethod.DELETE, "/categories/" + list, s, null))
                .andExpect(status().isNoContent());
        mvc.perform(call(HttpMethod.GET, "/todos/" + task, s, null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.categoryId").value(org.hamcrest.Matchers.nullValue()));
    }

    @Test void toggleKeepsList() throws Exception {
        var s = signedIn(newEmail());
        long list = createList(s, "Uni");
        long task = createTask(s, draft("Lernen", list, "offen"));
        mvc.perform(call(HttpMethod.PUT, "/todos/" + task, s, draft("Lernen", list, "erledigt")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("erledigt"))
                .andExpect(jsonPath("$.categoryId").value(list));
    }

    @Test void taskWithoutCategoryStaysWithout() throws Exception {
        var s = signedIn(newEmail());
        mvc.perform(call(HttpMethod.POST, "/todos", s, Map.of("name", "Ohne Liste")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.categoryId").value(org.hamcrest.Matchers.nullValue()));
    }

    @Test void deleteAccountWithTasksInList() throws Exception {
        var s = signedIn(newEmail());
        long list = createList(s, "Uni");
        createTask(s, draft("In Liste", list, "offen"));
        mvc.perform(call(HttpMethod.DELETE, "/auth/account", s, Map.of("password", password)))
                .andExpect(status().isNoContent());
    }

    @Test void moveTaskBetweenLists() throws Exception {
        var s = signedIn(newEmail());
        long first = createList(s, "Eins");
        long second = createList(s, "Zwei");
        long task = createTask(s, draft("Wandern", first, "offen"));
        mvc.perform(call(HttpMethod.PUT, "/todos/" + task, s, draft("Wandern", second, "offen")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.categoryId").value(second));
        mvc.perform(call(HttpMethod.PUT, "/todos/" + task, s, draft("Wandern", null, "offen")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.categoryId").value(org.hamcrest.Matchers.nullValue()));
    }

    Map<String, Object> withSubtasks(String name, Object subtasks) {
        Map<String, Object> body = draft(name, null, "offen");
        body.put("subtasks", subtasks);
        return body;
    }

    @Test void subtasksKeepOrder() throws Exception {
        var s = signedIn(newEmail());
        var subs = List.of(Map.of("title", "Lesen"), Map.of("title", "Zusammenfassen", "done", true));
        mvc.perform(call(HttpMethod.POST, "/todos", s, withSubtasks("Lernen", subs)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.subtasks.length()").value(2))
                .andExpect(jsonPath("$.subtasks[0].title").value("Lesen"))
                .andExpect(jsonPath("$.subtasks[0].done").value(false))
                .andExpect(jsonPath("$.subtasks[1].title").value("Zusammenfassen"))
                .andExpect(jsonPath("$.subtasks[1].done").value(true));
        mvc.perform(call(HttpMethod.GET, "/todos", s, null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].subtasks.length()").value(2))
                .andExpect(jsonPath("$[0].subtasks[0].title").value("Lesen"))
                .andExpect(jsonPath("$[0].subtasks[1].title").value("Zusammenfassen"))
                .andExpect(jsonPath("$[0].subtasks[1].done").value(true));
    }

    @Test void updateReplacesSubtasks() throws Exception {
        var s = signedIn(newEmail());
        long task = createTask(s, withSubtasks("Lernen",
                List.of(Map.of("title", "Alt eins"), Map.of("title", "Alt zwei"))));
        mvc.perform(call(HttpMethod.PUT, "/todos/" + task, s,
                withSubtasks("Lernen", List.of(Map.of("title", "Neu")))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.subtasks.length()").value(1))
                .andExpect(jsonPath("$.subtasks[0].title").value("Neu"));
        mvc.perform(call(HttpMethod.GET, "/todos/" + task, s, null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.subtasks.length()").value(1))
                .andExpect(jsonPath("$.subtasks[0].title").value("Neu"));
    }

    @Test void invalidSubtasksRejected() throws Exception {
        var s = signedIn(newEmail());
        var tooMany = new ArrayList<Map<String, Object>>();
        for (int i = 0; i < 51; i++) tooMany.add(Map.of("title", "Punkt " + i));
        mvc.perform(call(HttpMethod.POST, "/todos", s,
                withSubtasks("Leer", List.of(Map.of("title", "  ")))))
                .andExpect(status().isBadRequest());
        mvc.perform(call(HttpMethod.POST, "/todos", s, withSubtasks("Viele", tooMany)))
                .andExpect(status().isBadRequest());
        mvc.perform(call(HttpMethod.POST, "/todos", s,
                withSubtasks("Lang", List.of(Map.of("title", "x".repeat(121))))))
                .andExpect(status().isBadRequest());
        mvc.perform(call(HttpMethod.GET, "/todos", s, null))
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test void deletingTaskDeletesSubtasks() throws Exception {
        var s = signedIn(newEmail());
        long task = createTask(s, withSubtasks("Mit Punkten",
                List.of(Map.of("title", "Eins"), Map.of("title", "Zwei"))));
        mvc.perform(call(HttpMethod.DELETE, "/todos/" + task, s, null))
                .andExpect(status().isNoContent());
        createTask(s, withSubtasks("Zweite", List.of(Map.of("title", "Rest"))));
        mvc.perform(call(HttpMethod.DELETE, "/auth/account", s, Map.of("password", password)))
                .andExpect(status().isNoContent());
    }

    @Test void subtaskTitleIsTrimmed() throws Exception {
        var s = signedIn(newEmail());
        long task = createTask(s, withSubtasks("Lernen", List.of(Map.of("title", "  Lesen  "))));
        mvc.perform(call(HttpMethod.GET, "/todos/" + task, s, null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.subtasks[0].title").value("Lesen"));
    }

    @Test void taskWithoutSubtasksHasEmptyList() throws Exception {
        var s = signedIn(newEmail());
        mvc.perform(call(HttpMethod.POST, "/todos", s, Map.of("name", "Ohne Punkte")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.subtasks").isArray())
                .andExpect(jsonPath("$.subtasks.length()").value(0));
    }

    @Test void listWithManySubtasksLoads() throws Exception {
        var s = signedIn(newEmail());
        for (int t = 0; t < 3; t++) {
            createTask(s, withSubtasks("Aufgabe " + t,
                    List.of(Map.of("title", "A" + t), Map.of("title", "B" + t, "done", true))));
        }
        var result = mvc.perform(call(HttpMethod.GET, "/todos", s, null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3));
        for (var task : read(result)) {
            String n = task.get("name").asString().substring("Aufgabe ".length());
            org.junit.jupiter.api.Assertions.assertEquals(2, task.get("subtasks").size());
            org.junit.jupiter.api.Assertions.assertEquals("A" + n, task.get("subtasks").get(0).get("title").asString());
            org.junit.jupiter.api.Assertions.assertEquals("B" + n, task.get("subtasks").get(1).get("title").asString());
            org.junit.jupiter.api.Assertions.assertTrue(task.get("subtasks").get(1).get("done").asBoolean());
        }
    }

    @Test void subtaskDoneDefaultsToFalse() throws Exception {
        var s = signedIn(newEmail());
        mvc.perform(call(HttpMethod.POST, "/todos", s,
                withSubtasks("Lernen", List.of(Map.of("title", "X")))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.subtasks[0].title").value("X"))
                .andExpect(jsonPath("$.subtasks[0].done").value(false));
    }

    // ---- T16: Wiederholung beim Abschliessen ----

    /** Voller Body wie im Frontend; dueDate, categoryId und recurrence duerfen null sein. */
    Map<String, Object> recurring(String name, String dueDate, String recurrence, String status,
                                  Long categoryId, String priority, List<Map<String, Object>> subtasks) {
        Map<String, Object> body = draft(name, categoryId, status);
        body.put("priority", priority);
        body.put("dueDate", dueDate);
        body.put("recurrence", recurrence);
        body.put("subtasks", subtasks);
        return body;
    }

    Map<String, Object> recurring(String dueDate, String recurrence, String status) {
        return recurring("Wiederholung", dueDate, recurrence, status, null, "mittel", List.of());
    }

    @Test void completingMonthlyTaskRollsForward() throws Exception {
        String email = newEmail();
        var s = signedIn(email);
        var subs = List.<Map<String, Object>>of(Map.of("title", "a", "done", true));
        long task = createTask(s, recurring("Miete", "2026-01-31", "monthly", "offen", null, "mittel", subs));
        mvc.perform(call(HttpMethod.PUT, "/todos/" + task, s,
                recurring("Miete", "2026-01-31", "monthly", "erledigt", null, "mittel", subs)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("offen"))
                .andExpect(jsonPath("$.dueDate").value("2026-02-28"))
                .andExpect(jsonPath("$.lastCompletedAt").value("2026-01-31T10:00:00Z"))
                .andExpect(jsonPath("$.subtasks[0].done").value(false));
        at(java.time.Instant.parse("2026-02-28T10:00:00Z"));
        // Die Session endet nach 24 h (SessionLifetime), nach dem Zeitsprung neu anmelden
        s = loginAgain(email);
        mvc.perform(call(HttpMethod.PUT, "/todos/" + task, s,
                recurring("Miete", "2026-02-28", "monthly", "erledigt", null, "mittel", subs)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("offen"))
                .andExpect(jsonPath("$.dueDate").value("2026-03-31"));
    }

    @Test void staleCompletionIsRejected() throws Exception {
        var s = signedIn(newEmail());
        long task = createTask(s, recurring("2026-01-31", "monthly", "offen"));
        mvc.perform(call(HttpMethod.PUT, "/todos/" + task, s, recurring("2026-01-31", "monthly", "erledigt")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dueDate").value("2026-02-28"));
        mvc.perform(call(HttpMethod.PUT, "/todos/" + task, s, recurring("2026-01-31", "monthly", "erledigt")))
                .andExpect(status().isConflict());
        mvc.perform(call(HttpMethod.GET, "/todos/" + task, s, null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dueDate").value("2026-02-28"))
                .andExpect(jsonPath("$.status").value("offen"));
    }

    @Test void todayUsesBerlinTime() throws Exception {
        var s = signedIn(newEmail());
        at(java.time.Instant.parse("2026-01-30T23:30:00Z"));
        long task = createTask(s, recurring("2026-01-30", "daily", "offen"));
        mvc.perform(call(HttpMethod.PUT, "/todos/" + task, s, recurring("2026-01-30", "daily", "erledigt")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dueDate").value("2026-02-01"));
    }

    @Test void recurrenceNeedsDueDate() throws Exception {
        var s = signedIn(newEmail());
        mvc.perform(call(HttpMethod.POST, "/todos", s, Map.of("name", "Ohne Datum", "recurrence", "weekly")))
                .andExpect(status().isBadRequest());
        mvc.perform(call(HttpMethod.GET, "/todos", s, null))
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test void unknownRuleRejected() throws Exception {
        var s = signedIn(newEmail());
        mvc.perform(call(HttpMethod.POST, "/todos", s, recurring("2026-01-31", "hourly", "offen")))
                .andExpect(status().isBadRequest());
        mvc.perform(call(HttpMethod.GET, "/todos", s, null))
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test void removingRecurrenceCompletesNormally() throws Exception {
        var s = signedIn(newEmail());
        long task = createTask(s, recurring("2026-01-31", "monthly", "offen"));
        mvc.perform(call(HttpMethod.PUT, "/todos/" + task, s, recurring("2026-01-31", null, "erledigt")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("erledigt"))
                .andExpect(jsonPath("$.dueDate").value("2026-01-31"))
                .andExpect(jsonPath("$.recurrence").value(org.hamcrest.Matchers.nullValue()));
    }

    @Test void plainTaskStillCompletes() throws Exception {
        var s = signedIn(newEmail());
        long task = createTask(s, recurring("2026-01-31", null, "offen"));
        mvc.perform(call(HttpMethod.PUT, "/todos/" + task, s, recurring("2026-01-31", null, "erledigt")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("erledigt"))
                .andExpect(jsonPath("$.dueDate").value("2026-01-31"));
    }

    @Test void changingRecurrenceResetsAnchor() throws Exception {
        var s = signedIn(newEmail());
        long task = createTask(s, recurring("2026-01-31", "monthly", "offen"));
        mvc.perform(call(HttpMethod.PUT, "/todos/" + task, s, recurring("2026-02-10", "monthly", "offen")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dueDate").value("2026-02-10"));
        mvc.perform(call(HttpMethod.PUT, "/todos/" + task, s, recurring("2026-02-10", "monthly", "erledigt")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dueDate").value("2026-03-10"));
    }

    @Test void completingKeepsListAndOtherFields() throws Exception {
        var s = signedIn(newEmail());
        long list = createList(s, "Haushalt");
        long task = createTask(s, recurring("Putzen", "2026-01-31", "monthly", "offen", list, "hoch", List.of()));
        mvc.perform(call(HttpMethod.PUT, "/todos/" + task, s,
                recurring("Putzen", "2026-01-31", "monthly", "erledigt", list, "hoch", List.of())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("offen"))
                .andExpect(jsonPath("$.dueDate").value("2026-02-28"))
                .andExpect(jsonPath("$.categoryId").value(list))
                .andExpect(jsonPath("$.priority").value("hoch"))
                .andExpect(jsonPath("$.name").value("Putzen"));
    }

    @Test void reopeningRecurringTaskIsPlainUpdate() throws Exception {
        var s = signedIn(newEmail());
        long task = createTask(s, recurring("2026-01-31", "monthly", "offen"));
        mvc.perform(call(HttpMethod.PUT, "/todos/" + task, s, recurring("2026-01-31", "monthly", "offen")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("offen"))
                .andExpect(jsonPath("$.dueDate").value("2026-01-31"))
                .andExpect(jsonPath("$.lastCompletedAt").value(org.hamcrest.Matchers.nullValue()));
    }

    @Test void foreignTaskCompletionIs404() throws Exception {
        var a = signedIn(newEmail());
        var b = signedIn(newEmail());
        long task = createTask(a, recurring("2026-01-31", "monthly", "offen"));
        mvc.perform(call(HttpMethod.PUT, "/todos/" + task, b, recurring("2026-01-31", "monthly", "erledigt")))
                .andExpect(status().isNotFound());
        mvc.perform(call(HttpMethod.GET, "/todos/" + task, a, null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dueDate").value("2026-01-31"))
                .andExpect(jsonPath("$.status").value("offen"))
                .andExpect(jsonPath("$.lastCompletedAt").value(org.hamcrest.Matchers.nullValue()));
    }

    // ---- T18: Standortfelder ----

    Map<String, Object> located(String status, String location, Object lat, Object lon) {
        Map<String, Object> body = draft("Ort", null, status);
        body.put("location", location);
        body.put("latitude", lat);
        body.put("longitude", lon);
        return body;
    }

    @Test void storesLocationAndCoordinates() throws Exception {
        var s = signedIn(newEmail());
        mvc.perform(call(HttpMethod.POST, "/todos", s, located("offen", " Bibliothek ", 52.52, 13.405)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.location").value("Bibliothek"))
                .andExpect(jsonPath("$.latitude").value(52.52))
                .andExpect(jsonPath("$.longitude").value(13.405));
    }

    @Test void blankLocationBecomesNull() throws Exception {
        var s = signedIn(newEmail());
        mvc.perform(call(HttpMethod.POST, "/todos", s, located("offen", "   ", null, null)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.location").value(org.hamcrest.Matchers.nullValue()));
    }

    @Test void coordinatesOnlyTogether() throws Exception {
        var s = signedIn(newEmail());
        mvc.perform(call(HttpMethod.POST, "/todos", s, located("offen", null, 52.52, null)))
                .andExpect(status().isBadRequest());
        mvc.perform(call(HttpMethod.POST, "/todos", s, located("offen", null, null, 13.405)))
                .andExpect(status().isBadRequest());
    }

    @Test void coordinatesInRange() throws Exception {
        var s = signedIn(newEmail());
        mvc.perform(call(HttpMethod.POST, "/todos", s, located("offen", null, 91, 13.405)))
                .andExpect(status().isBadRequest());
        mvc.perform(call(HttpMethod.POST, "/todos", s, located("offen", null, 52.52, -181)))
                .andExpect(status().isBadRequest());
    }

    @Test void locationMaxLength() throws Exception {
        var s = signedIn(newEmail());
        mvc.perform(call(HttpMethod.POST, "/todos", s, located("offen", "a".repeat(201), null, null)))
                .andExpect(status().isBadRequest());
        mvc.perform(call(HttpMethod.POST, "/todos", s, located("offen", "a".repeat(200), null, null)))
                .andExpect(status().isCreated());
    }

    /**
     * Jackson akzeptiert NaN/Infinity nicht als JSON-Zahl (Parser-400). Als String koennte
     * "NaN" bzw. "Infinity" zu Double gekoerct werden; in jedem Fall muss die API 400 liefern
     * und darf nichts speichern.
     */
    @Test void nonFiniteCoordinatesRejected() throws Exception {
        var s = signedIn(newEmail());
        for (String raw : List.of("NaN", "Infinity", "-Infinity")) {
            mvc.perform(call(HttpMethod.POST, "/todos", s, located("offen", null, raw, 13.405)))
                    .andExpect(status().isBadRequest());
            mvc.perform(call(HttpMethod.POST, "/todos", s, located("offen", null, 52.52, raw)))
                    .andExpect(status().isBadRequest());
        }
        // rohe JSON-Literale ohne Anfuehrungszeichen: Parser lehnt sie ab
        mvc.perform(call(HttpMethod.POST, "/todos", s, null)
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .content("{\"name\":\"x\",\"description\":\"\",\"priority\":\"mittel\",\"status\":\"offen\","
                        + "\"latitude\":NaN,\"longitude\":13.4}"))
                .andExpect(status().isBadRequest());
        mvc.perform(call(HttpMethod.GET, "/todos", s, null))
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test void updateWithoutLocationClearsIt() throws Exception {
        var s = signedIn(newEmail());
        long task = createTask(s, located("offen", "Mensa", 52.52, 13.405));
        mvc.perform(call(HttpMethod.PUT, "/todos/" + task, s, draft("Ort", null, "offen")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.location").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.latitude").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.longitude").value(org.hamcrest.Matchers.nullValue()));
    }

    @Test void locationSurvivesCompletion() throws Exception {
        var s = signedIn(newEmail());
        long task = createTask(s, located("offen", "Mensa", 52.52, 13.405));
        mvc.perform(call(HttpMethod.PUT, "/todos/" + task, s, located("erledigt", "Mensa", 52.52, 13.405)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("erledigt"))
                .andExpect(jsonPath("$.location").value("Mensa"))
                .andExpect(jsonPath("$.latitude").value(52.52))
                .andExpect(jsonPath("$.longitude").value(13.405));
        mvc.perform(call(HttpMethod.GET, "/todos/" + task, s, null))
                .andExpect(jsonPath("$.location").value("Mensa"));
    }

    // ---- Security-Review: Eingabegrenzen und Indizes ----

    @Test void nullSubtaskRejected() throws Exception {
        var s = signedIn(newEmail());
        Map<String, Object> body = draft("Mit null", null, "offen");
        body.put("subtasks", Collections.singletonList(null));
        mvc.perform(call(HttpMethod.POST, "/todos", s, body)).andExpect(status().isBadRequest());
    }

    @Test void dueDateOutOfRangeRejected() throws Exception {
        var s = signedIn(newEmail());
        String msg = "Das Fälligkeitsdatum muss zwischen 1900 und 2200 liegen.";
        mvc.perform(call(HttpMethod.POST, "/todos", s, recurring("1000-01-01", "daily", "offen")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value(msg));
        mvc.perform(call(HttpMethod.POST, "/todos", s, recurring("9999-12-31", "daily", "offen")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value(msg));
        mvc.perform(call(HttpMethod.POST, "/todos", s, recurring("1899-12-31", null, "offen")))
                .andExpect(status().isBadRequest());
        mvc.perform(call(HttpMethod.POST, "/todos", s, recurring("2201-01-01", null, "offen")))
                .andExpect(status().isBadRequest());
        mvc.perform(call(HttpMethod.POST, "/todos", s, recurring("1900-01-01", "daily", "offen")))
                .andExpect(status().isCreated());
        mvc.perform(call(HttpMethod.POST, "/todos", s, recurring("2200-12-31", "daily", "offen")))
                .andExpect(status().isCreated());
    }

    @org.springframework.beans.factory.annotation.Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;

    private boolean hasIndexStartingWith(String table, String column) {
        Integer n = jdbc.queryForObject("""
                SELECT COUNT(*) FROM INFORMATION_SCHEMA.INDEX_COLUMNS
                WHERE LOWER(TABLE_NAME) = ? AND LOWER(COLUMN_NAME) = ? AND ORDINAL_POSITION = 1""",
                Integer.class, table, column);
        return n != null && n > 0;
    }

    @Test void indexesExist() {
        org.assertj.core.api.Assertions.assertThat(hasIndexStartingWith("task", "owner_id")).as("task.owner_id").isTrue();
        org.assertj.core.api.Assertions.assertThat(hasIndexStartingWith("task", "team_id")).as("task.team_id").isTrue();
        org.assertj.core.api.Assertions.assertThat(hasIndexStartingWith("task", "category_id")).as("task.category_id").isTrue();
        org.assertj.core.api.Assertions.assertThat(hasIndexStartingWith("todo_membership", "account_id")).as("membership.account_id").isTrue();
        org.assertj.core.api.Assertions.assertThat(hasIndexStartingWith("todo_membership", "email")).as("membership.email").isTrue();
    }
}
