-- Idempotency keys are now unique per customer instead of globally.
--
-- Before: one global UNIQUE (idempotency_key). A key chosen by one customer blocked every other
-- customer from using it (409), and revealed that the key had been used.
-- After: UNIQUE (customer_id, idempotency_key). Each customer has an independent key space; the
-- same customer reusing a key is still deduplicated. NULL keys never collide.
--
-- Safe on existing data: the old constraint was stricter, so no existing rows can violate the new one.

ALTER TABLE purchase_order
    DROP INDEX uk_purchase_order_idempotency_key;

ALTER TABLE purchase_order
    ADD CONSTRAINT uk_purchase_order_customer_idempotency_key UNIQUE (customer_id, idempotency_key);
