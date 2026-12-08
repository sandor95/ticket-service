-- T-29 step 11 (ADR-0012): the gate release. Drops the integer-only CHECK constraint of RESERVATION.AMOUNT, so fractional amounts
-- and amounts above the old INT range can be stored.
-- IMPORTANT: one-way point. Once a fractional value is stored, the previous version would truncate it; going back is
-- a forward fix only. Released on 2026-12-08, while no environment kept data or ran the previous version.
-- IMPORTANT: one DDL statement per migration (MySQL has no transactional DDL); the metadata lock wait is bounded to 30 s.

SET SESSION lock_wait_timeout = 30;

ALTER TABLE RESERVATION DROP CHECK CK_RESERVATION_AMOUNT_WHOLE;
