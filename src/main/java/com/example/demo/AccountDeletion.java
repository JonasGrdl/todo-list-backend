package com.example.demo;

import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Löscht einen Account samt allen zugehörigen Daten in einer einzigen Transaktion.
 * Schlägt ein Schritt fehl, wird alles zurückgerollt und es bleibt nichts halb gelöscht.
 * Fremdschlüssel auf todo_account: task.owner_id und confirmation.account_id; beide werden vor
 * dem Account entfernt. Spätere Tasks (Listen, Gruppen) erweitern diese Klasse.
 */
@Service
class AccountDeletion {
    private final Accounts accounts;
    private final Confirmations confirmations;
    private final TaskRepository tasks;
    private final Categories categories;
    private final Teams teams;
    private final Memberships memberships;

    AccountDeletion(Accounts accounts, Confirmations confirmations, TaskRepository tasks, Categories categories,
                    Teams teams, Memberships memberships) {
        this.teams = teams;
        this.memberships = memberships;
        this.accounts = accounts;
        this.confirmations = confirmations;
        this.tasks = tasks;
        this.categories = categories;
    }

    /** Löscht alle Daten des Accounts in einer Transaktion: erst Aufgaben, dann Listen, dann Tokens, zuletzt den Account. */
    @Transactional
    void delete(UUID id) {
        // Entity-Löschung statt JPQL-Bulk-Delete: so werden später auch abhängige Tabellen
        // (z. B. Untertasks als ElementCollection) automatisch mitgelöscht.
        tasks.deleteAll(tasks.findByOwner_Id(id));
        // Gruppen: erst alle Mitgliedschaften der geleiteten Gruppen, dann die Gruppen selbst
        // (Fremdschlüssel!). Danach die eigenen Mitgliedschaften in fremden Gruppen. T23 verfeinert das.
        // Aufgaben anderer Mitglieder, die mit einer geleiteten Gruppe geteilt sind, werden erst privat
        // (sonst verletzt das Löschen der Gruppe den Fremdschlüssel task.team_id).
        for (Team t : teams.findByOwnerId(id)) {
            tasks.clearTeam(t.id);
            memberships.deleteAll(memberships.findByTeamId(t.id));
        }
        memberships.deleteAll(memberships.findByAccountId(id));
        // Offene Einladungen an die eigene Adresse (noch ohne Account-Verknüpfung) gehen mit weg.
        accounts.findById(id).ifPresent(a -> memberships.deleteAll(memberships.findByEmailAndStatus(a.email, "invited")));
        memberships.flush();
        teams.deleteAll(teams.findByOwnerId(id));
        teams.flush();
        // Listen gehören dem Account ebenfalls und müssen vor ihm weg.
        categories.deleteAll(categories.findByOwner_IdOrderByNameAsc(id));
        // Bestätigungstokens hängen per Fremdschlüssel am Account und müssen vor ihm weg.
        confirmations.revoke(id);
        accounts.deleteById(id);
    }
}
