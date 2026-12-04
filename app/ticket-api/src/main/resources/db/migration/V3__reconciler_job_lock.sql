-- NOTE: cluster-wide lock of the reconciler (ShedLock, ADR-0011); the instance holding it runs the round
CREATE TABLE SHEDLOCK
(
    NAME       VARCHAR(64)  NOT NULL PRIMARY KEY,
    LOCK_UNTIL TIMESTAMP(3) NOT NULL,
    LOCKED_AT  TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    LOCKED_BY  VARCHAR(255) NOT NULL
) COMMENT 'Cluster-wide locks of the scheduled jobs (ShedLock, ADR-0011)';
