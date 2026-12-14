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

    // ---- T21: Einladungen und Mitgliedschaft ----

    org.springframework.test.web.servlet.ResultActions invite(MockHttpSession s, long id, String email) throws Exception {
        return mvc.perform(call(HttpMethod.POST, "/teams/" + id + "/invitations", s, Map.of("email", email)));
    }

    org.springframework.test.web.servlet.ResultActions accept(MockHttpSession s, long id) throws Exception {
        return mvc.perform(call(HttpMethod.POST, "/teams/" + id + "/invitations/accept", s, null));
    }

    /** Neues aktives Mitglied: Einladung durch s, Annahme durch die neue Session. */
    MockHttpSession join(MockHttpSession owner, long id) throws Exception {
        String email = newEmail();
        var m = signedIn(email);
        invite(owner, id, email).andExpect(status().isCreated());
        accept(m, id).andExpect(status().isOk());
        return m;
    }

    long membershipId(MockHttpSession s, long teamId, String email) throws Exception {
        var teamsJson = read(mvc.perform(call(HttpMethod.GET, "/teams", s, null)).andExpect(status().isOk()));
        for (var t : teamsJson) {
            if (t.get("id").asLong() != teamId) continue;
            for (var m : t.get("members")) if (email.equals(m.get("email").asString())) return m.get("id").asLong();
        }
        throw new AssertionError("Mitgliedschaft nicht gefunden: " + email);
    }

    @Test void inviteAcceptFlow() throws Exception {
        var a = signedIn(newEmail());
        String emailB = newEmail();
        var b = signedIn(emailB);
        long id = create(a, "Familie");
        invite(a, id, emailB.toUpperCase()).andExpect(status().isCreated());
        mvc.perform(call(HttpMethod.GET, "/teams/invitations", b, null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].teamId").value(id))
                .andExpect(jsonPath("$[0].teamName").value("Familie"))
                .andExpect(jsonPath("$[0].invitedBy").value("Nutzer"));
        accept(b, id).andExpect(status().isOk());
        mvc.perform(call(HttpMethod.GET, "/teams", b, null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(id))
                .andExpect(jsonPath("$[0].role").value("member"));
    }

    @Test void inviteDoesNotRevealAccounts() throws Exception {
        var a = signedIn(newEmail());
        var other = signedIn(newEmail());
        String known = newEmail();
        signedIn(known);
        long id = create(a, "Familie");
        var unknownBody = read(invite(a, id, "unbekannt@example.org").andExpect(status().isCreated())
                .andExpect(jsonPath("$.members.length()").value(2)));
        var knownBody = read(invite(a, id, known).andExpect(status().isCreated())
                .andExpect(jsonPath("$.members.length()").value(3)));
        var unknownMember = unknownBody.get("members").get(1);
        var knownMember = knownBody.get("members").get(2);
        org.assertj.core.api.Assertions.assertThat(unknownMember.get("status").asString()).isEqualTo("invited");
        org.assertj.core.api.Assertions.assertThat(knownMember.get("status").asString()).isEqualTo("invited");
        org.assertj.core.api.Assertions.assertThat(unknownMember.get("displayName").isNull()).isTrue();
        org.assertj.core.api.Assertions.assertThat(knownMember.get("displayName").isNull()).isTrue();
        org.assertj.core.api.Assertions.assertThat(knownBody.get("members").get(2).propertyNames())
                .containsExactlyInAnyOrderElementsOf(unknownMember.propertyNames());
    }

    @Test void duplicateInviteConflict() throws Exception {
        var a = signedIn(newEmail());
        String emailB = newEmail();
        signedIn(emailB);
        long id = create(a, "Familie");
        invite(a, id, emailB).andExpect(status().isCreated());
        invite(a, id, emailB.toUpperCase()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Diese Adresse ist bereits eingeladen oder Mitglied."));
    }

    @Test void memberCannotInvite() throws Exception {
        var a = signedIn(newEmail());
        long id = create(a, "Familie");
        var b = join(a, id);
        invite(b, id, newEmail()).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Nur die Gruppenleitung darf das."));
    }

    @Test void declineRemovesInvitation() throws Exception {
        var a = signedIn(newEmail());
        String emailB = newEmail();
        var b = signedIn(emailB);
        long id = create(a, "Familie");
        invite(a, id, emailB).andExpect(status().isCreated());
        mvc.perform(call(HttpMethod.DELETE, "/teams/" + id + "/invitations/mine", b, null))
                .andExpect(status().isNoContent());
        mvc.perform(call(HttpMethod.GET, "/teams/invitations", b, null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test void ownerRemovesAndMemberLeaves() throws Exception {
        String emailA = newEmail();
        var a = signedIn(emailA);
        long id = create(a, "Familie");
        String emailB = newEmail();
        var b = signedIn(emailB);
        invite(a, id, emailB).andExpect(status().isCreated());
        accept(b, id).andExpect(status().isOk());
        var c = join(a, id);
        mvc.perform(call(HttpMethod.DELETE, "/teams/" + id + "/members/" + membershipId(a, id, emailB), a, null))
                .andExpect(status().isNoContent());
        mvc.perform(call(HttpMethod.POST, "/teams/" + id + "/leave", c, null))
                .andExpect(status().isNoContent());
        mvc.perform(call(HttpMethod.GET, "/teams", a, null))
                .andExpect(jsonPath("$[0].members.length()").value(1))
                .andExpect(jsonPath("$[0].members[0].role").value("owner"));
        mvc.perform(call(HttpMethod.GET, "/teams", b, null)).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(call(HttpMethod.GET, "/teams", c, null)).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(call(HttpMethod.POST, "/teams/" + id + "/leave", a, null))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Die Gruppenleitung kann die Gruppe nur löschen."));
        mvc.perform(call(HttpMethod.DELETE, "/teams/" + id + "/members/" + membershipId(a, id, emailA), a, null))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Die Gruppenleitung kann die Gruppe nur löschen."));
    }

    @Test void invitedButNotAcceptedSeesNoTeamTasks() throws Exception {
        var a = signedIn(newEmail());
        String emailB = newEmail();
        var b = signedIn(emailB);
        long id = create(a, "Familie");
        invite(a, id, emailB).andExpect(status().isCreated());
        mvc.perform(call(HttpMethod.GET, "/teams", b, null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test void memberLimit() throws Exception {
        var a = signedIn(newEmail());
        long id = create(a, "Familie");
        for (int i = 1; i < 20; i++) invite(a, id, newEmail()).andExpect(status().isCreated());
        invite(a, id, newEmail()).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Eine Gruppe hat höchstens 20 Mitglieder."));
    }

    // Limits ist in-memory, der Schluessel enthaelt die Account-ID: eigener Account = eigenes Fenster.
    @Test void inviteIsRateLimited() throws Exception {
        var a = signedIn(newEmail());
        long first = create(a, "Eins");
        long second = create(a, "Zwei");
        for (int i = 0; i < 30; i++) invite(a, i < 15 ? first : second, newEmail()).andExpect(status().isCreated());
        invite(a, second, newEmail()).andExpect(status().isTooManyRequests());
    }

    @Test void memberGets403ForOwnerActions() throws Exception {
        var a = signedIn(newEmail());
        long id = create(a, "Familie");
        var b = join(a, id);
        mvc.perform(call(HttpMethod.PUT, "/teams/" + id, b, Map.of("name", "Fremd")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Nur die Gruppenleitung darf das."));
        mvc.perform(call(HttpMethod.DELETE, "/teams/" + id, b, null))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Nur die Gruppenleitung darf das."));
    }

    @Test void invitedSeesTeamAs404() throws Exception {
        var a = signedIn(newEmail());
        String emailB = newEmail();
        var b = signedIn(emailB);
        long id = create(a, "Familie");
        invite(a, id, emailB).andExpect(status().isCreated());
        mvc.perform(call(HttpMethod.PUT, "/teams/" + id, b, Map.of("name", "Fremd")))
                .andExpect(status().isNotFound());
        mvc.perform(call(HttpMethod.DELETE, "/teams/" + id, b, null)).andExpect(status().isNotFound());
    }

    @Test void deletingMemberAccountKeepsTeam() throws Exception {
        var a = signedIn(newEmail());
        long id = create(a, "Familie");
        var b = join(a, id);
        mvc.perform(call(HttpMethod.DELETE, "/auth/account", b, Map.of("password", password)))
                .andExpect(status().isNoContent());
        mvc.perform(call(HttpMethod.GET, "/teams", a, null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].members.length()").value(1));
    }

    @Test void cannotAcceptForeignInvitation() throws Exception {
        var a = signedIn(newEmail());
        var c = signedIn(newEmail());
        long id = create(a, "Familie");
        invite(a, id, newEmail()).andExpect(status().isCreated());
        accept(c, id).andExpect(status().isNotFound());
    }

    @Test void invitationsNeedLogin() throws Exception {
        mvc.perform(call(HttpMethod.GET, "/teams/invitations", null, null)).andExpect(status().isUnauthorized());
    }
}
