-- T-29 (ADR-0012): reservation amounts as DECIMAL(19,4).
-- NOTE: expand only. The CHECK constraint keeps every amount whole and inside the INT range of the core-api payment
-- column, so an instance of the previous version reads it into its Long field without truncation. A later gate
-- release drops it.
-- IMPORTANT: the type change rebuilds the table; the metadata lock wait is bounded to 30 s.

SET SESSION lock_wait_timeout = 30;

ALTER TABLE RESERVATION
    MODIFY AMOUNT DECIMAL(19,4) NULL COMMENT 'Seat price from the pre-check',
    ADD CONSTRAINT CK_RESERVATION_AMOUNT_WHOLE CHECK (AMOUNT = TRUNCATE(AMOUNT, 0) AND AMOUNT <= 2147483647);
