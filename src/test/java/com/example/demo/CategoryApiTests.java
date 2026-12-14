package com.example.demo;

import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class CategoryApiTests extends ApiTestSupport {
    // JdbcTemplate statt Categories-Repository: die Datei kompiliert damit schon vor der Implementierung,
    // und der Test prueft den tatsaechlichen Tabelleninhalt (inkl. Kaskade) unabhaengig vom Repository.
    @Autowired JdbcTemplate jdbc;

    long create(MockHttpSession s, String name) throws Exception {
        return read(mvc.perform(call(HttpMethod.POST, "/categories", s, Map.of("name", name)))
                .andExpect(status().isCreated())).get("id").asLong();
    }

    @Test void createListAndRename() throws Exception {
        var s = signedIn(newEmail());
        var created = mvc.perform(call(HttpMethod.POST, "/categories", s, Map.of("name", " Uni ")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Uni"));
        long id = read(created).get("id").asLong();
        mvc.perform(call(HttpMethod.PUT, "/categories/" + id, s, Map.of("name", "Studium")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Studium"));
        mvc.perform(call(HttpMethod.GET, "/categories", s, null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(id))
                .andExpect(jsonPath("$[0].name").value("Studium"));
    }

    @Test void listsAreSortedByName() throws Exception {
        var s = signedIn(newEmail());
        create(s, "Zeta");
        create(s, "Alpha");
        mvc.perform(call(HttpMethod.GET, "/categories", s, null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("Alpha"))
                .andExpect(jsonPath("$[1].name").value("Zeta"));
    }

    @Test void blankOrLongNameRejected() throws Exception {
        var s = signedIn(newEmail());
        mvc.perform(call(HttpMethod.POST, "/categories", s, Map.of("name", "  ")))
                .andExpect(status().isBadRequest());
        mvc.perform(call(HttpMethod.POST, "/categories", s, Map.of("name", "x".repeat(61))))
                .andExpect(status().isBadRequest());
        mvc.perform(call(HttpMethod.POST, "/categories", s, Map.of("name", "x".repeat(60))))
                .andExpect(status().isCreated());
    }

    @Test void foreignListIsNotFound() throws Exception {
        var a = signedIn(newEmail());
        var b = signedIn(newEmail());
        long id = create(a, "Privat");
        mvc.perform(call(HttpMethod.GET, "/categories", b, null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
        mvc.perform(call(HttpMethod.PUT, "/categories/" + id, b, Map.of("name", "Meins")))
                .andExpect(status().isNotFound());
        mvc.perform(call(HttpMethod.DELETE, "/categories/" + id, b, null))
                .andExpect(status().isNotFound());
        mvc.perform(call(HttpMethod.GET, "/categories", a, null))
                .andExpect(jsonPath("$[0].name").value("Privat"));
    }

    @Test void limitOf50() throws Exception {
        var s = signedIn(newEmail());
        for (int i = 0; i < 50; i++) create(s, "Liste " + i);
        mvc.perform(call(HttpMethod.POST, "/categories", s, Map.of("name", "Zu viel")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Du kannst höchstens 50 Listen anlegen."));
    }

    @Test void deletedAccountRemovesLists() throws Exception {
        String email = newEmail();
        var s = signedIn(email);
        UUID owner = accounts.findByEmail(email).orElseThrow().id;
        create(s, "Uni");
        assertThat(jdbc.queryForObject("select count(*) from todo_category where owner_id = ?",
                Long.class, owner)).isEqualTo(1L);
        mvc.perform(call(HttpMethod.DELETE, "/auth/account", s, Map.of("password", password)))
                .andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("select count(*) from todo_category where owner_id = ?",
                Long.class, owner)).isZero();
    }

    @Test void nameIsTrimmedBeforeLengthCheck() throws Exception {
        var s = signedIn(newEmail());
        String name = "x".repeat(60);
        mvc.perform(call(HttpMethod.POST, "/categories", s, Map.of("name", "  " + name + "  ")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value(name));
        mvc.perform(call(HttpMethod.GET, "/categories", s, null))
                .andExpect(jsonPath("$[0].name").value(name));
    }

    @Test void missingBodyIs400() throws Exception {
        var s = signedIn(newEmail());
        mvc.perform(post("/categories").session(s).with(csrf()))
                .andExpect(status().isBadRequest());
    }

    @Test void categoriesNeedLoginAndCsrf() throws Exception {
        mvc.perform(call(HttpMethod.GET, "/categories", null, null)).andExpect(status().isUnauthorized());
        var s = signedIn(newEmail());
        mvc.perform(post("/categories").session(s).contentType("application/json")
                .content(json.writeValueAsString(Map.of("name", "Ohne CSRF"))))
                .andExpect(status().isForbidden());
    }
}
