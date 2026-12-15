package com.example.demo;

import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "app.demo.enabled", havingValue = "true")
record DemoAccounts(Accounts accounts, Argon2PasswordEncoder encoder) implements CommandLineRunner {
    public void run(String... args) {
        for (int i = 1; i <= 3; i++) {
            String name = "admin" + i;
            String email = name + "@example.test";
            if (accounts.findByEmail(email).isPresent()) continue;
            Account account = new Account();
            account.email = email;
            account.displayName = name;
            account.passwordHash = encoder.encode(name);
            account.verified = true;
            try {
                accounts.saveAndFlush(account);
            } catch (DataIntegrityViolationException e) {
                if (accounts.findByEmail(email).isEmpty()) throw e;
            }
        }
    }
}
