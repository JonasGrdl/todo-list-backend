package com.example.demo;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.util.UUID;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Meldet Sessions ab, deren Passwort-Version veraltet ist (Entscheidung 11).
 * Beim Login speichert die Session die Version des Accounts; beim Passwortwechsel wird die
 * Version im Account erhöht. Weicht die Session-Version ab (oder fehlt sie), ist die Session
 * ungültig: sie wird beendet und der SecurityContext geleert. Geschützte Pfade antworten danach
 * über den AuthenticationEntryPoint (SecurityConfig) mit 401 und Meldung, öffentliche Pfade laufen anonym weiter.
 * Sessions aus der Zeit vor diesem Feature haben kein Attribut und werden dadurch einmalig abgemeldet.
 */
class CredentialsVersionFilter extends OncePerRequestFilter {
    static final String ATTRIBUTE = "credentials-version";
    /** Request-Attribut: die Session dieser Anfrage wurde wegen veralteter Version beendet. */
    static final String EXPIRED_ATTRIBUTE = "credentials-version-expired";
    static final String EXPIRED_MESSAGE = "{\"message\":\"Die Sitzung ist abgelaufen.\"}";
    private final Accounts accounts;

    CredentialsVersionFilter(Accounts accounts) { this.accounts = accounts; }

    @Override protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                              FilterChain chain) throws IOException, ServletException {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        HttpSession session = request.getSession(false);
        // Nur angemeldete Nutzer mit Session prüfen (anonyme Anfragen laufen unverändert durch).
        if (session != null && auth != null && auth.isAuthenticated() && auth.getPrincipal() instanceof UUID id) {
            // Eine schlanke Abfrage pro Anfrage; leer = Account existiert nicht mehr.
            Long current = accounts.credentialsVersion(id).orElse(null);
            if (current == null || !current.equals(session.getAttribute(ATTRIBUTE))) {
                session.invalidate();
                SecurityContextHolder.clearContext();
                // Keine eigene Pfadliste hier: Der Filter markiert nur die Anfrage. Verlangt SecurityConfig
                // für den Pfad eine Anmeldung, antwortet der AuthenticationEntryPoint mit 401 und der
                // Meldung unten; öffentliche Pfade (Login, Session-Status ...) laufen anonym weiter.
                request.setAttribute(EXPIRED_ATTRIBUTE, Boolean.TRUE);
            }
        }
        chain.doFilter(request, response);
    }
}
