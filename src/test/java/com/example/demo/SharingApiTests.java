package com.example.demo;

import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** T22: Aufgaben mit Gruppen teilen (Rechte laut Plan, Entscheidung 6 und 7). */
class SharingApiTests extends ApiTestSupport {

    /** A legt "Familie" an, laedt B per E-Mail ein, B nimmt an. Liefert die Gruppen-ID. */
    long team(MockHttpSession a, MockHttpSession b, String bEmail) throws Exception {
        long id = read(mvc.perform(call(HttpMethod.POST, "/teams", a, Map.of("name", "Familie")))
                .andExpect(status().isCreated())).get("id").asLong();
        mvc.perform(call(HttpMethod.POST, "/teams/" + id + "/invitations", a, Map.of("email", bEmail)))
                .andExpect(status().isCreated());
        mvc.perform(call(HttpMethod.POST, "/teams/" + id + "/invitations/accept", b, null))
                .andExpect(status().isOk());
        return id;
    }

    Map<String, Object> body(String name, Long teamId, Long categoryId, String status) {
        Map<String, Object> m = new HashMap<>();
        m.put("name", name);
        m.put("description", "");
        m.put("priority", "mittel");
        m.put("status", status);
        m.put("teamId", teamId);
        m.put("categoryId", categoryId);
        return m;
    }

    long shared(MockHttpSession s, long teamId) throws Exception {
        return createTask(s, body("Einkauf", teamId, null, "offen"));
    }

    long createList(MockHttpSession s, String name) throws Exception {
        return read(mvc.perform(call(HttpMethod.POST, "/categories", s, Map.of("name", name)))
                .andExpect(status().isCreated())).get("id").asLong();
    }

    JsonNode find(MockHttpSession s, long id) throws Exception {
        for (JsonNode t : read(mvc.perform(call(HttpMethod.GET, "/todos", s, null)).andExpect(status().isOk()))) {
            if (t.get("id").asLong() == id) return t;
        }
        return null;
    }

    ResultActions put(MockHttpSession s, long id, Map<String, Object> body) throws Exception {
        return mvc.perform(call(HttpMethod.PUT, "/todos/" + id, s, body));
    }

    @Test void sharedTaskVisibleToMember() throws Exception {
        var a = signedIn(newEmail());
        String bMail = newEmail();
        var b = signedIn(bMail);
        long team = team(a, b, bMail);
        long task = shared(a, team);
        JsonNode seenByB = find(b, task);
        assertThat(seenByB).isNotNull();
        assertThat(seenByB.get("mine").asBoolean()).isFalse();
        assertThat(seenByB.get("teamName").asString()).isEqualTo("Familie");
        assertThat(seenByB.get("teamId").asLong()).isEqualTo(team);
        assertThat(find(a, task).get("mine").asBoolean()).isTrue();
    }

    @Test void memberCanCompleteButNotDelete() throws Exception {
        var a = signedIn(newEmail());
        String bMail = newEmail();
        var b = signedIn(bMail);
        long task = shared(a, team(a, b, bMail));
        put(b, task, body("Einkauf", null, null, "erledigt")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("erledigt"));
        mvc.perform(call(HttpMethod.DELETE, "/todos/" + task, b, null)).andExpect(status().isForbidden());
        mvc.perform(call(HttpMethod.DELETE, "/todos/" + task, a, null)).andExpect(status().isNoContent());
    }

    @Test void memberCannotChangeSharingOrList() throws Exception {
        var a = signedIn(newEmail());
        String bMail = newEmail();
        var b = signedIn(bMail);
        long team = team(a, b, bMail);
        long list = createList(a, "Haushalt");
        long task = createTask(a, body("Einkauf", team, list, "offen"));
        put(b, task, body("Einkauf", null, null, "offen")).andExpect(status().isOk());
        JsonNode forA = find(a, task);
        assertThat(forA.get("teamId").asLong()).isEqualTo(team);
        assertThat(forA.get("categoryId").asLong()).isEqualTo(list);
        JsonNode forB = find(b, task);
        assertThat(forB).isNotNull();
        assertThat(forB.get("categoryId").isNull()).isTrue();
    }

