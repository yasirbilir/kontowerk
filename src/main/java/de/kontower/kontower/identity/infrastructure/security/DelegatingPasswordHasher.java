package de.kontower.kontower.identity.infrastructure.security;

import de.kontower.kontower.identity.application.PasswordHasher;
import de.kontower.kontower.identity.domain.PasswordHash;
import de.kontower.kontower.identity.domain.RawPassword;
import java.util.Objects;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * {@link PasswordHasher} built on Spring Security's {@code DelegatingPasswordEncoder}: BCrypt with a
 * random salt and the prefix <code>{bcrypt}</code>.
 * <p>
 * Uses only the library {@code spring-security-crypto}. Spring Security itself is not active.
 */
public class DelegatingPasswordHasher implements PasswordHasher {

    private final PasswordEncoder encoder = PasswordEncoderFactories.createDelegatingPasswordEncoder();

    @Override
    public PasswordHash hash(RawPassword password) {
        Objects.requireNonNull(password, "password must not be null");
        return new PasswordHash(encoder.encode(password.value()));
    }
}
