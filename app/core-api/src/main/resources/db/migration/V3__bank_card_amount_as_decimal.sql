-- T-29 (ADR-0012): money amounts as DECIMAL(19,4), part 1 of 2: BANK_CARD.
-- NOTE: expand only. The CHECK constraint keeps every amount whole and inside the old INT range, so an instance
-- of the previous version reads it into its Long field without truncation. A later gate release drops it.
-- IMPORTANT: one DDL statement per migration. MySQL has no transactional DDL, so a migration with two statements
-- could fail half-applied; PAYMENT is changed by V4.
-- IMPORTANT: the type change rebuilds the table; the metadata lock wait is bounded to 30 s.

SET SESSION lock_wait_timeout = 30;

ALTER TABLE BANK_CARD
    MODIFY AMOUNT DECIMAL(19,4) NOT NULL COMMENT 'Actual amount',
    ADD CONSTRAINT CK_BANK_CARD_AMOUNT_WHOLE CHECK (AMOUNT = TRUNCATE(AMOUNT, 0) AND AMOUNT <= 2147483647);
