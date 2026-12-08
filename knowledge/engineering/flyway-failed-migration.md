---
title: Recovering from a failed Flyway migration on MySQL
date: 2026-12-08
status: decided
source: Flyway 12.4.0 bytecode (DbMigrate), ADR-0012 erratum of 2026-12-08, review finding M-1 of the T-23/27/28/29 branch
---

# Recovering from a failed Flyway migration on MySQL

## What happens

- MySQL has no transactional DDL. When a migration fails, Flyway writes a history row with `success = 0` (Flyway 12.4.0, `DbMigrate`: the row is written whenever the database does not support DDL transactions).
- On the next start, `migrate` validates first and stops with "Detected failed migration to version N". **A restart never retries the migration**: every new pod fails to start until the row is removed; pods of the previous version keep serving.
- A single `ALTER TABLE` is atomic in MySQL 8 and later: it is applied completely or not at all. A script with several statements can be left **half applied**.
- The typical cause is `lock_wait_timeout` (error 1205): open transactions hold the table's metadata lock longer than the 30 s the money migrations allow.

## Recovery

Run as the Flyway user (`FLYWAY_USER`) against the service's database. Do it while the load is low, so the metadata lock is free on the next attempt.

1. Find the failed row:
   ```sql
   SELECT installed_rank, version, description, success FROM flyway_schema_history WHERE success = 0;
   ```
2. Find out which statements of the script took effect (`information_schema.COLUMNS` for types, `information_schema.CHECK_CONSTRAINTS` for constraints).
3. Bring the schema back to the state before the script, so the whole script can run again (see the core-api case below). Do not complete the script by hand: the history would then claim a script ran that did not.
4. Remove the failed row: `flyway repair` (Flyway CLI or Maven plugin), or the equivalent for a failed row only:
   ```sql
   DELETE FROM flyway_schema_history WHERE success = 0 AND version = '<N>';
   ```
   Prefer the `DELETE`: `repair` also realigns the checksums of every applied migration, which hides an edited migration.
5. Restart one pod and check its log for "Successfully applied"; then roll the rest.

## Case: a script with two `ALTER` statements

Worked example: core-api's first version of `V3__money_as_decimal.sql` converted `BANK_CARD.AMOUNT`, then `PAYMENT.AMOUNT`. If the second `ALTER` had failed, `BANK_CARD` would already have been `DECIMAL(19,4)` with `CK_BANK_CARD_AMOUNT_WHOLE`. The script was split on 2026-12-08 into `V3__bank_card_amount_as_decimal.sql` and `V4__payment_amount_as_decimal.sql`, one `ALTER` each, before it had run on any database that keeps its data; the steps below show the undo for such a script.

- Check:
  ```sql
  SELECT TABLE_NAME, DATA_TYPE FROM information_schema.COLUMNS
   WHERE TABLE_SCHEMA = DATABASE() AND COLUMN_NAME = 'AMOUNT' AND TABLE_NAME IN ('BANK_CARD', 'PAYMENT');
  SELECT CONSTRAINT_NAME FROM information_schema.CHECK_CONSTRAINTS
   WHERE CONSTRAINT_SCHEMA = DATABASE() AND CONSTRAINT_NAME LIKE 'CK\_%\_AMOUNT\_WHOLE';
  ```
- Undo the first statement if `BANK_CARD.AMOUNT` is `decimal` (lossless: the CHECK kept every value whole and inside `INT`):
  ```sql
  ALTER TABLE BANK_CARD
      DROP CHECK CK_BANK_CARD_AMOUNT_WHOLE,
      MODIFY AMOUNT INT(10) NOT NULL COMMENT 'Actual amount';
  ```
- Then steps 4 and 5.

Every money migration now holds one `ALTER` (core-api V3 and V4, partner's `V3__price_as_decimal.sql`, ticket-api's `V4__amount_as_decimal.sql`): after a failure the schema is unchanged, and only steps 4 and 5 are needed.

## Rule for new migrations

One DDL statement per versioned migration where a partial state would need manual undo; a failure then needs only step 4.
