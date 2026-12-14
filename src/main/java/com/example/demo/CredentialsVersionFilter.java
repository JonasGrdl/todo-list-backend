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
 * ungültig: sie wird beendet und die Anfrage bekommt 401.
 * Sessions aus der Zeit vor diesem Feature haben kein Attribut und werden dadurch einmalig abgemeldet.
 */
class CredentialsVersionFilter extends OncePerRequestFilter {
    static final String ATTRIBUTE = "credentials-version";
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
                // Öffentliche /auth-Pfade (Login, Session-Status, CSRF, Logout ...) arbeiten danach
                // als anonym weiter, damit ein Nutzer mit veraltetem Cookie sich neu anmelden kann.
                if (isPublicAuthPath(request)) {
                    chain.doFilter(request, response);
                    return;
                }
                response.setStatus(401);
                response.setContentType("application/json;charset=UTF-8");
                response.getWriter().write("{\"message\":\"Die Sitzung ist abgelaufen.\"}");
                return;
            }
        }
        chain.doFilter(request, response);
    }

    private static boolean isPublicAuthPath(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        if (!path.startsWith("/auth/")) return false;
        return !(path.equals("/auth/profile") || path.equals("/auth/password")
                || path.equals("/auth/account") || path.equals("/auth/settings"));
    }
}
