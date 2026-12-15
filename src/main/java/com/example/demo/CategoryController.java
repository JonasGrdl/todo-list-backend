package com.example.demo;

import java.util.*;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/**
 * HTTP-Schnittstelle für die Listen unter /categories. Der Controller nimmt nur die Anfrage
 * entgegen und reicht sie an CategoryService weiter. Die angemeldete Nutzer-ID kommt aus der Session.
 */
@RestController
@RequestMapping({"/categories", "/todos/categories"})
class CategoryController {
    private final CategoryService service;
    CategoryController(CategoryService service) { this.service = service; }

    /** GET /categories: alle eigenen Listen, sortiert nach Name. */
    @GetMapping List<CategoryService.View> list(@AuthenticationPrincipal UUID owner) { return service.list(owner); }

    /** POST /categories: legt eine Liste an und antwortet mit 201. */
    @PostMapping @ResponseStatus(HttpStatus.CREATED)
    CategoryService.View create(@AuthenticationPrincipal UUID owner, @Valid @RequestBody CategoryService.Draft draft) {
        return service.create(owner, draft);
    }

    /** PUT /categories/{id}: benennt eine eigene Liste um. */
    @PutMapping("/{id}")
    CategoryService.View rename(@AuthenticationPrincipal UUID owner, @PathVariable long id,
                                @Valid @RequestBody CategoryService.Draft draft) {
        return service.rename(owner, id, draft);
    }

    /** DELETE /categories/{id}: löscht eine eigene Liste und antwortet mit 204. */
    @DeleteMapping("/{id}") @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@AuthenticationPrincipal UUID owner, @PathVariable long id) { service.delete(owner, id); }
}
