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
}