    @Test void nonMemberGets404() throws Exception {
        var a = signedIn(newEmail());
        String bMail = newEmail();
        var b = signedIn(bMail);
        var c = signedIn(newEmail());
        long task = shared(a, team(a, b, bMail));
        mvc.perform(call(HttpMethod.GET, "/todos/" + task, c, null)).andExpect(status().isNotFound());
        put(c, task, body("Fremd", null, null, "offen")).andExpect(status().isNotFound());
        mvc.perform(call(HttpMethod.DELETE, "/todos/" + task, c, null)).andExpect(status().isNotFound());
        mvc.perform(call(HttpMethod.GET, "/todos", c, null)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test void shareToForeignTeamRejected() throws Exception {
        var a = signedIn(newEmail());
        var c = signedIn(newEmail());
        long team = read(mvc.perform(call(HttpMethod.POST, "/teams", a, Map.of("name", "Familie")))
                .andExpect(status().isCreated())).get("id").asLong();
        mvc.perform(call(HttpMethod.POST, "/todos", c, body("Einschleichen", team, null, "offen")))
                .andExpect(status().isBadRequest());
    }

    @Test void leavingUnsharesOwnTasksAndRevokesAccess() throws Exception {
        var a = signedIn(newEmail());
        String bMail = newEmail();
        var b = signedIn(bMail);
        long team = team(a, b, bMail);
        long fromA = shared(a, team);
        long fromB = shared(b, team);
        assertThat(find(a, fromB)).isNotNull();
        mvc.perform(call(HttpMethod.POST, "/teams/" + team + "/leave", b, null)).andExpect(status().isNoContent());
        assertThat(find(b, fromB).get("teamId").isNull()).isTrue();
        assertThat(find(a, fromB)).isNull();
        assertThat(find(b, fromA)).isNull();
    }

    @Test void deletingTeamKeepsTasks() throws Exception {
        var a = signedIn(newEmail());
        String bMail = newEmail();
        var b = signedIn(bMail);
        long team = team(a, b, bMail);
        long task = shared(a, team);
        mvc.perform(call(HttpMethod.DELETE, "/teams/" + team, a, null)).andExpect(status().isNoContent());
        JsonNode forA = find(a, task);
        assertThat(forA).isNotNull();
        assertThat(forA.get("teamId").isNull()).isTrue();
        assertThat(find(b, task)).isNull();
    }

    @Test void invitedMemberSeesNoSharedTasks() throws Exception {
        var a = signedIn(newEmail());
        String bMail = newEmail();
        var b = signedIn(bMail);
        long team = read(mvc.perform(call(HttpMethod.POST, "/teams", a, Map.of("name", "Familie")))
                .andExpect(status().isCreated())).get("id").asLong();
        mvc.perform(call(HttpMethod.POST, "/teams/" + team + "/invitations", a, Map.of("email", bMail)))
                .andExpect(status().isCreated());
        long task = shared(a, team);
        assertThat(find(a, task)).isNotNull();
        assertThat(find(b, task)).isNull();
    }

    @Test void memberEditKeepsOwnerFields() throws Exception {
        var a = signedIn(newEmail());
        String bMail = newEmail();
        var b = signedIn(bMail);
        long team = team(a, b, bMail);
        long list = createList(a, "Haushalt");
        long task = createTask(a, body("Einkauf", team, list, "offen"));
        Map<String, Object> edit = body("Wocheneinkauf", null, null, "offen");
        edit.put("location", "Supermarkt");
        edit.put("dueDate", "2026-02-10");
        edit.put("recurrence", "weekly");
        edit.put("subtasks", List.of(Map.of("title", "Milch", "done", false)));
        put(b, task, edit).andExpect(status().isOk());
        JsonNode forA = find(a, task);
        assertThat(forA.get("name").asString()).isEqualTo("Wocheneinkauf");
        assertThat(forA.get("mine").asBoolean()).isTrue();
        assertThat(forA.get("teamId").asLong()).isEqualTo(team);
        assertThat(forA.get("categoryId").asLong()).isEqualTo(list);
        assertThat(forA.get("location").asString()).isEqualTo("Supermarkt");
        assertThat(forA.get("recurrence").asString()).isEqualTo("weekly");
        assertThat(forA.get("subtasks").size()).isEqualTo(1);
        assertThat(forA.get("subtasks").get(0).get("title").asString()).isEqualTo("Milch");
    }

    @Test void memberCompletesRecurringSharedTask() throws Exception {
        var a = signedIn(newEmail());
        String bMail = newEmail();
        var b = signedIn(bMail);
        long team = team(a, b, bMail);
        Map<String, Object> weekly = body("Putzen", team, null, "offen");
        weekly.put("dueDate", "2026-01-31");
        weekly.put("recurrence", "weekly");
        long task = createTask(a, weekly);
        Map<String, Object> done = body("Putzen", null, null, "erledigt");
        done.put("dueDate", "2026-01-31");
        done.put("recurrence", "weekly");
        put(b, task, done).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("erledigt"))
                .andExpect(jsonPath("$.dueDate").value("2026-01-31"));
    }

    @Test void removedMemberLosesAccess() throws Exception {
        var a = signedIn(newEmail());
        String bMail = newEmail();
        var b = signedIn(bMail);
        long team = team(a, b, bMail);
        long task = shared(a, team);
        long membership = 0;
        for (JsonNode t : read(mvc.perform(call(HttpMethod.GET, "/teams", a, null)).andExpect(status().isOk()))) {
            for (JsonNode m : t.get("members")) {
                if (bMail.equals(m.get("email").asString())) membership = m.get("id").asLong();
            }
        }
        assertThat(membership).isNotZero();
        mvc.perform(call(HttpMethod.DELETE, "/teams/" + team + "/members/" + membership, a, null))
                .andExpect(status().isNoContent());
        assertThat(find(b, task)).isNull();
        put(b, task, body("Weiter", null, null, "offen")).andExpect(status().isNotFound());
    }

    @Test void ownerCanUnshare() throws Exception {
        var a = signedIn(newEmail());
        String bMail = newEmail();
        var b = signedIn(bMail);
        long task = shared(a, team(a, b, bMail));
        assertThat(find(b, task)).isNotNull();
        put(a, task, body("Einkauf", null, null, "offen")).andExpect(status().isOk())
                .andExpect(jsonPath("$.teamId").value(nullValue()));
        assertThat(find(b, task)).isNull();
    }

    // T23: Account-Loeschung raeumt Gruppen auf

    void deleteAccount(MockHttpSession s) throws Exception {
        mvc.perform(call(HttpMethod.DELETE, "/auth/account", s, Map.of("password", password)))
                .andExpect(status().isNoContent());
    }

    @Test void deletingOwnerDissolvesTeamButKeepsMemberTasks() throws Exception {
        var a = signedIn(newEmail());
        String bMail = newEmail();
        var b = signedIn(bMail);
        long team = team(a, b, bMail);
        long fromB = shared(b, team);
        deleteAccount(a);
        JsonNode forB = find(b, fromB);
        assertThat(forB).isNotNull();
        assertThat(forB.get("teamId").isNull()).isTrue();
        mvc.perform(call(HttpMethod.GET, "/teams", b, null)).andExpect(status().isOk())
                .andExpect(content().json("[]"));
    }

    @Test void deletingMemberRemovesMembership() throws Exception {
        var a = signedIn(newEmail());
        String bMail = newEmail();
        var b = signedIn(bMail);
        long team = team(a, b, bMail);
        long fromA = shared(a, team);
        deleteAccount(b);
        JsonNode teams = read(mvc.perform(call(HttpMethod.GET, "/teams", a, null)).andExpect(status().isOk()));
        assertThat(teams.size()).isEqualTo(1);
        for (JsonNode m : teams.get(0).get("members")) {
            assertThat(m.get("email").asString()).isNotEqualTo(bMail);
        }
        JsonNode task = find(a, fromA);
        assertThat(task).isNotNull();
        assertThat(task.get("teamId").asLong()).isEqualTo(team);
    }

    @Test void deletingInviteeRemovesInvitation() throws Exception {
        var a = signedIn(newEmail());
        String bMail = newEmail();
        var b = signedIn(bMail);
        long team = read(mvc.perform(call(HttpMethod.POST, "/teams", a, Map.of("name", "Familie")))
                .andExpect(status().isCreated())).get("id").asLong();
        mvc.perform(call(HttpMethod.POST, "/teams/" + team + "/invitations", a, Map.of("email", bMail)))
                .andExpect(status().isCreated());
        deleteAccount(b);
        var newB = signedIn(bMail);
        mvc.perform(call(HttpMethod.GET, "/teams/invitations", newB, null)).andExpect(status().isOk())
                .andExpect(content().json("[]"));
    }

    @Test void deletingOwnerKeepsOwnSharedTasksGone() throws Exception {
        var a = signedIn(newEmail());
        String bMail = newEmail();
        var b = signedIn(bMail);
        long team = team(a, b, bMail);
        long fromA = shared(a, team);
        deleteAccount(a);
        assertThat(find(b, fromA)).isNull();
        assertThat(tasks.findById(fromA)).isEmpty();
    }
}
