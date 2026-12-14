package com.example.demo;

import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockHttpSession;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class TeamApiTests extends ApiTestSupport {
    @org.springframework.beans.factory.annotation.Autowired Teams teams;
    @org.springframework.beans.factory.annotation.Autowired Memberships memberships;

    long create(MockHttpSession s, String name) throws Exception {
        return read(mvc.perform(call(HttpMethod.POST, "/teams", s, Map.of("name", name)))
                .andExpect(status().isCreated())).get("id").asLong();
    }

    @Test void createTeamMakesOwnerMember() throws Exception {
        String email = newEmail();
        var s = signedIn(email);
        mvc.perform(call(HttpMethod.POST, "/teams", s, Map.of("name", "Familie")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Familie"))
                .andExpect(jsonPath("$.role").value("owner"))
                .andExpect(jsonPath("$.members.length()").value(1))
                .andExpect(jsonPath("$.members[0].status").value("active"))
                .andExpect(jsonPath("$.members[0].role").value("owner"))
                .andExpect(jsonPath("$.members[0].email").value(email));
    }

    @Test void listShowsOnlyOwnTeams() throws Exception {
        var a = signedIn(newEmail());
        var b = signedIn(newEmail());
        long id = create(a, "Familie");
        mvc.perform(call(HttpMethod.GET, "/teams", b, null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
        mvc.perform(call(HttpMethod.GET, "/teams", a, null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(id));
    }

    @Test void renameAndDeleteOnlyOwner() throws Exception {
        var a = signedIn(newEmail());
        var b = signedIn(newEmail());
        long id = create(a, "Familie");
        mvc.perform(call(HttpMethod.PUT, "/teams/" + id, b, Map.of("name", "Fremd")))
                .andExpect(status().isNotFound());
        mvc.perform(call(HttpMethod.DELETE, "/teams/" + id, b, null))
                .andExpect(status().isNotFound());
        mvc.perform(call(HttpMethod.PUT, "/teams/" + id, a, Map.of("name", "WG")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("WG"));
        mvc.perform(call(HttpMethod.DELETE, "/teams/" + id, a, null))
                .andExpect(status().isNoContent());
        mvc.perform(call(HttpMethod.GET, "/teams", a, null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test void limitOfTenTeams() throws Exception {
        var s = signedIn(newEmail());
        for (int i = 1; i <= 10; i++) create(s, "Gruppe " + i);
        mvc.perform(call(HttpMethod.POST, "/teams", s, Map.of("name", "Gruppe 11")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Du kannst höchstens 10 Gruppen leiten."));
    }

    @Test void blankTeamNameRejected() throws Exception {
        var s = signedIn(newEmail());
        mvc.perform(call(HttpMethod.POST, "/teams", s, Map.of("name", " ")))
                .andExpect(status().isBadRequest());
    }

    @Test void teamsNeedLoginAndCsrf() throws Exception {
        mvc.perform(call(HttpMethod.GET, "/teams", null, null)).andExpect(status().isUnauthorized());
        var s = signedIn(newEmail());
        mvc.perform(post("/teams").session(s).contentType("application/json")
                .content(json.writeValueAsString(Map.of("name", "Ohne CSRF"))))
                .andExpect(status().isForbidden());
    }

    @Test void teamNameIsTrimmed() throws Exception {
        var s = signedIn(newEmail());
        mvc.perform(call(HttpMethod.POST, "/teams", s, Map.of("name", "  Familie  ")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Familie"));
    }

    @Test void unknownTeamIs404() throws Exception {
        var s = signedIn(newEmail());
        mvc.perform(call(HttpMethod.PUT, "/teams/999999", s, Map.of("name", "X")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Gruppe nicht gefunden."));
    }

    @Test void deletingOwnerAccountRemovesTeam() throws Exception {
        var a = signedIn(newEmail());
        long id = create(a, "Familie");
        mvc.perform(call(HttpMethod.DELETE, "/auth/account", a, Map.of("password", password)))
                .andExpect(status().isNoContent());
        org.assertj.core.api.Assertions.assertThat(teams.findById(id)).isEmpty();
        org.assertj.core.api.Assertions.assertThat(memberships.findByTeamId(id)).isEmpty();
    }

    @Test void deletingAccountWithoutTeamsStillWorks() throws Exception {
        var b = signedIn(newEmail());
        mvc.perform(call(HttpMethod.DELETE, "/auth/account", b, Map.of("password", password)))
                .andExpect(status().isNoContent());
    }
}
