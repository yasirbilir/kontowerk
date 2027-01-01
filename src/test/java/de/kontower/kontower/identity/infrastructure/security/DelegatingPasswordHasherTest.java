package de.kontower.kontower.identity.infrastructure.security;

import static org.assertj.core.api.Assertions.assertThat;

import de.kontower.kontower.identity.domain.PasswordHash;
import de.kontower.kontower.identity.domain.RawPassword;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;

class DelegatingPasswordHasherTest {

    private final DelegatingPasswordHasher hasher = new DelegatingPasswordHasher();

    @Test
    void createsASaltedBcryptHashThatMatchesOnlyThePassword() {
        RawPassword password = new RawPassword("correct horse battery");

        String first = hasher.hash(password).value();
        String second = hasher.hash(password).value();

        assertThat(first).startsWith("{bcrypt}$2").doesNotContain(password.value()).isNotEqualTo(second);
        var encoder = PasswordEncoderFactories.createDelegatingPasswordEncoder();
        assertThat(encoder.matches(password.value(), first)).isTrue();
        assertThat(encoder.matches("correct horse batterY", first)).isFalse();
    }

    @Test
    void matchesOnlyTheExactPassword() {
        PasswordHash hash = hasher.hash(new RawPassword("correct horse battery"));

        assertThat(hasher.matches("correct horse battery", hash)).isTrue();
        assertThat(hasher.matches("correct horse batterY", hash)).isFalse();
        assertThat(hasher.matches("correct horse battery ", hash)).isFalse();
        assertThat(hasher.matches("", hash)).isFalse();
    }

    /** BCrypt itself would only compare the first 72 bytes. */
    @Test
    void textAfterTheLimitIsNotIgnored() {
        PasswordHash hash = hasher.hash(new RawPassword("x".repeat(72)));

        assertThat(hasher.matches("x".repeat(72), hash)).isTrue();
        assertThat(hasher.matches("x".repeat(73), hash)).isFalse();
    }

    /** The limit of {@link RawPassword} fits the algorithm: every allowed password can be hashed. */
    @Test
    void hashesTheLongestAllowedPasswords() {
        for (String longest : new String[] {"x".repeat(72), "ü".repeat(36), "😀".repeat(18)}) {
            String hash = hasher.hash(new RawPassword(longest)).value();
            assertThat(PasswordEncoderFactories.createDelegatingPasswordEncoder().matches(longest, hash)).isTrue();
        }
    }
}
