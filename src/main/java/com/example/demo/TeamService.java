package com.example.demo;

import jakarta.validation.constraints.*;
import java.time.Clock;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.hibernate.Hibernate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Geschäftslogik für Gruppen: anlegen, auflisten, umbenennen, löschen.
 * Nicht-Mitglieder bekommen 404 (die Gruppe ist für sie unsichtbar), Mitglieder ohne
 * Leitungsrecht bekommen 403.
 */
@Service
@Transactional
class TeamService {
    record Draft(@NotBlank @Size(max = 60) String name) {}
    // displayName ist bei offenen Einladungen null, damit keine Account-Daten durchsickern.
    record MemberView(long id, String email, String displayName, String role, String status) {}
    // role = Rolle des Aufrufers in dieser Gruppe.
    record View(long id, String name, String role, List<MemberView> members) {}

    static final int LIMIT = 10;
    static final int NAME_MAX = 60;

    private final Teams teams;
    private final Memberships memberships;
    private final Accounts accounts;
    private final Clock clock;

    TeamService(Teams teams, Memberships memberships, Accounts accounts, Clock clock) {
        this.teams = teams;
        this.memberships = memberships;
        this.accounts = accounts;
        this.clock = clock;
    }

    // Name kürzen und prüfen; codePointCount zählt echte Zeichen (Emojis).
    private static String cleanName(String raw) {
        String name = raw.strip();
        int length = name.codePointCount(0, name.length());
        if (length < 1 || length > NAME_MAX) throw new ApiError(400, "Der Gruppenname muss 1–60 Zeichen lang sein.");
        return name;
    }

    /** Aktive Mitgliedschaft des Nutzers, sonst 404 (auch für nur Eingeladene: sie sehen die Gruppe noch nicht). */
    Membership active(UUID me, long teamId) {
        return memberships.findByTeamIdAndAccountIdAndStatus(teamId, me, "active")
                .orElseThrow(() -> new ApiError(404, "Gruppe nicht gefunden."));
    }

    /** Nur die Gruppenleitung darf weiter, sonst 403. */
    void requireOwner(Membership m) {
        if (!"owner".equals(m.role)) throw new ApiError(403, "Nur die Gruppenleitung darf das.");
    }

    // LAZY-Proxy-Falle: Lädt man Mitgliedschaften, legt Hibernate für team/account Proxys an. Ein späteres
    // findById liefert dann denselben Proxy, und Feldzugriff (t.id, t.name) greift ins Leere (null; Schreiben geht verloren).
    // Hibernate.unproxy gibt die echte, geladene Instanz zurück.
    private static <T> T real(T entity) {
        @SuppressWarnings("unchecked") T r = (T) Hibernate.unproxy(entity);
        return r;
    }

    // Baut Views für mehrere Gruppen mit fester Zahl an Abfragen (Mitglieder und Accounts als Batch).
    private List<View> views(UUID me, List<Team> list) {
        if (list.isEmpty()) return List.of();
        Map<Long, List<Membership>> byTeam = memberships.findByTeamIdIn(list.stream().map(t -> t.id).toList())
                .stream().collect(Collectors.groupingBy(m -> m.teamId));
        Set<UUID> accountIds = byTeam.values().stream().flatMap(List::stream)
                .map(m -> m.accountId).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<UUID, String> names = accounts.findAllById(accountIds).stream().map(TeamService::real)
                .collect(Collectors.toMap(a -> a.id, a -> a.displayName));
        List<View> result = new ArrayList<>();
        for (Team t : list) {
            List<Membership> members = byTeam.getOrDefault(t.id, List.of());
            String role = members.stream().filter(m -> me.equals(m.accountId)).map(m -> m.role).findFirst().orElse("member");
            List<MemberView> mv = members.stream()
                    .sorted(Comparator.comparing((Membership m) -> !"owner".equals(m.role)).thenComparing(m -> m.id))
                    .map(m -> new MemberView(m.id, m.email,
                            "active".equals(m.status) && m.accountId != null ? names.get(m.accountId) : null,
                            m.role, m.status))
                    .toList();
            result.add(new View(t.id, t.name, role, mv));
        }
        return result;
    }

    /** Alle Gruppen, in denen der Nutzer aktives Mitglied ist (offene Einladungen zählen nicht). */
    @Transactional(readOnly = true)
    public List<View> list(UUID me) {
        List<Long> ids = memberships.findByAccountIdAndStatus(me, "active").stream().map(m -> m.teamId).toList();
        List<Team> found = teams.findAllById(ids).stream().map(TeamService::real).collect(Collectors.toCollection(ArrayList::new));
        found.sort(Comparator.comparing((Team t) -> t.name.toLowerCase(Locale.ROOT)).thenComparing(t -> t.id));
        return views(me, found);
    }

    /** Legt eine Gruppe an; der Gründer wird Leitung und aktives Mitglied. Limit: 10 eigene Gruppen. */
    public View create(UUID me, Draft d) {
        if (teams.countByOwnerId(me) >= LIMIT) throw new ApiError(400, "Du kannst höchstens 10 Gruppen leiten.");
        Account account = real(accounts.findById(me).orElseThrow(() -> new ApiError(401, "Nicht angemeldet.")));
        Team t = new Team();
        t.owner = account;
        t.ownerId = me;
        t.name = cleanName(d.name());
        t.createdAt = clock.instant();
        teams.save(t);
        Membership m = new Membership();
        m.team = t;
        m.teamId = t.id;
        m.account = account;
        m.accountId = me;
        // Account.email ist schon normalisiert gespeichert, deshalb direkt übernehmen.
        m.email = account.email;
        m.role = "owner";
        m.status = "active";
        m.invitedAt = clock.instant();
        memberships.save(m);
        return views(me, List.of(t)).get(0);
    }

    /** Benennt eine Gruppe um (nur Leitung). */
    public View rename(UUID me, long id, Draft d) {
        requireOwner(active(me, id));
        Team t = real(teams.findById(id).orElseThrow(() -> new ApiError(404, "Gruppe nicht gefunden.")));
        t.name = cleanName(d.name());
        return views(me, List.of(t)).get(0);
    }

    /** Löscht eine Gruppe samt aller Mitgliedschaften und Einladungen (nur Leitung). */
    public void delete(UUID me, long id) {
        requireOwner(active(me, id));
        memberships.deleteAll(memberships.findByTeamId(id));
        // Mitgliedschaften zuerst in die DB schreiben, sonst verletzt das Löschen der Gruppe den Fremdschlüssel.
        memberships.flush();
        teams.deleteById(id);
    }
}
