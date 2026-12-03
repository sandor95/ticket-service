CREATE TABLE USER
(
    ID    INT(10)      NOT NULL AUTO_INCREMENT PRIMARY KEY COMMENT 'Unique identifier',
    NAME  VARCHAR(200) NOT NULL COMMENT 'User''s full name',
    EMAIL VARCHAR(200) NOT NULL UNIQUE COMMENT 'User''s e-mail address',
    INDEX IDX_ID (ID),
    INDEX IDX_NAME_EMAIL (NAME, EMAIL)
);

CREATE TABLE DEVICE
(
    ID          INT(10)    NOT NULL AUTO_INCREMENT PRIMARY KEY COMMENT 'Unique identifier',
    USER_ID     INT(10)    NOT NULL COMMENT 'User''s unique identifier',
    DEVICE_HASH MEDIUMTEXT NOT NULL COMMENT 'Raw hash value'
);

CREATE TABLE TOKEN
(
    ID       INT(10)    NOT NULL AUTO_INCREMENT PRIMARY KEY COMMENT 'Unique identifier',
    USER_ID  INT(10)    NOT NULL COMMENT 'User''s unique identifier',
    TOKEN    MEDIUMTEXT NOT NULL COMMENT 'Raw token value', -- can this be UNIQUE? it seems it could (if it would be JWT (e.g. SSO token) than is must be unique and it would be stored in a Redis)
    VALID_TO TIMESTAMP  NOT NULL COMMENT 'Token expiration timestamp'
);

CREATE TABLE BANK_CARD
(
    ID          INT(10)      NOT NULL AUTO_INCREMENT PRIMARY KEY COMMENT 'Unique identifier',
    USER_ID     INT(10)      NOT NULL COMMENT 'User''s unique identifier',
    CARD_ID     VARCHAR(10)  NOT NULL UNIQUE COMMENT 'Card''s unique identifier',
    CARD_NUMBER VARCHAR(200) NOT NULL UNIQUE COMMENT 'Number of the bank card',
    CVC         SMALLINT(3)  NOT NULL COMMENT 'Card Verification Code',
    NAME        VARCHAR(200) NOT NULL COMMENT 'Owner of the bank card',
    VALID_TO    DATE         NOT NULL COMMENT 'Expiration month of the bank card. It stores the 1st day of the last valid month!
                                                For example: 2022-02-01, it means the card valid till 2022-02-28 and invalid from 2022-03-01.',
    AMOUNT      INT(10)      NOT NULL COMMENT 'Actual amount',
    CURRENCY    VARCHAR(10)  NOT NULL COMMENT 'Currency of the card'
);

CREATE TABLE PAYMENT
(
    ID                     INT(10) PRIMARY KEY AUTO_INCREMENT COMMENT 'Unique identifier for the payment',
    USER_ID                INT(10) COMMENT 'Identifier of the user making the payment',
    CARD_ID                VARCHAR(10) COMMENT 'Identifier of the card used for the payment',
    AMOUNT                 INT(10) COMMENT 'Amount of the payment',
    CURRENCY               VARCHAR(10) COMMENT 'Currency of the payment',
    PAYMENT_TRANSACTION_ID VARCHAR(255) UNIQUE COMMENT 'Unique transaction identifier for the payment',
    ERROR_CODE             INT(5) COMMENT 'The code of the error occurred during payment',
    TRANSACTION_TIME       TIMESTAMP NOT NULL COMMENT 'Timestamp of the payment'
);

CREATE TABLE PAYMENT_LOCK
(
    ID             INT(10)      NOT NULL PRIMARY KEY AUTO_INCREMENT COMMENT 'Lock ID.',
    CARD_ID        VARCHAR(10)  NOT NULL COMMENT 'References CARD.CARD_ID.',
    USER_ID        INT(10)      NOT NULL COMMENT 'References USER.ID',
    TRANSACTION_ID VARCHAR(200) NOT NULL UNIQUE COMMENT 'An OTP Mobil system-wide ID for payment transaction.',
    CREATED_AT     TIMESTAMP    NOT NULL DEFAULT NOW() COMMENT 'Lock creation timestamp',
    UNIQUE KEY UQ_EVENT_USER (CARD_ID, USER_ID) -- NOTE: fails the lock insert if user wants to start another payment
);


ALTER TABLE DEVICE
    ADD FOREIGN KEY (USER_ID) REFERENCES USER (ID);

ALTER TABLE TOKEN
    ADD FOREIGN KEY (USER_ID) REFERENCES USER (ID);

ALTER TABLE BANK_CARD
    ADD FOREIGN KEY (USER_ID) REFERENCES USER (ID);

ALTER TABLE PAYMENT
    ADD FOREIGN KEY (USER_ID) REFERENCES USER (ID);
