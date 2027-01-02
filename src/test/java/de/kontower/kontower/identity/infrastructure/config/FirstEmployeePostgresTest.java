package de.kontower.kontower.identity.infrastructure.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.kontower.kontower.KontowerApplication;
import de.kontower.kontower.identity.application.PasswordHasher;
import de.kontower.kontower.identity.application.UserRepository;
import de.kontower.kontower.identity.domain.Email;
import de.kontower.kontower.identity.domain.PasswordHash;
import de.kontower.kontower.identity.domain.User;
import de.kontower.kontower.support.postgres.PostgresIntegrationTest;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.IllegalTransactionStateException;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Several instances of the application start at the same time with an empty database. They run as
 * separate processes, as in reality: two starts in one Java process would disturb each other through
 * static state of Spring Boot. Every test gets its own database, because other tests create employees.
 */
@PostgresIntegrationTest
@Timeout(90)
class FirstEmployeePostgresTest {

    /** With characters that Spring would evaluate in a {@code @Value} expression. */
    private static final String PASSWORD = "correct #{1+1} battery";
    private static final String STARTED = "Started KontowerApplication";

    @Autowired
    private PostgreSQLContainer postgres;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private PasswordHasher passwordHasher;

    @Autowired
    private UserRepository sharedDatabaseUsers;

    @TempDir
    private Path logs;

    private final String database = "first_employee_" + UUID.randomUUID().toString().replace("-", "");

    @BeforeEach
    void createDatabase() {
        jdbc.sql("CREATE DATABASE " + database).update();
    }

    @AfterEach
    void dropDatabase() {
        jdbc.sql("DROP DATABASE " + database + " WITH (FORCE)").update();
    }

    private String url() {
        return postgres.getJdbcUrl().replace("/" + postgres.getDatabaseName(), "/" + database);
    }

    private Path log(String name) {
        return logs.resolve(name + ".log");
    }

    /**
     * Each process gets its own temporary directory. Spring Boot creates a directory there whose name is
     * the same for both, and a start fails if the other process creates it at the same moment.
     */
    private Process startApplication(String name) throws IOException {
        Path temporaryFiles = Files.createDirectory(logs.resolve(name + "-tmp"));
        byte[] secret = new byte[32];
        new SecureRandom().nextBytes(secret);
        String mainClasspath = Arrays.stream(System.getProperty("java.class.path").split(File.pathSeparator))
                .filter(entry -> !entry.endsWith("test-classes") && !entry.endsWith("test-classes" + File.separator))
                .collect(Collectors.joining(File.pathSeparator));
        ProcessBuilder builder = new ProcessBuilder(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-Djava.io.tmpdir=" + temporaryFiles,
                KontowerApplication.class.getName(), "--server.port=0")
                .redirectErrorStream(true)
                .redirectOutput(log(name).toFile());
        builder.environment().put("CLASSPATH", mainClasspath);
        builder.environment().put("SPRING_PROFILES_ACTIVE", "postgres");
        builder.environment().put("KONTOWER_DB_URL", url());
        builder.environment().put("KONTOWER_DB_USERNAME", postgres.getUsername());
        builder.environment().put("KONTOWER_DB_PASSWORD", postgres.getPassword());
        builder.environment().put("KONTOWER_JWT_SECRET", Base64.getEncoder().encodeToString(secret));
        builder.environment().put("KONTOWER_FIRST_EMPLOYEE_EMAIL", name + "@example.de");
        builder.environment().put("KONTOWER_FIRST_EMPLOYEE_PASSWORD", PASSWORD);
        return builder.start();
    }

    private String waitUntilStarted(String name, Process process) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
        String output = Files.readString(log(name));
        while (!output.contains(STARTED)) {
            assertThat(process.isAlive() && System.nanoTime() < deadline).as(output).isTrue();
            process.waitFor(100, TimeUnit.MILLISECONDS);
            output = Files.readString(log(name));
        }
        return output;
    }

    private JdbcClient ownDatabase() {
        return JdbcClient.create(new DriverManagerDataSource(url(), postgres.getUsername(), postgres.getPassword()));
    }

    /** With different addresses, so the unique constraint alone would allow both. */
    @Test
    void applicationsStartingTogetherCreateOneEmployee() throws Exception {
        Process first = startApplication("first");
        Process second = startApplication("second");
        try {
            String output = waitUntilStarted("first", first) + waitUntilStarted("second", second);

            assertThat(output).containsOnlyOnce("The first employee was created.")
                    .containsOnlyOnce("An employee already exists, nothing was changed.")
                    .doesNotContain(PASSWORD, "@example.de");
            String hash = ownDatabase().sql("SELECT password_hash FROM app_user WHERE role = 'EMPLOYEE'")
                    .query(String.class).single();
            assertThat(passwordHasher.matches(PASSWORD, new PasswordHash(hash))).isTrue();
        } finally {
            for (Process process : List.of(first, second)) {
                process.destroyForcibly().waitFor();
            }
        }
    }

    /** Without a transaction PostgreSQL would release the lock before the check. */
    @Test
    void transactionIsRequired() {
        User employee = User.createEmployee(
                UUID.randomUUID(), new Email("first@example.de"), new PasswordHash("{bcrypt}x"));

        assertThatThrownBy(() -> sharedDatabaseUsers.saveFirstEmployee(employee))
                .isInstanceOf(IllegalTransactionStateException.class);
    }
}
