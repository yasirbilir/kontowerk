-- Every account belongs to an existing customer. The application checks this before it opens an
-- account; the foreign key guarantees it for direct SQL too, and keeps a customer with accounts from
-- being deleted. "Only ACTIVE customers can open an account" is a rule for the moment of opening, not
-- for stored rows, so the application enforces it alone.
--
-- This fails on purpose if an account without a customer already exists: inventing a customer or
-- deleting the account would be wrong. Such rows must be corrected first.
-- The index for the column exists since V1 (ix_account_customer_id).

ALTER TABLE account
    ADD CONSTRAINT fk_account_customer FOREIGN KEY (customer_id) REFERENCES customer (id);
