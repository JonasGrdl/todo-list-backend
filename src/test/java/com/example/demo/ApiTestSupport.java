package com.example.demo;

import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@ActiveProfiles("test")
abstract class ApiTestSupport {
    @Autowired WebApplicationContext app;
    @Autowired ObjectMapper json;
    @Autowired Accounts accounts;
    @Autowired TaskRepository tasks;
    @MockitoBean Mailer mail;
    @MockitoBean Clock clock;
    MockMvc mvc;
    final String password = "ein sehr langes Passwort";
    final AtomicReference<String> token = new AtomicReference<>();
    Instant now = Instant.parse("2026-01-31T10:00:00Z");

    @BeforeEach void setUpApi() {
        mvc = MockMvcBuilders.webAppContextSetup(app).apply(springSecurity()).build();
        when(clock.instant()).thenReturn(now);
        when(mail.send(anyString(), anyString())).thenAnswer(inv -> {
            token.set(inv.getArgument(1));
            return true;
        });
    }

    void at(Instant instant) {
        now = instant;
        when(clock.instant()).thenReturn(instant);
    }

    String newEmail() { return UUID.randomUUID() + "@example.org"; }

    /** Login mit eigener zufaelliger RemoteAddr (eigene Rate-Limit-Fenster). */
    ResultActions login(String email, String pw) throws Exception {
        return mvc.perform(call(HttpMethod.POST, "/auth/login", new MockHttpSession(),
                Map.of("email", email, "password", pw)));
    }

    /** Zweite Anmeldung desselben, bereits bestaetigten Accounts. */
    MockHttpSession loginAgain(String email) throws Exception {
        var result = login(email, password).andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("authenticated")).andReturn();
        return (MockHttpSession) result.getRequest().getSession(false);
    }

    /** register + verify + login; liefert die Session des Logins. */
    MockHttpSession signedIn(String email) throws Exception {
        mvc.perform(call(HttpMethod.POST, "/auth/register", null,
                Map.of("email", email, "displayName", "Nutzer", "password", password)))
                .andExpect(status().isAccepted());
        mvc.perform(call(HttpMethod.POST, "/auth/verify", null, Map.of("token", token.get())))
                .andExpect(status().isNoContent());
        return loginAgain(email);
    }

    MockHttpServletRequestBuilder call(HttpMethod method, String path, MockHttpSession session, Object body) {
        String ip = UUID.randomUUID().toString();
        MockHttpServletRequestBuilder request = MockMvcRequestBuilders.request(method, path)
                .with(r -> { r.setRemoteAddr(ip); return r; }).with(csrf());
        if (session != null) request.session(session);
        if (body != null) request.contentType("application/json").content(json.writeValueAsString(body));
        return request;
    }

    JsonNode read(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }

    long createTask(MockHttpSession s, Map<String, ?> body) throws Exception {
        return read(mvc.perform(call(HttpMethod.POST, "/todos", s, body)).andExpect(status().isCreated()))
                .get("id").asLong();
    }
}
