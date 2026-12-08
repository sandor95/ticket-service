package hu.otp.partner.it;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import hu.otp.partner.PartnerApplication;
import hu.otp.partner.hold.HoldExpiryJob;
import hu.otp.trace.TraceIds;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;

class HoldExpiryTwoInstancesIT extends PartnerIntegrationTest {

    // NOTE: the seats of event 5 (S6 to S10) are used by this class only
    static final List<String> SEATS = List.of("S6", "S7", "S8", "S9", "S10");

    static ConfigurableApplicationContext podB;

    @Autowired
    private HoldExpiryJob podA;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeAll
    static void startSecondInstance() {
        // NOTE: command-line arguments outrank application.yml; default properties would connect to the local database
        podB = new SpringApplicationBuilder(PartnerApplication.class)
                .web(WebApplicationType.NONE)
                .run("--spring.config.import=file:src/main/resources/application.yml",
                     "--spring.autoconfigure.exclude=",
                     "--spring.datasource.url=" + jdbcUrl("PARTNER"),
                     "--spring.datasource.username=PARTNER",
                     "--spring.datasource.password=PARTNER_123",
                     "--spring.flyway.locations=classpath:db/migration,classpath:db/seed",
                     "--partner.expiry-job.initial-delay=PT1H",
                     "--partner.expiry-job.lock-at-least-for=PT0S");
    }

    @AfterAll
    static void stopSecondInstance() {
        podB.close();
    }

    @Test
    void m5BothInstancesRunningTheJobAtOnceShouldClearEachExpiredHoldOnce() throws Exception {
        holdExpired("m5-at-once");

        runAtOnce(podA, podB.getBean(HoldExpiryJob.class));

        assertEquals(SEATS.size(), countHistory("m5-at-once", "EXPIRE"));
        assertEquals(0, countHeld("m5-at-once"));
    }

    @Test
    void s25ShouldPauseTheJobUntilTheLockOfTheDeadInstanceExpires() throws Exception {
        holdExpired("s25");
        jdbcTemplate.update("INSERT INTO SHEDLOCK (NAME, LOCK_UNTIL, LOCKED_AT, LOCKED_BY) VALUES ('partner-hold-expiry', "
                            + "UTC_TIMESTAMP(3) + INTERVAL 3 SECOND, UTC_TIMESTAMP(3), 'dead-pod') ON DUPLICATE KEY UPDATE "
                            + "LOCK_UNTIL = UTC_TIMESTAMP(3) + INTERVAL 3 SECOND, LOCKED_BY = 'dead-pod'");

        final double lockUntil = jdbcTemplate.queryForObject(
                "SELECT UNIX_TIMESTAMP(LOCK_UNTIL) FROM SHEDLOCK WHERE NAME = 'partner-hold-expiry'", Double.class);

        runAtOnce(podA, podB.getBean(HoldExpiryJob.class));
        int clearedWhileLocked = countHistory("s25", "EXPIRE");
        runUntilCleared(podB.getBean(HoldExpiryJob.class), "s25");

        assertEquals(0, clearedWhileLocked);
        assertEquals(SEATS.size(), countHistory("s25", "EXPIRE"));
        assertEquals(0, countHeld("s25"));
        assertTrue(jdbcTemplate.queryForObject("SELECT MIN(UNIX_TIMESTAMP(CREATED_AT)) FROM TICKET_HISTORY "
                                               + "WHERE TRANSACTION_ID LIKE 's25-%'", Double.class) >= lockUntil);
    }

    @Test
    void shouldLogEachRoundWithItsOwnTraceId() {
        HoldExpiryJob job = podB.getBean(HoldExpiryJob.class);
        Logger logger = (Logger) LoggerFactory.getLogger(HoldExpiryJob.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        List<String> ids;
        try {
            ids = runRoundsUntilTwoLogged(job, appender);
        } finally {
            logger.detachAppender(appender);
        }

        assertEquals(2, ids.size());
        assertNotNull(ids.get(0));
        assertNotEquals(ids.get(0), ids.get(1));
    }

    // NOTE: T-31: ShedLock skips a direct call while a scheduled round holds the lock, or while a clock step of the Docker
    // VM keeps LOCK_UNTIL in the future; the call is repeated until two rounds ran on this thread
    private static List<String> runRoundsUntilTwoLogged(HoldExpiryJob job, ListAppender<ILoggingEvent> appender) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        List<String> ids = List.of();
        while (ids.size() < 2) {
            assertTrue(System.nanoTime() < deadline, "two expiry rounds did not run within 5 s");
            job.expireHolds();
            List<ILoggingEvent> events;
            // NOTE: the scheduled rounds append on their own thread; AppenderBase.doAppend locks the appender
            synchronized (appender) {
                events = new ArrayList<>(appender.list);
            }
            ids = events.stream()
                        .filter(event -> Thread.currentThread().getName().equals(event.getThreadName()))
                        .map(event -> event.getMDCPropertyMap().get(TraceIds.MDC_KEY))
                        .toList();
            if (ids.size() < 2) {
                LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(100));
            }
        }
        return ids.subList(0, 2);
    }

    private void holdExpired(String transactionPrefix) {
        for (String seat : SEATS) {
            jdbcTemplate.update("UPDATE TICKET T JOIN SEAT S ON S.ID = T.SEAT_ID SET T.HOLD_CALLER = 'TICKET-API', "
                                + "T.HOLD_TX_ID = ?, T.HOLD_EXPIRES_AT = NOW() - INTERVAL 1 SECOND, T.SOLD_CALLER = NULL, "
                                + "T.SOLD_TX_ID = NULL, T.RESERVATION_ID = NULL WHERE T.EVENT_ID = 5 AND S.SEAT_CODE = ?",
                                transactionPrefix + "-" + seat, seat);
        }
    }

    private int countHistory(String transactionPrefix, String action) {
        return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM TICKET_HISTORY WHERE TRANSACTION_ID LIKE ? AND ACTION = ?",
                                           Integer.class, transactionPrefix + "-%", action);
    }

    private int countHeld(String transactionPrefix) {
        return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM TICKET WHERE HOLD_TX_ID LIKE ?", Integer.class,
                                           transactionPrefix + "-%");
    }

    private void runUntilCleared(HoldExpiryJob job, String transactionPrefix) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        while (countHistory(transactionPrefix, "EXPIRE") < SEATS.size() && System.nanoTime() < deadline) {
            job.expireHolds();
            Thread.sleep(200L);
        }
    }

    private static void runAtOnce(HoldExpiryJob first, HoldExpiryJob second) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<?> a = executor.submit(() -> awaitAndRun(start, first));
            Future<?> b = executor.submit(() -> awaitAndRun(start, second));
            start.countDown();
            a.get();
            b.get();
        }
    }

    private static Void awaitAndRun(CountDownLatch start, HoldExpiryJob job) throws InterruptedException {
        start.await();
        job.expireHolds();
        return null;
    }
}
