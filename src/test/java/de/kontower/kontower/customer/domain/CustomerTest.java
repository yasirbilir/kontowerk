package de.kontower.kontower.customer.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

class CustomerTest {

    private static final UUID ID = UUID.randomUUID();
    private static final CustomerNumber NUMBER = CustomerNumber.of("1000000000");
    private static final LocalDate BORN = LocalDate.of(1990, 5, 17);
    private static final LocalDate TODAY = LocalDate.of(2027, 1, 1);

    private static Customer register(String firstName, String lastName, LocalDate dateOfBirth) {
        return Customer.register(ID, NUMBER, firstName, lastName, dateOfBirth, TODAY);
    }

    // --- registration ---

    @Test
    void registeredCustomerIsActiveAndHasTheGivenData() {
        Customer customer = register("Ada", "Lovelace", BORN);

        assertThat(customer.id()).isEqualTo(ID);
        assertThat(customer.customerNumber()).isEqualTo(NUMBER);
        assertThat(customer.firstName()).isEqualTo("Ada");
        assertThat(customer.lastName()).isEqualTo("Lovelace");
        assertThat(customer.dateOfBirth()).isEqualTo(BORN);
        assertThat(customer.status()).isEqualTo(CustomerStatus.ACTIVE);
    }

    @Test
    void removesSurroundingWhitespaceOfNamesOnly() {
        Customer customer = register("  Anna Lena ", "\u2003von der Heide\t", BORN);

        assertThat(customer.firstName()).isEqualTo("Anna Lena");
        assertThat(customer.lastName()).isEqualTo("von der Heide");
    }

    @ParameterizedTest
    @ValueSource(strings = {"O'Neill", "Müller-Lüdenscheidt", "Yaşar", "李", "X"})
    void acceptsRealNames(String name) {
        assertThat(register(name, name, BORN).lastName()).isEqualTo(name);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "\t\n", "\u2003"})
    void rejectsBlankNames(String blank) {
        assertInvalid(() -> register(blank, "Lovelace", BORN), "firstName must not be blank");
        assertInvalid(() -> register("Ada", blank, BORN), "lastName must not be blank");
    }

    @Test
    void limitsTheLengthOfNames() {
        String longest = "a".repeat(Customer.MAX_NAME_LENGTH);

        assertThat(register(longest, longest, BORN).firstName()).isEqualTo(longest);
        assertInvalid(() -> register(longest + "a", "Lovelace", BORN),
                "firstName must not be longer than 100 characters");
        assertInvalid(() -> register("Ada", longest + "a", BORN),
                "lastName must not be longer than 100 characters");
    }

    /** NUL and a lone surrogate could not be stored in PostgreSQL. */
    @ParameterizedTest
    @ValueSource(ints = {0x0000, 0x000A, 0x0085, 0xD800})
    void rejectsCharactersThatCannotBePartOfAName(int character) {
        assertInvalid(() -> register("A" + (char) character + "a", "Lovelace", BORN),
                "firstName contains invalid characters");
    }

    @Test
    void dateOfBirthMayBeTodayButNotLater() {
        assertThat(register("Ada", "Lovelace", TODAY).dateOfBirth()).isEqualTo(TODAY);
        assertInvalid(() -> register("Ada", "Lovelace", TODAY.plusDays(1)),
                "dateOfBirth must not be in the future");
    }

    @Test
    void dateOfBirthMustBePlausible() {
        LocalDate earliest = Customer.EARLIEST_DATE_OF_BIRTH;

        assertThat(register("Ada", "Lovelace", earliest).dateOfBirth()).isEqualTo(earliest);
        assertInvalid(() -> register("Ada", "Lovelace", earliest.minusDays(1)),
                "dateOfBirth must not be before 1900-01-01");
    }

    @Test
    void rejectsMissingValues() {
        assertMissing(() -> Customer.register(null, NUMBER, "Ada", "Lovelace", BORN, TODAY), "id");
        assertMissing(() -> Customer.register(ID, null, "Ada", "Lovelace", BORN, TODAY), "customerNumber");
        assertMissing(() -> Customer.register(ID, NUMBER, null, "Lovelace", BORN, TODAY), "firstName");
        assertMissing(() -> Customer.register(ID, NUMBER, "Ada", null, BORN, TODAY), "lastName");
        assertMissing(() -> Customer.register(ID, NUMBER, "Ada", "Lovelace", null, TODAY), "dateOfBirth");
        assertMissing(() -> Customer.register(ID, NUMBER, "Ada", "Lovelace", BORN, null), "today");
        assertMissing(() -> Customer.restore(ID, NUMBER, "Ada", "Lovelace", BORN, null), "status");
    }

    // --- restoring ---

    @ParameterizedTest
    @EnumSource(CustomerStatus.class)
    void restoresEveryStatus(CustomerStatus status) {
        assertThat(Customer.restore(ID, NUMBER, "Ada", "Lovelace", BORN, status).status()).isEqualTo(status);
    }

    @Test
    void restoringChecksTheRulesAgain() {
        assertInvalid(() -> Customer.restore(ID, NUMBER, " ", "Lovelace", BORN, CustomerStatus.ACTIVE),
                "firstName must not be blank");
    }

    // --- status ---

    @Test
    void canBeBlockedAndUnblocked() {
        Customer customer = register("Ada", "Lovelace", BORN);

        customer.block();
        assertThat(customer.status()).isEqualTo(CustomerStatus.BLOCKED);
        customer.block();
        assertThat(customer.status()).isEqualTo(CustomerStatus.BLOCKED);

        customer.unblock();
        assertThat(customer.status()).isEqualTo(CustomerStatus.ACTIVE);
        customer.unblock();
        assertThat(customer.status()).isEqualTo(CustomerStatus.ACTIVE);
    }

    // --- identity ---

    @Test
    void equalityIsBasedOnTheIdOnly() {
        Customer customer = register("Ada", "Lovelace", BORN);
        Customer sameId = Customer.restore(ID, CustomerNumber.of("1000000001"), "Grace", "Hopper",
                BORN.plusYears(1), CustomerStatus.BLOCKED);
        Customer otherId = Customer.register(UUID.randomUUID(), NUMBER, "Ada", "Lovelace", BORN, TODAY);

        assertThat(customer).isEqualTo(sameId).hasSameHashCodeAs(sameId).isNotEqualTo(otherId);
    }

    @Test
    void toStringContainsNoPersonalData() {
        assertThat(register("Ada", "Lovelace", BORN).toString())
                .contains(ID.toString())
                .doesNotContain("Ada", "Lovelace", "1990", NUMBER.value());
    }

    private static void assertInvalid(Runnable action, String message) {
        assertThatThrownBy(action::run).isInstanceOf(InvalidCustomerDataException.class).hasMessage(message);
    }

    private static void assertMissing(Runnable action, String field) {
        assertThatThrownBy(action::run)
                .isInstanceOf(NullPointerException.class)
                .hasMessage(field + " must not be null");
    }
}
