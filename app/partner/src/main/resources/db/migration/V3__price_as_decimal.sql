-- T-29 (ADR-0012): ticket prices as DECIMAL(19,4).
-- NOTE: expand only. The CHECK constraint keeps every price whole and inside the old INTEGER range, so an instance
-- of the previous version reads it into its Integer field without truncation. A later gate release drops it.
-- IMPORTANT: the type change rebuilds the table; the metadata lock wait is bounded to 30 s.

SET SESSION lock_wait_timeout = 30;

ALTER TABLE TICKET
    MODIFY PRICE DECIMAL(19,4) NOT NULL COMMENT 'Price of the seat in CURRENCY',
    ADD CONSTRAINT CK_TICKET_PRICE_WHOLE CHECK (PRICE = TRUNCATE(PRICE, 0) AND PRICE <= 2147483647);
