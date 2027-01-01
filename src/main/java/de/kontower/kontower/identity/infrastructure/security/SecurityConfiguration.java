package de.kontower.kontower.identity.infrastructure.security;

import de.kontower.kontower.identity.application.FindActiveUserService;
import de.kontower.kontower.identity.application.TokenIssuer;
import jakarta.servlet.DispatcherType;
import java.time.Clock;
import javax.crypto.SecretKey;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.web.SecurityFilterChain;
import tools.jackson.databind.json.JsonMapper;

/**
 * Spring Security for the whole application: every request needs a valid access token, except for
 * registration and login. A new endpoint is therefore closed until somebody opens it here.
 * <p>
 * What a role may do is declared at the controller methods ({@code @PreAuthorize}), so that this module
 * needs to know no paths of other modules. Whose data may be used is decided in their use cases.
 */
@Configuration(proxyBeanMethods = false)
@EnableMethodSecurity
class SecurityConfiguration {

    /**
     * Without CSRF protection, because the browser never sends the {@code Authorization} header by
     * itself, and without sessions, because every request brings its token.
     */
    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, JwtDecoder jwtDecoder,
            FindActiveUserService findActiveUserService, JsonMapper jsonMapper) {
        ProblemDetailSecurityHandler problems = new ProblemDetailSecurityHandler(jsonMapper);
        return http
                .authorizeHttpRequests(requests -> requests
                        // Spring Boot's error page after a failure; the request itself was checked before.
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(HttpMethod.POST, "/registrations", "/login").permitAll()
                        .anyRequest().authenticated())
                .oauth2ResourceServer(server -> server
                        .jwt(jwt -> jwt.decoder(jwtDecoder)
                                .jwtAuthenticationConverter(new UserAuthenticationConverter(findActiveUserService)))
                        .authenticationEntryPoint(problems)
                        .accessDeniedHandler(problems))
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint(problems)
                        .accessDeniedHandler(problems))
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .csrf(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .build();
    }

    /** In memory, all users are lost on restart, so their tokens may become invalid too. */
    @Bean("jwtSecret")
    @Profile("!postgres")
    SecretKey randomJwtSecret() {
        return JwtSecret.random();
    }

    /** The application does not start without a secret or with a weak one. */
    @Bean("jwtSecret")
    @Profile("postgres")
    SecretKey configuredJwtSecret(@Value("${kontower.jwt-secret}") String secret) {
        return JwtSecret.parse(secret);
    }

    @Bean
    TokenIssuer tokenIssuer(SecretKey jwtSecret) {
        return new JwtTokens(jwtSecret, Clock.systemUTC());
    }

    @Bean
    JwtDecoder jwtDecoder(SecretKey jwtSecret) {
        return JwtTokens.decoder(jwtSecret, Clock.systemUTC());
    }
}
