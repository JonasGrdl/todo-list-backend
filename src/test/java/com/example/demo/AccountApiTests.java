package com.example.demo;

import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockHttpSession;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class AccountApiTests extends ApiTestSupport {
    final String newPassword = "ein neues langes Passwort";

    Map<String, String> change(String current, String next) {
        return Map.of("currentPassword", current, "newPassword", next);
    }

    @Test void profileShowsEmailAndName() throws Exception {
        String mixed = "Mia." + UUID.randomUUID() + "@Example.org";
        var session = signedIn(mixed);
        mvc.perform(call(HttpMethod.GET, "/auth/profile", session, null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(mixed.toLowerCase(Locale.ROOT)))
                .andExpect(jsonPath("$.displayName").value("Nutzer"));
    }

    @Test void profileRequiresLogin() throws Exception {
        mvc.perform(call(HttpMethod.GET, "/auth/profile", null, null)).andExpect(status().isUnauthorized());
    }

    @Test void wrongCurrentPasswordIsRejected() throws Exception {
        String email = newEmail();
        var session = signedIn(email);
        mvc.perform(call(HttpMethod.PUT, "/auth/password", session, change("falsch falsch falsch", newPassword)))
                .andExpect(status().isBadRequest());
        login(email, password).andExpect(status().isOk()).andExpect(jsonPath("$.state").value("authenticated"));
    }

    @Test void newPasswordTooShort() throws Exception {
        var session = signedIn(newEmail());
        mvc.perform(call(HttpMethod.PUT, "/auth/password", session, change(password, "kurz")))
                .andExpect(status().isBadRequest());
    }

    @Test void changePasswordWorks() throws Exception {
        String email = newEmail();
        var session = signedIn(email);
        mvc.perform(call(HttpMethod.PUT, "/auth/password", session, change(password, newPassword)))
                .andExpect(status().isNoContent());
        login(email, password).andExpect(status().isUnauthorized());
        login(email, newPassword).andExpect(status().isOk()).andExpect(jsonPath("$.state").value("authenticated"));
        mvc.perform(call(HttpMethod.GET, "/todos", session, null)).andExpect(status().isOk());
    }

    @Test void changePasswordLogsOutOtherSessions() throws Exception {
        String email = newEmail();
        MockHttpSession first = signedIn(email);
        MockHttpSession second = loginAgain(email);
        mvc.perform(call(HttpMethod.GET, "/todos", second, null)).andExpect(status().isOk());
        mvc.perform(call(HttpMethod.PUT, "/auth/password", first, change(password, newPassword)))
                .andExpect(status().isNoContent());
        mvc.perform(call(HttpMethod.GET, "/todos", first, null)).andExpect(status().isOk());
        mvc.perform(call(HttpMethod.GET, "/todos", second, null)).andExpect(status().isUnauthorized());
    }

    @Test void staleSessionOnPublicPathIsAnonymous() throws Exception {
        String email = newEmail();
        MockHttpSession first = signedIn(email);
        MockHttpSession second = loginAgain(email);
        mvc.perform(call(HttpMethod.PUT, "/auth/password", first, change(password, newPassword)))
                .andExpect(status().isNoContent());
        mvc.perform(call(HttpMethod.GET, "/auth/session", second, null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("anonymous"));
        login(email, newPassword).andExpect(status().isOk()).andExpect(jsonPath("$.state").value("authenticated"));
    }

    @Test void protectedAuthPathsAfterPasswordChangeGive401Json() throws Exception {
        String email = newEmail();
        MockHttpSession first = signedIn(email);
        // Pro Pfad eine eigene Session: der Filter beendet die veraltete Session bei der ersten Anfrage,
        // spaetere Anfragen mit demselben Cookie sind anonym (401 ohne Body).
        Map<String, MockHttpSession> stale = new LinkedHashMap<>();
        for (String path : List.of("/auth/profile", "/auth/settings", "/todos", "/auth/session")) {
            stale.put(path, loginAgain(email));
        }
        mvc.perform(call(HttpMethod.PUT, "/auth/password", first, change(password, newPassword)))
                .andExpect(status().isNoContent());
        for (String path : List.of("/auth/profile", "/auth/settings", "/todos")) {
            mvc.perform(call(HttpMethod.GET, path, stale.get(path), null))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.message").value("Die Sitzung ist abgelaufen."));
        }
        mvc.perform(call(HttpMethod.GET, "/auth/session", stale.get("/auth/session"), null))
                .andExpect(status().isOk());
    }

    @Test void sessionWithoutVersionAttributeIsLoggedOut() throws Exception {
        var session = signedIn(newEmail());
        mvc.perform(call(HttpMethod.GET, "/todos", session, null)).andExpect(status().isOk());
        session.removeAttribute("credentials-version");
        mvc.perform(call(HttpMethod.GET, "/todos", session, null)).andExpect(status().isUnauthorized());
    }

    @Test void passwordLengthCountsCodepoints() throws Exception {
        String emoji = new String(Character.toChars(0x1F600));
        String fifteen = emoji.repeat(15);
        assertThat(fifteen.length()).isEqualTo(30);
        var session = signedIn(newEmail());
        mvc.perform(call(HttpMethod.PUT, "/auth/password", session, change(password, emoji.repeat(14))))
                .andExpect(status().isBadRequest());
        mvc.perform(call(HttpMethod.PUT, "/auth/password", session, change(password, fifteen)))
                .andExpect(status().isNoContent());
    }

    @Test void passwordChangeIsRateLimited()throws Exception {
        var session = signedIn(newEmail());
        for (int i = 0; i < 8; i++) {
            mvc.perform(call(HttpMethod.PUT, "/auth/password", session, change("falsch falsch falsch", newPassword)))
                    .andExpect(status().isBadRequest());
        }
        mvc.perform(call(HttpMethod.PUT, "/auth/password", session, change(password, newPassword)))
                .andExpect(status().isTooManyRequests());
    }

    @Test void passwordChangeNeedsCsrf() throws Exception {
        var session = signedIn(newEmail());
        mvc.perform(put("/auth/password").session(session).contentType("application/json")
                .content(json.writeValueAsString(change(password, newPassword))))
                .andExpect(status().isForbidden());
    }

    @Test void unknownPathsStayDenied() throws Exception {
        var session = signedIn(newEmail());
        mvc.perform(call(HttpMethod.GET, "/admin", session, null)).andExpect(status().isForbidden());
    }

    Map<String, String> deletion(String pw) {
        return Map.of("password", pw);
    }

    @Test void deleteAccountRemovesDataAndLogsOut() throws Exception {
        String email = newEmail();
        var session = signedIn(email);
        long id = createTask(session, Map.of("name", "Weg damit"));
        mvc.perform(call(HttpMethod.DELETE, "/auth/account", session, deletion(password)))
                .andExpect(status().isNoContent());
        mvc.perform(call(HttpMethod.GET, "/todos", session, null)).andExpect(status().isUnauthorized());
        assertThat(tasks.findById(id)).isEmpty();
        assertThat(accounts.findByEmail(email)).isEmpty();
        login(email, password).andExpect(status().isUnauthorized());
        clearInvocations(mail);
        mvc.perform(call(HttpMethod.POST, "/auth/register", null,
                Map.of("email", email, "displayName", "Nutzer", "password", password)))
                .andExpect(status().isAccepted());
        verify(mail).send(eq(email), anyString());
    }

    @Test void deleteAccountNeedsPassword() throws Exception {
        String email = newEmail();
        var session = signedIn(email);
        mvc.perform(call(HttpMethod.DELETE, "/auth/account", session, deletion("falsch falsch falsch")))
                .andExpect(status().isBadRequest());
        assertThat(accounts.findByEmail(email)).isPresent();
        mvc.perform(call(HttpMethod.GET, "/todos", session, null)).andExpect(status().isOk());
    }

    @Test void deleteAccountKeepsOtherUsers() throws Exception {
        var a = signedIn(newEmail());
        var b = signedIn(newEmail());
        createTask(a, Map.of("name", "von A"));
        long bTask = createTask(b, Map.of("name", "von B"));
        mvc.perform(call(HttpMethod.DELETE, "/auth/account", a, deletion(password)))
                .andExpect(status().isNoContent());
        mvc.perform(call(HttpMethod.GET, "/todos", b, null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(bTask))
                .andExpect(jsonPath("$[0].name").value("von B"));
    }

    @Test void deleteAccountNeedsCsrf() throws Exception {
        String email = newEmail();
        var session = signedIn(email);
        mvc.perform(delete("/auth/account").session(session).contentType("application/json")
                .content(json.writeValueAsString(deletion(password))))
                .andExpect(status().isForbidden());
        assertThat(accounts.findByEmail(email)).isPresent();
    }

    @Test void deleteAccountLogsOutOtherSessions() throws Exception {
        String email = newEmail();
        MockHttpSession first = signedIn(email);
        MockHttpSession second = loginAgain(email);
        mvc.perform(call(HttpMethod.GET, "/todos", second, null)).andExpect(status().isOk());
        mvc.perform(call(HttpMethod.DELETE, "/auth/account", first, deletion(password)))
                .andExpect(status().isNoContent());
        mvc.perform(call(HttpMethod.GET, "/todos", second, null)).andExpect(status().isUnauthorized());
    }

    @Test void deleteAccountIsRateLimited() throws Exception {
        String email = newEmail();
        var session = signedIn(email);
        for (int i = 0; i < 8; i++) {
            mvc.perform(call(HttpMethod.DELETE, "/auth/account", session, deletion("falsch falsch falsch")))
                    .andExpect(status().isBadRequest());
        }
        mvc.perform(call(HttpMethod.DELETE, "/auth/account", session, deletion(password)))
                .andExpect(status().isTooManyRequests());
        assertThat(accounts.findByEmail(email)).isPresent();
    }

    @Test void deleteAccountWithoutBodyIs400() throws Exception {
        String email = newEmail();
        var session = signedIn(email);
        mvc.perform(call(HttpMethod.DELETE, "/auth/account", session, null))
                .andExpect(status().isBadRequest());
        assertThat(accounts.findByEmail(email)).isPresent();
    }

    // T26: Einstellung Benachrichtigungen

    Map<String, Object> settings(boolean on) {
        return Map.of("notificationsEnabled", on);
    }

    @Test void settingsDefaultOff() throws Exception {
        var session = signedIn(newEmail());
        mvc.perform(call(HttpMethod.GET, "/auth/settings", session, null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.notificationsEnabled").value(false));
    }

    @Test void settingsCanBeSaved() throws Exception {
        var session = signedIn(newEmail());
        mvc.perform(call(HttpMethod.PUT, "/auth/settings", session, settings(true)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.notificationsEnabled").value(true));
        mvc.perform(call(HttpMethod.GET, "/auth/settings", session, null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.notificationsEnabled").value(true));
    }

    @Test void settingsNeedValue() throws Exception {
        var session = signedIn(newEmail());
        mvc.perform(call(HttpMethod.PUT, "/auth/settings", session, Map.of()))
                .andExpect(status().isBadRequest());
    }

    @Test void settingsRequireLogin() throws Exception {
        mvc.perform(call(HttpMethod.GET, "/auth/settings", null, null)).andExpect(status().isUnauthorized());
    }

    @Test void settingsNeedCsrf() throws Exception {
        var session = signedIn(newEmail());
        mvc.perform(put("/auth/settings").session(session).contentType("application/json")
                .content(json.writeValueAsString(settings(true))))
                .andExpect(status().isForbidden());
    }

    @Test void settingsArePerAccount() throws Exception {
        var a = signedIn(newEmail());
        var b = signedIn(newEmail());
        mvc.perform(call(HttpMethod.PUT, "/auth/settings", a, settings(true))).andExpect(status().isOk());
        mvc.perform(call(HttpMethod.GET, "/auth/settings", b, null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.notificationsEnabled").value(false));
    }
}
