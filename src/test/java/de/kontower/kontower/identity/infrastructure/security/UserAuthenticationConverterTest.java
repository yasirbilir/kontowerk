package de.kontower.kontower.identity.infrastructure.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.kontower.kontower.identity.application.FindActiveUserService;
import de.kontower.kontower.identity.domain.Email;
import de.kontower.kontower.identity.domain.PasswordHash;
import de.kontower.kontower.identity.domain.User;
import de.kontower.kontower.identity.infrastructure.persistence.InMemoryUserRepository;
import de.kontower.kontower.shared.application.Caller;
import de.kontower.kontower.shared.persistence.DirectTransactionRunner;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;

/** The only place where a {@link Caller} is made: both ids must come from the stored user. */
class UserAuthenticationConverterTest {

    private static final UUID USER = UUID.randomUUID();
    private static final UUID CUSTOMER = UUID.randomUUID();
    private static final Email EMAIL = new Email("ada@example.de");
    private static final PasswordHash HASH = new PasswordHash("{bcrypt}unusable");

    private final InMemoryUserRepository users = new InMemoryUserRepository();
    private final UserAuthenticationConverter converter = new UserAuthenticationConverter(
            new FindActiveUserService(users, customerId -> true, new DirectTransactionRunner()));

    /** With claims that the application never issues, to show that they are not used. */
    private static Jwt tokenOf(UUID userId) {
        return Jwt.withTokenValue("token").header("alg", "HS256").subject(userId.toString())
                .claim("role", "EMPLOYEE").claim("customerId", UUID.randomUUID().toString()).build();
    }

    @Test
    void customerIsKnownByUserAndCustomerId() {
        users.save(User.registerCustomer(USER, EMAIL, HASH, CUSTOMER));

        Authentication authentication = converter.convert(tokenOf(USER));

        assertThat(authentication.getPrincipal()).isEqualTo(Caller.customer(USER, CUSTOMER));
        assertThat(authentication.getAuthorities()).extracting(GrantedAuthority::getAuthority)
                .containsExactly("ROLE_CUSTOMER");
    }

    @Test
    void employeeIsKnownByUserId() {
        users.save(User.createEmployee(USER, EMAIL, HASH));

        Authentication authentication = converter.convert(tokenOf(USER));

        assertThat(authentication.getPrincipal()).isEqualTo(Caller.employee(USER));
        assertThat(authentication.getAuthorities()).extracting(GrantedAuthority::getAuthority)
                .containsExactly("ROLE_EMPLOYEE");
    }

    @Test
    void unknownUserIsRejected() {
        assertThatThrownBy(() -> converter.convert(tokenOf(USER))).isInstanceOf(InvalidBearerTokenException.class);
    }
}
