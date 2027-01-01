-- User aggregate (identity.domain.User): somebody who can log in. "user" is a reserved word in SQL.
-- The CHECK constraints mirror the domain invariants so that direct SQL cannot violate them.

CREATE TABLE app_user (
    id            UUID         NOT NULL,
    email         VARCHAR(254) NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    role          VARCHAR(16)  NOT NULL,
    status        VARCHAR(16)  NOT NULL,
    customer_id   UUID,
    version       BIGINT       NOT NULL,

    CONSTRAINT pk_app_user                  PRIMARY KEY (id),
    CONSTRAINT uk_app_user_email            UNIQUE (email),
    -- At most one user per customer. Employees have no customer; NULL values never conflict.
    CONSTRAINT uk_app_user_customer         UNIQUE (customer_id),
    CONSTRAINT fk_app_user_customer         FOREIGN KEY (customer_id) REFERENCES customer (id),
    -- Lower case and no surrounding spaces, so that UNIQUE finds every spelling of an address.
    CONSTRAINT ck_app_user_email_normalized CHECK (email = lower(btrim(email)) AND email <> ''),
    -- {algorithm}hash: an ordinary password does not fit.
    CONSTRAINT ck_app_user_password_hash    CHECK (password_hash ~ '^\{[A-Za-z0-9@_.-]+\}.+'),
    CONSTRAINT ck_app_user_role             CHECK (role IN ('CUSTOMER', 'EMPLOYEE')),
    CONSTRAINT ck_app_user_status           CHECK (status IN ('ACTIVE', 'LOCKED')),
    CONSTRAINT ck_app_user_role_customer    CHECK (
        (role = 'CUSTOMER' AND customer_id IS NOT NULL) OR
        (role = 'EMPLOYEE' AND customer_id IS NULL))
);
