package de.kontower.kontower.identity.infrastructure.security;

import de.kontower.kontower.identity.application.PasswordHasher;
import de.kontower.kontower.identity.domain.PasswordHash;
import de.kontower.kontower.identity.domain.RawPassword;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * {@link PasswordHasher} built on Spring Security's {@code DelegatingPasswordEncoder}: BCrypt with a
 * random salt and the prefix <code>{bcrypt}</code>.
 */
public class DelegatingPasswordHasher implements PasswordHasher {

    private final PasswordEncoder encoder = PasswordEncoderFactories.createDelegatingPasswordEncoder();

    @Override
    public PasswordHash hash(RawPassword password) {
        Objects.requireNonNull(password, "password must not be null");
        return new PasswordHash(encoder.encode(password.value()));
    }

    @Override
    public boolean matches(String password, PasswordHash hash) {
        // BCrypt ignores everything after the limit when it compares, so a longer text could match too.
        boolean tooLong = password.getBytes(StandardCharsets.UTF_8).length > RawPassword.MAX_BYTES;
        return encoder.matches(password, hash.value()) && !tooLong;
    }
}
