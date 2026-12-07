-- T-29 (ADR-0012): money amounts as DECIMAL(19,4).
-- NOTE: expand only. The CHECK constraints keep every amount whole and inside the old INT range, so an instance
-- of the previous version reads it into its Long field without truncation. A later gate release drops them.
-- IMPORTANT: the type change rebuilds the tables; the metadata lock wait is bounded to 30 s.

SET SESSION lock_wait_timeout = 30;

ALTER TABLE BANK_CARD
    MODIFY AMOUNT DECIMAL(19,4) NOT NULL COMMENT 'Actual amount',
    ADD CONSTRAINT CK_BANK_CARD_AMOUNT_WHOLE CHECK (AMOUNT = TRUNCATE(AMOUNT, 0) AND AMOUNT <= 2147483647);

ALTER TABLE PAYMENT
    MODIFY AMOUNT DECIMAL(19,4) NULL COMMENT 'Amount of the payment',
    ADD CONSTRAINT CK_PAYMENT_AMOUNT_WHOLE CHECK (AMOUNT = TRUNCATE(AMOUNT, 0) AND AMOUNT <= 2147483647);
