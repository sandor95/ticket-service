-- NOTE: expand only; the reserve endpoint keeps working until it is removed in a later version
ALTER TABLE TICKET
    ADD COLUMN HOLD_CALLER     VARCHAR(50) NULL COMMENT 'x-api-name of the caller that holds the seat',
    ADD COLUMN HOLD_TX_ID      VARCHAR(64) NULL COMMENT 'x-transaction-id of the hold',
    ADD COLUMN HOLD_EXPIRES_AT TIMESTAMP   NULL COMMENT 'The expiry job clears the hold after this time',
    ADD COLUMN SOLD_CALLER     VARCHAR(50) NULL COMMENT 'x-api-name of the caller that bought the seat',
    ADD COLUMN SOLD_TX_ID      VARCHAR(64) NULL COMMENT 'x-transaction-id of the sale; the seat is sold when set',
    ADD INDEX IDX_TICKET_HOLD_EXPIRES_AT (HOLD_EXPIRES_AT),
    -- NOTE: the row lock of a seat operation uses this key, so it locks exactly one ticket
    ADD UNIQUE KEY UQ_TICKET_EVENT_SEAT (EVENT_ID, SEAT_ID);

-- NOTE: seats reserved before this version were sold by ticket-api through the reserve endpoint
UPDATE TICKET
SET SOLD_CALLER = 'TICKET-API',
    SOLD_TX_ID  = CONCAT('legacy-', RESERVATION_ID)
WHERE RESERVATION_ID IS NOT NULL;

CREATE TABLE TICKET_HISTORY
(
    ID             BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    TICKET_ID      INT          NOT NULL,
    EVENT_ID       INT          NOT NULL,
    SEAT_CODE      VARCHAR(10)  NOT NULL,
    TRANSACTION_ID VARCHAR(64)  NULL COMMENT 'x-transaction-id of the request, or the cleared hold for EXPIRE',
    CALLER         VARCHAR(50)  NOT NULL COMMENT 'x-api-name, or EXPIRY_JOB',
    ACTION         VARCHAR(20)  NOT NULL,
    REASON         VARCHAR(255) NOT NULL,
    CREATED_AT     TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    INDEX IDX_TICKET_HISTORY_TICKET (TICKET_ID),
    INDEX IDX_TICKET_HISTORY_TRANSACTION (TRANSACTION_ID)
) COMMENT 'Append-only history of every ticket change';

CREATE TABLE SHEDLOCK
(
    NAME       VARCHAR(64)  NOT NULL PRIMARY KEY,
    LOCK_UNTIL TIMESTAMP(3) NOT NULL,
    LOCKED_AT  TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    LOCKED_BY  VARCHAR(255) NOT NULL
) COMMENT 'Cluster-wide locks of the scheduled jobs (ShedLock, ADR-0011)';
