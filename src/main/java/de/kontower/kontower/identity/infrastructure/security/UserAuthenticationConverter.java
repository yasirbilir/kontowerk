package de.kontower.kontower.identity.infrastructure.security;

import de.kontower.kontower.identity.application.FindActiveUserService;
import de.kontower.kontower.identity.domain.User;
import de.kontower.kontower.shared.application.Caller;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;

/**
 * Turns a valid token into the authenticated {@link Caller}. The user is read again for every request,
 * so a locked user or blocked customer is refused although the token has not expired.
 */
class UserAuthenticationConverter implements Converter<Jwt, AbstractAuthenticationToken> {

    private final FindActiveUserService findActiveUserService;

    UserAuthenticationConverter(FindActiveUserService findActiveUserService) {
        this.findActiveUserService =
                Objects.requireNonNull(findActiveUserService, "findActiveUserService must not be null");
    }

    @Override
    public AbstractAuthenticationToken convert(Jwt jwt) {
        User user = findActiveUserService.findActiveUser(UUID.fromString(jwt.getSubject()))
                .orElseThrow(() -> new InvalidBearerTokenException("the user may not use the application"));
        Caller caller = user.customerId()
                .map(customerId -> Caller.customer(user.id(), customerId))
                .orElseGet(() -> Caller.employee(user.id()));
        return UsernamePasswordAuthenticationToken.authenticated(
                caller, null, List.of(new SimpleGrantedAuthority("ROLE_" + user.role().name())));
    }
}
