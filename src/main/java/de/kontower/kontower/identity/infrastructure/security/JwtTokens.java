package de.kontower.kontower.identity.infrastructure.security;

import de.kontower.kontower.identity.application.AccessToken;
import de.kontower.kontower.identity.application.TokenIssuer;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import javax.crypto.SecretKey;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

/**
 * Access tokens as JWT, signed with HS256. One secret is enough, because this application both issues
 * and checks the tokens.
 * <p>
 * A token contains only the user id, the issuer and two times. Everybody who has a token can read it,
 * so it holds no personal data. Role and status are read from the database for every request.
 */
public class JwtTokens implements TokenIssuer {

    static final Duration LIFETIME = Duration.ofMinutes(15);
    static final String ISSUER = "kontowerk";

    private final JwtEncoder encoder;
    private final Clock clock;

    public JwtTokens(SecretKey secret, Clock clock) {
        this.encoder = NimbusJwtEncoder.withSecretKey(secret).algorithm(MacAlgorithm.HS256).build();
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Override
    public AccessToken issue(UUID userId) {
        Instant now = clock.instant();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(ISSUER)
                .subject(userId.toString())
                .issuedAt(now)
                .expiresAt(now.plus(LIFETIME))
                .build();
        Jwt jwt = encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims));
        return new AccessToken(jwt.getTokenValue(), LIFETIME);
    }

    /** Accepts only tokens of this issuer, signed with this secret and HS256, that have not expired. */
    public static JwtDecoder decoder(SecretKey secret, Clock clock) {
        // No tolerance for different clocks: the same application issues and checks the tokens.
        JwtTimestampValidator time = new JwtTimestampValidator(Duration.ZERO);
        time.setClock(clock);
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(secret).macAlgorithm(MacAlgorithm.HS256).build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(time,
                new JwtClaimValidator<Object>(JwtClaimNames.EXP, Objects::nonNull),
                new JwtClaimValidator<Object>(JwtClaimNames.ISS, issuer -> ISSUER.equals(String.valueOf(issuer)))));
        return decoder;
    }
}
