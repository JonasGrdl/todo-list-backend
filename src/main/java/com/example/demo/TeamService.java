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
    // Einzuladende Adresse; der Kompakt-Konstruktor normalisiert wie AuthController (strip + lowercase),
    // damit "Anna@Example.org " und "anna@example.org" dieselbe Adresse sind.
    record Invite(@NotBlank @Email @Size(max = 254) String email) {
        Invite { email = email == null ? null : email.strip().toLowerCase(Locale.ROOT); }
    }
    // Eine offene Einladung aus Sicht der eingeladenen Person; invitedBy ist der Anzeigename der Leitung.
    record InvitationView(long teamId, String teamName, String invitedBy) {}
    // displayName ist bei offenen Einladungen null, damit keine Account-Daten durchsickern.
    record MemberView(long id, String email, String displayName, String role, String status) {}
    // role = Rolle des Aufrufers in dieser Gruppe.
    record View(long id, String name, String role, List<MemberView> members) {}

    static final int LIMIT = 10;
    static final int NAME_MAX = 60;
    // Höchstzahl Einträge je Gruppe (Leitung, Mitglieder und offene Einladungen zusammen).
    static final int MEMBER_MAX = 20;
    static final String OWNER_STAYS = "Die Gruppenleitung kann die Gruppe nur löschen.";
    private final Limits limits;

    private final Teams teams;
    private final Memberships memberships;
    private final Accounts accounts;
    private final Clock clock;
    private final TaskRepository tasks;

    TeamService(Teams teams, Memberships memberships, Accounts accounts, Clock clock, Limits limits,
                TaskRepository tasks) {
        this.tasks = tasks;
        this.limits = limits;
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
        // Aufgaben bleiben erhalten, nur das Teilen endet (sonst scheitert der Fremdschlüssel task.team_id).
        tasks.clearTeam(id);
        memberships.deleteAll(memberships.findByTeamId(id));
        // Mitgliedschaften zuerst in die DB schreiben, sonst verletzt das Löschen der Gruppe den Fremdschlüssel.
        memberships.flush();
        teams.deleteById(id);
    }

    /**
     * Lädt eine Adresse ein (nur Leitung). Reihenfolge bewusst: erst Zugriff (404/403), dann Rate-Limit,
     * dann Gruppe sperren, damit zwei gleichzeitige Einladungen Limit und Duplikatprüfung nicht umgehen.
     * Es wird nie nachgesehen, ob zur Adresse ein Account existiert: die Antwort ist immer gleich.
     */
    public View invite(UUID me, long id, Invite in) {
        requireOwner(active(me, id));
        limits.check("invite:" + me, 30, 3600);
        Team t = real(teams.lock(id).orElseThrow(() -> new ApiError(404, "Gruppe nicht gefunden.")));
        if (memberships.findByTeamIdAndEmail(id, in.email()).isPresent())
            throw new ApiError(409, "Diese Adresse ist bereits eingeladen oder Mitglied.");
        if (memberships.countByTeamId(id) >= MEMBER_MAX)
            throw new ApiError(400, "Eine Gruppe hat höchstens 20 Mitglieder.");
        Membership m = new Membership();
        m.team = t;
        m.teamId = t.id;
        m.email = in.email();
        m.role = "member";
        m.status = "invited";
        m.invitedAt = clock.instant();
        try {
            // saveAndFlush: der Unique-Constraint (team_id, email) greift sofort und nicht erst beim Commit.
            memberships.saveAndFlush(m);
        } catch (org.springframework.dao.DataIntegrityViolationException e) {
            throw new ApiError(409, "Diese Adresse ist bereits eingeladen oder Mitglied.");
        }
        return views(me, List.of(t)).get(0);
    }

    // E-Mail-Adresse des eingeloggten Accounts (bereits normalisiert gespeichert).
    private String emailOf(UUID me) {
        return real(accounts.findById(me).orElseThrow(() -> new ApiError(401, "Nicht angemeldet."))).email;
    }

    // Eigene offene Einladung in dieser Gruppe, sonst 404.
    private Membership myInvitation(UUID me, long teamId) {
        return memberships.findByTeamIdAndEmail(teamId, emailOf(me))
                .filter(m -> "invited".equals(m.status))
                .orElseThrow(() -> new ApiError(404, "Einladung nicht gefunden."));
    }

    /** Offene Einladungen an die E-Mail-Adresse des Nutzers. */
    @Transactional(readOnly = true)
    public List<InvitationView> invitations(UUID me) {
        List<Membership> open = memberships.findByEmailAndStatus(emailOf(me), "invited");
        if (open.isEmpty()) return List.of();
        List<Team> found = teams.findAllById(open.stream().map(m -> m.teamId).toList()).stream().map(TeamService::real).toList();
        Map<UUID, String> owners = accounts.findAllById(found.stream().map(t -> t.ownerId).collect(Collectors.toSet()))
                .stream().map(TeamService::real).collect(Collectors.toMap(a -> a.id, a -> a.displayName));
        return found.stream()
                .sorted(Comparator.comparing((Team t) -> t.name.toLowerCase(Locale.ROOT)).thenComparing(t -> t.id))
                .map(t -> new InvitationView(t.id, t.name, owners.get(t.ownerId))).toList();
    }

    /** Nimmt die eigene Einladung an: Account eintragen, Status active. */
    public View accept(UUID me, long id) {
        Membership m = myInvitation(me, id);
        m.account = real(accounts.findById(me).orElseThrow(() -> new ApiError(401, "Nicht angemeldet.")));
        m.accountId = me;
        m.status = "active";
        Team t = real(teams.findById(id).orElseThrow(() -> new ApiError(404, "Einladung nicht gefunden.")));
        return views(me, List.of(t)).get(0);
    }

    /** Lehnt die eigene Einladung ab (Eintrag wird gelöscht). */
    public void decline(UUID me, long id) { memberships.delete(myInvitation(me, id)); }

    /** Entfernt ein Mitglied oder eine Einladung (nur Leitung). Fremde Mitgliedschaft-IDs ergeben 404. */
    public void removeMember(UUID me, long id, long membershipId) {
        requireOwner(active(me, id));
        Membership m = memberships.findById(membershipId).filter(x -> id == x.teamId)
                .orElseThrow(() -> new ApiError(404, "Mitglied nicht gefunden."));
        if ("owner".equals(m.role)) throw new ApiError(400, OWNER_STAYS);
        memberships.delete(m);
        // Nur bei angenommener Mitgliedschaft gibt es Aufgaben; reine Einladungen haben keinen Account.
        if (m.accountId != null) tasks.clearTeamForOwner(id, m.accountId);
    }

    /** Verlässt die Gruppe; die Leitung kann das nicht. */
    public void leave(UUID me, long id) {
        Membership m = active(me, id);
        if ("owner".equals(m.role)) throw new ApiError(400, OWNER_STAYS);
        memberships.delete(m);
        // Eigene geteilte Aufgaben werden privat; der Zugriff auf fremde endet durch die Sichtbarkeitsabfrage.
        tasks.clearTeamForOwner(id, me);
    }
}
