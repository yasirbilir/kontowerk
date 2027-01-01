-- Customer aggregate (customer.domain.Customer). Every customer is an individual.
-- The CHECK constraints mirror the domain invariants so that direct SQL cannot violate them. One rule
-- is missing on purpose: "not born in the future" depends on the current date, and a CHECK constraint
-- must always give the same result for the same row. The domain enforces it.
-- account.customer_id does not reference this table yet.

CREATE TABLE customer (
    id              UUID         NOT NULL,
    customer_number VARCHAR(10)  NOT NULL,
    first_name      VARCHAR(100) NOT NULL,
    last_name       VARCHAR(100) NOT NULL,
    date_of_birth   DATE         NOT NULL,
    status          VARCHAR(16)  NOT NULL,
    version         BIGINT       NOT NULL,

    CONSTRAINT pk_customer                 PRIMARY KEY (id),
    CONSTRAINT uk_customer_customer_number UNIQUE (customer_number),
    CONSTRAINT ck_customer_number_format   CHECK (customer_number ~ '^[0-9]{10}$'),
    CONSTRAINT ck_customer_first_name      CHECK (btrim(first_name) <> ''),
    CONSTRAINT ck_customer_last_name       CHECK (btrim(last_name) <> ''),
    CONSTRAINT ck_customer_date_of_birth   CHECK (date_of_birth >= DATE '1900-01-01'),
    CONSTRAINT ck_customer_status          CHECK (status IN ('ACTIVE', 'BLOCKED'))
);

-- Customer numbers: every value has exactly 10 digits. NO CYCLE guarantees that numbers are never
-- handed out twice. nextval is not transactional: failed registrations leave gaps, which is acceptable.
CREATE SEQUENCE customer_number_seq
    AS BIGINT
    START WITH 1000000000
    INCREMENT BY 1
    MINVALUE 1000000000
    MAXVALUE 9999999999
    NO CYCLE;
