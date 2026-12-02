package com.split.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.split.support.PostgresTestConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;

/** Checks the database rules from V1 on a real PostgreSQL (not H2). */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)   // keep the Testcontainers database
@Import(PostgresTestConfig.class)
class UserConstraintsTest {

    @Autowired
    UserRepository users;

    @Test
    void savesAndFindsUserIgnoringEmailCase() {
        users.saveAndFlush(new User("Alice@Example.com", "hash", null));

        assertThat(users.findByEmailIgnoreCase("alice@example.com")).isPresent();
    }

    @Test
    void emailMustBeUniqueIgnoringCase() {
        users.saveAndFlush(new User("a@x.com", "hash", null));

        assertThatThrownBy(() -> users.saveAndFlush(new User("A@X.COM", "hash", null)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void userNeedsPasswordOrGoogleAccount() {
        assertThatThrownBy(() -> users.saveAndFlush(new User("none@x.com", null, null)))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ck_users_has_credential");
    }

    @Test
    void googleOnlyUserIsAllowed() {
        users.saveAndFlush(new User("g@x.com", null, "google-sub-1"));

        assertThat(users.findByEmailIgnoreCase("g@x.com")).isPresent();
    }
}
