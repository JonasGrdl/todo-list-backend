package com.example.demo;

import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockHttpSession;
import static org.assertj.core.api.Assertions.assertThat;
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
}
