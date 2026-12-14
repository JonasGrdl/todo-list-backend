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
            String n = task.get("name").asText().substring("Aufgabe ".length());
            org.junit.jupiter.api.Assertions.assertEquals(2, task.get("subtasks").size());
            org.junit.jupiter.api.Assertions.assertEquals("A" + n, task.get("subtasks").get(0).get("title").asText());
            org.junit.jupiter.api.Assertions.assertEquals("B" + n, task.get("subtasks").get(1).get("title").asText());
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
}
