package de.kontower.kontower.identity.infrastructure.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import de.kontower.kontower.identity.application.AccessToken;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.Date;
import java.util.UUID;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtException;

class JwtTokensTest {

    private static final Instant NOW = Instant.parse("2027-01-01T12:00:00Z");
    private static final UUID USER_ID = UUID.randomUUID();

    private final SecretKey secret = JwtSecret.random();
    private final String token = new JwtTokens(secret, at(NOW)).issue(USER_ID).value();

    private static Clock at(Instant instant) {
        return Clock.fixed(instant, ZoneOffset.UTC);
    }

    private Jwt decode(String value, Instant when) {
        return JwtTokens.decoder(secret, at(when)).decode(value);
    }

    private void assertRejected(String value) {
        assertThatThrownBy(() -> decode(value, NOW)).isInstanceOf(JwtException.class);
    }

    @Test
    void tokenContainsOnlyTheUserIdTheIssuerAndTheTimes() {
        Jwt jwt = decode(token, NOW);

        assertThat(jwt.getSubject()).isEqualTo(USER_ID.toString());
        assertThat(jwt.getClaims()).containsOnlyKeys("iss", "sub", "iat", "exp");
        assertThat(jwt.getHeaders()).containsEntry("alg", "HS256");
    }

    @Test
    void tokenIsValidForFifteenMinutes() {
        AccessToken issued = new JwtTokens(secret, at(NOW)).issue(USER_ID);
        assertThat(issued.lifetime()).isEqualTo(Duration.ofMinutes(15));

        decode(token, NOW.plus(Duration.ofMinutes(15)).minusSeconds(1));
        assertThatThrownBy(() -> decode(token, NOW.plus(Duration.ofMinutes(15)).plusSeconds(1)))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void tokenSignedWithAnotherSecretIsRejected() {
        assertRejected(new JwtTokens(JwtSecret.random(), at(NOW)).issue(USER_ID).value());
    }

    @Test
    void changedOrUnsignedTokenIsRejected() {
        String[] parts = token.split("\\.");
        String otherUser = encode("{\"iss\":\"kontowerk\",\"sub\":\"" + UUID.randomUUID() + "\",\"exp\":9999999999}");

        assertRejected(parts[0] + "." + otherUser + "." + parts[2]);
        assertRejected(encode("{\"alg\":\"none\"}") + "." + otherUser + ".");
        assertRejected(parts[0] + "." + parts[1] + ".");
        assertRejected("not a token");
    }

    /** Correctly signed, but not what this application issues. */
    @Test
    void otherAlgorithmOtherIssuerAndMissingExpiryAreRejected() throws Exception {
        SecretKey longSecret = new SecretKeySpec(
                (UUID.randomUUID() + "" + UUID.randomUUID()).getBytes(StandardCharsets.US_ASCII), "HmacSHA512");
        Date expiry = Date.from(NOW.plusSeconds(60));
        JWTClaimsSet valid = new JWTClaimsSet.Builder().issuer("kontowerk").subject("x").expirationTime(expiry).build();

        assertThat(JwtTokens.decoder(longSecret, at(NOW)).decode(sign(longSecret, JWSAlgorithm.HS256, valid))).isNotNull();
        assertRejected(longSecret, sign(longSecret, JWSAlgorithm.HS512, valid));
        assertRejected(longSecret, sign(longSecret, JWSAlgorithm.HS256,
                new JWTClaimsSet.Builder(valid).issuer("somebody else").build()));
        assertRejected(longSecret, sign(longSecret, JWSAlgorithm.HS256,
                new JWTClaimsSet.Builder(valid).issuer(null).build()));
        assertRejected(longSecret, sign(longSecret, JWSAlgorithm.HS256,
                new JWTClaimsSet.Builder(valid).expirationTime(null).build()));
    }

    private static void assertRejected(SecretKey key, String value) {
        assertThatThrownBy(() -> JwtTokens.decoder(key, at(NOW)).decode(value)).isInstanceOf(JwtException.class);
    }

    private static String sign(SecretKey key, JWSAlgorithm algorithm, JWTClaimsSet claims) throws Exception {
        SignedJWT jwt = new SignedJWT(new JWSHeader(algorithm), claims);
        jwt.sign(new MACSigner(key.getEncoded()));
        return jwt.serialize();
    }

    private static String encode(String json) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(json.getBytes(StandardCharsets.UTF_8));
    }
}
