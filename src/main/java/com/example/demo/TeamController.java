package com.example.demo;

import jakarta.validation.Valid;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/** HTTP-Schnittstelle für Gruppen unter /teams. Die Nutzer-ID kommt aus der Session. */
@RestController
@RequestMapping("/teams")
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
}
