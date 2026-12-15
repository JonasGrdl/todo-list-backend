package com.example.demo;

import java.util.List;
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

    /**
     * Löscht alle Daten des Accounts in einer Transaktion. Reihenfolge (wegen der Fremdschlüssel):
     * eigene Aufgaben, geleitete Gruppen samt Mitgliedschaften, eigene Mitgliedschaften und Einladungen,
     * Listen, Bestätigungen, zuletzt der Account.
     */
    @Transactional
    void delete(UUID id) {
        accounts.lock(id).orElseThrow();
        // 1. Eigene Aufgaben per Entity-Löschung (so gehen auch die Untertasks mit).
        tasks.deleteAll(tasks.findByOwner_Id(id));
        // 2. Geleitete Gruppen. Bewusst nur IDs lesen: Die Team-Objekte liegen nach dem Laden der Aufgaben
        // evtl. schon als uninitialisierte LAZY-Proxys im Persistence-Context; ein Feldzugriff (t.id) auf einen
        // Proxy liefert null (das war der NullPointerException). Eine ID-Abfrage kennt dieses Problem nicht.
        List<Long> ledTeams = teams.idsByOwner(id);
        for (Long teamId : ledTeams) {
            // Aufgaben anderer Mitglieder werden erst privat (sonst verletzt das Löschen den Fremdschlüssel task.team_id).
            tasks.clearTeam(teamId);
            memberships.deleteAll(memberships.findByTeamId(teamId));
        }
        memberships.flush();
        teams.deleteAllById(ledTeams);
        teams.flush();
        // 3. Eigene Mitgliedschaften in fremden Gruppen und offene Einladungen an die eigene Adresse.
        // Die E-Mail kommt per Abfrage statt per Account-Objekt (das wäre u. U. ein leerer Proxy).
        memberships.deleteAll(memberships.findByAccountId(id));
        accounts.emailOf(id).ifPresent(email -> memberships.deleteAll(memberships.findByEmailAndStatus(email, "invited")));
        memberships.flush();
        // 4. Listen gehören dem Account ebenfalls und müssen vor ihm weg.
        categories.deleteAll(categories.findByOwner_IdOrderByNameAsc(id));
        // 5. Bestätigungstokens hängen per Fremdschlüssel am Account.
        confirmations.revoke(id);
        // 6. Zuletzt der Account selbst.
        accounts.deleteById(id);
    }
}
