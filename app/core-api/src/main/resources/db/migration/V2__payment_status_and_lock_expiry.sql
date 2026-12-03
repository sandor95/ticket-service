-- FEAT-01 slice 1 (plan section 2.1): stored payment outcomes and an expiring payment lock.
-- NOTE: expand only. The defaults keep an instance of the previous version working during a rolling
-- update: it stores successful payments only, and its locks get the same 60 s expiry.

ALTER TABLE PAYMENT
    ADD COLUMN STATUS     VARCHAR(20) NOT NULL DEFAULT 'PAID' COMMENT 'PAID, REJECTED, VOIDED or REFUNDED',
    ADD COLUMN UPDATED_AT TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT 'Last status change';

UPDATE PAYMENT
SET STATUS     = CASE WHEN ERROR_CODE IS NULL THEN 'PAID' ELSE 'REJECTED' END,
    UPDATED_AT = TRANSACTION_TIME;

ALTER TABLE PAYMENT_LOCK
    ADD COLUMN EXPIRES_AT TIMESTAMP   NOT NULL DEFAULT (CURRENT_TIMESTAMP + INTERVAL 60 SECOND) COMMENT 'The lock is active while NOW() < EXPIRES_AT',
    ADD COLUMN OWNER      VARCHAR(36) NULL COMMENT 'Token of the request that holds the lock; only the owner releases it';

UPDATE PAYMENT_LOCK
SET EXPIRES_AT = CREATED_AT + INTERVAL 60 SECOND;
