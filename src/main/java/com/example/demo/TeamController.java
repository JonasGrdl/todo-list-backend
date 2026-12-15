package com.example.demo;

import jakarta.validation.Valid;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/** HTTP-Schnittstelle für Gruppen unter /teams. Die Nutzer-ID kommt aus der Session. */
@RestController
@RequestMapping({"/teams", "/todos/teams"})
class TeamController {
    private final TeamService service;
    TeamController(TeamService service) { this.service = service; }

    /** GET /teams: alle Gruppen, in denen ich aktives Mitglied bin. */
    @GetMapping List<TeamService.View> list(@AuthenticationPrincipal UUID me) { return service.list(me); }

    /** POST /teams: legt eine Gruppe an (201). */
    @PostMapping @ResponseStatus(HttpStatus.CREATED)
    TeamService.View create(@AuthenticationPrincipal UUID me, @Valid @RequestBody TeamService.Draft draft) {
        return service.create(me, draft);
    }

    /** PUT /teams/{id}: benennt eine Gruppe um (nur Leitung). */
    @PutMapping("/{id}")
    TeamService.View rename(@AuthenticationPrincipal UUID me, @PathVariable long id,
                            @Valid @RequestBody TeamService.Draft draft) {
        return service.rename(me, id, draft);
    }

    /** DELETE /teams/{id}: löscht eine Gruppe (nur Leitung), 204. */
    @DeleteMapping("/{id}") @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@AuthenticationPrincipal UUID me, @PathVariable long id) { service.delete(me, id); }

    /** POST /teams/{id}/invitations: lädt per E-Mail ein (nur Leitung), 201. */
    @PostMapping("/{id}/invitations") @ResponseStatus(HttpStatus.CREATED)
    TeamService.View invite(@AuthenticationPrincipal UUID me, @PathVariable long id,
                            @Valid @RequestBody TeamService.Invite invite) {
        return service.invite(me, id, invite);
    }

    /** GET /teams/invitations: meine offenen Einladungen (kollidiert nicht mit /{id}, das gibt es nur für PUT/DELETE). */
    @GetMapping("/invitations")
    List<TeamService.InvitationView> invitations(@AuthenticationPrincipal UUID me) { return service.invitations(me); }

    /** POST /teams/{id}/invitations/accept: Einladung annehmen. */
    @PostMapping("/{id}/invitations/accept")
    TeamService.View accept(@AuthenticationPrincipal UUID me, @PathVariable long id) { return service.accept(me, id); }

    /** DELETE /teams/{id}/invitations/mine: Einladung ablehnen, 204. */
    @DeleteMapping("/{id}/invitations/mine") @ResponseStatus(HttpStatus.NO_CONTENT)
    void decline(@AuthenticationPrincipal UUID me, @PathVariable long id) { service.decline(me, id); }

    /** DELETE /teams/{id}/members/{membershipId}: Mitglied entfernen (nur Leitung), 204. */
    @DeleteMapping("/{id}/members/{membershipId}") @ResponseStatus(HttpStatus.NO_CONTENT)
    void removeMember(@AuthenticationPrincipal UUID me, @PathVariable long id, @PathVariable long membershipId) {
        service.removeMember(me, id, membershipId);
    }

    /** POST /teams/{id}/leave: Gruppe verlassen, 204. */
    @PostMapping("/{id}/leave") @ResponseStatus(HttpStatus.NO_CONTENT)
    void leave(@AuthenticationPrincipal UUID me, @PathVariable long id) { service.leave(me, id); }
}
