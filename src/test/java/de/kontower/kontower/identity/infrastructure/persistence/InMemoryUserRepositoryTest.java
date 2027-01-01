package de.kontower.kontower.identity.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest
class InMemoryUserRepositoryTest extends UserRepositoryContract {

    @Test
    void defaultProfileUsesTheInMemoryRepository() {
        assertThat(repository).isInstanceOf(InMemoryUserRepository.class);
    }
}
