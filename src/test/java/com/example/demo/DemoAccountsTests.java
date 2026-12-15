package com.example.demo;

import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class DemoAccountsTests extends ApiTestSupport {
    @Test void demoIsOptInAndPreservesPasswords() throws Exception {
        assertThat(app.getBeansOfType(DemoAccounts.class)).isEmpty();
        var encoder = app.getBean(org.springframework.security.crypto.argon2.Argon2PasswordEncoder.class);
        var seed = new DemoAccounts(accounts, encoder);
        assertThat(accounts.findByEmail("admin1@example.test")).isEmpty();
        seed.run();
        for (int i=1;i<=3;i++) login("admin"+i+"@example.test","admin"+i)
                .andExpect(jsonPath("$.state").value("authenticated"));
        Account a = accounts.findByEmail("admin1@example.test").orElseThrow();
        a.passwordHash = encoder.encode("geändert");
        accounts.save(a);
        seed.run();
        login(a.email,"geändert").andExpect(jsonPath("$.state").value("authenticated"));
    }
}
