package de.kontower.kontower.customer.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.kontower.kontower.customer.domain.Customer;
import de.kontower.kontower.customer.domain.CustomerNumber;
import de.kontower.kontower.customer.domain.CustomerStatus;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** Pure unit tests: no Spring context, no database. */
class CustomerJpaMapperTest {

    private static final LocalDate BORN = LocalDate.of(1990, 5, 17);

    private final CustomerJpaMapper mapper = new CustomerJpaMapper();
    private final UUID id = UUID.randomUUID();

    @Test
    void toEntityMapsAllFieldsAndLeavesTheVersionToPersistence() {
        CustomerJpaEntity entity = mapper.toEntity(Customer.restore(
                id, CustomerNumber.of("1234567890"), "Ada", "Lovelace", BORN, CustomerStatus.BLOCKED));

        assertThat(entity.getId()).isEqualTo(id);
        assertThat(entity.getCustomerNumber()).isEqualTo("1234567890");
        assertThat(entity.getFirstName()).isEqualTo("Ada");
        assertThat(entity.getLastName()).isEqualTo("Lovelace");
        assertThat(entity.getDateOfBirth()).isEqualTo(BORN);
        assertThat(entity.getStatus()).isEqualTo(CustomerStatus.BLOCKED);
        assertThat(entity.getVersion()).isNull();
    }

    @ParameterizedTest
    @EnumSource(CustomerStatus.class)
    void toDomainMapsAllFields(CustomerStatus status) {
        Customer customer = mapper.toDomain(
                new CustomerJpaEntity(id, "1234567890", "Ada", "Lovelace", BORN, status));

        assertThat(customer.id()).isEqualTo(id);
        assertThat(customer.customerNumber()).isEqualTo(CustomerNumber.of("1234567890"));
        assertThat(customer.firstName()).isEqualTo("Ada");
        assertThat(customer.lastName()).isEqualTo("Lovelace");
        assertThat(customer.dateOfBirth()).isEqualTo(BORN);
        assertThat(customer.status()).isEqualTo(status);
    }

    @Test
    void invalidStoredDataIsNotSilentlyAccepted() {
        assertThatThrownBy(() -> mapper.toDomain(
                new CustomerJpaEntity(id, "123", "Ada", "Lovelace", BORN, CustomerStatus.ACTIVE)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> mapper.toDomain(
                new CustomerJpaEntity(id, "1234567890", " ", "Lovelace", BORN, CustomerStatus.ACTIVE)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
