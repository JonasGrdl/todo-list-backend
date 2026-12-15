package com.example.demo;

import java.util.*;
import org.springframework.data.jpa.repository.JpaRepository;

/** Datenbankzugriff für Mitgliedschaften und Einladungen. */
interface Memberships extends JpaRepository<Membership, Long> {
    List<Membership> findByAccountIdAndStatus(UUID account, String status);
    List<Membership> findByAccountId(UUID account);
    List<Membership> findByTeamId(Long team);
    // Alle Mitglieder mehrerer Gruppen in einer Abfrage (verhindert N+1 beim Auflisten).
    List<Membership> findByTeamIdIn(Collection<Long> teams);
    Optional<Membership> findByTeamIdAndAccountIdAndStatus(Long team, UUID account, String status);
    Optional<Membership> findByTeamIdAndEmail(Long team, String email);
    List<Membership> findByEmailAndStatus(String email, String status);
    long countByTeamId(Long team);
}
