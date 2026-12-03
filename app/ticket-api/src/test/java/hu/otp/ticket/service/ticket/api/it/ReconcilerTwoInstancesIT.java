package hu.otp.ticket.service.ticket.api.it;

import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.LongStream;

import hu.otp.ticket.service.ticket.api.TicketApiApplication;
import hu.otp.ticket.service.ticket.api.model.ReservationLock;
import hu.otp.ticket.service.ticket.api.reconciler.Reconciler;
import hu.otp.ticket.service.ticket.api.reconciler.ReconcilerJob;
import hu.otp.ticket.service.ticket.api.reservation.ReservationLockService;
import hu.otp.ticket.service.ticket.api.reservation.ReservationReasons;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.TestPropertySource;

// NOTE: M5: pod A is the test context, pod B a second context on the same database and stubs; the purchase lock
// tests show that the lock is shared by the instances through the database
@ExtendWith(OutputCaptureExtension.class)
@TestPropertySource(properties = "reconciler.lock-at-least-for=PT0S")
class ReconcilerTwoInstancesIT extends ReconcilerSupport {

    private static final List<Long> EVENTS = LongStream.rangeClosed(8201L, 8205L).boxed().toList();

    private static final String ROUND_LOG = "Reconciler round:";

    static ConfigurableApplicationContext podB;

    @Autowired
    private ReconcilerJob podA;

    @Autowired
    private Reconciler reconcilerA;

    @Autowired
    private ReservationLockService lockA;

    @BeforeAll
    static void startSecondInstance() {
        // NOTE: command-line arguments outrank application.yml
        podB = new SpringApplicationBuilder(TicketApiApplication.class)
                .web(WebApplicationType.NONE)
                .run("--spring.config.import=file:src/main/resources/application.yml",
                     "--spring.datasource.url=jdbc:mysql://" + MYSQL.getHost() + ":" + MYSQL.getMappedPort(3306)
                     + "/TICKET_DEV?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true",
                     "--spring.datasource.username=TICKET",
                     "--spring.datasource.password=TICKET_123",
                     "--spring.rabbitmq.host=" + RABBIT.getHost(),
                     "--spring.rabbitmq.port=" + RABBIT.getAmqpPort(),
                     "--core-api.url=" + REMOTE.baseUrl() + "/",
                     "--partner-api.url=" + REMOTE.baseUrl() + "/",
                     "--reconciler.initial-delay=PT1H",
                     "--reconciler.lock-at-least-for=PT0S");
    }

    @AfterAll
    static void stopSecondInstance() {
        podB.close();
    }

    @Test
    void m5s24BothInstancesStartingTheJobAtOnceShouldRunOneRoundThatConfirmsEachRowOnce(CapturedOutput output)
            throws Exception {
        // given
        List<String> transactionIds = paidRows();
        ReconcilerJob jobB = podB.getBean(ReconcilerJob.class);

        // when
        runAtOnce(() -> run(podA), () -> run(jobB));

        // then
        assertEquals(1, output.getOut().split(ROUND_LOG, -1).length - 1);
        assertConfirmedOnce(transactionIds);
    }

    @Test
    void i12RoundsRunningAtOnceWithoutTheJobLockShouldStillMoveEachRowOnce() throws Exception {
        // given
        List<String> transactionIds = paidRows();
        Reconciler reconcilerB = podB.getBean(Reconciler.class);

        // when
        List<Integer> handled = runAtOnce(reconcilerA::runRound, reconcilerB::runRound);

        // then
        assertEquals(EVENTS.size(), handled.get(0) + handled.get(1));
        assertConfirmedOnce(transactionIds);
    }

    @Test
    void purchaseLockOfOneInstanceShouldBlockTheSameUserAndEventOnTheOtherUntilItsOwnerReleasesIt() {
        // given
        ReservationLockService lockB = podB.getBean(ReservationLockService.class);
        ReservationLock owned = lockA.lock(8301L, 2001L, tx());

        // when, then
        assertThrows(DataIntegrityViolationException.class, () -> lockB.lock(8301L, 2001L, tx()));
        lockB.unlock(ReservationLock.builder().eventId(8301L).userId(2001L).transactionId(tx()).build());
        assertEquals(1, locks(), "another transaction cannot release the lock");
        lockA.unlock(owned);
        lockB.unlock(lockB.lock(8301L, 2001L, tx()));
        assertNothingOpen();
    }

    @Test
    void purchaseLocksTakenOnBothInstancesAtOnceShouldLetExactlyOneWin() throws Exception {
        // given
        ReservationLockService lockB = podB.getBean(ReservationLockService.class);

        // when
        List<Integer> won = runAtOnce(() -> tryLock(lockA), () -> tryLock(lockB));

        // then
        assertEquals(1, won.get(0) + won.get(1));
        assertEquals(1, locks());
    }

    @Test
    void staleLockOfCrashedInstanceShouldBeReleasedByTheOtherInstance() {
        // given
        ReservationLockService lockB = podB.getBean(ReservationLockService.class);
        insertLock(8303L, "crashed-" + tx());

        // when
        int released = lockB.releaseStaleLocks(Duration.ofMinutes(3));

        // then
        assertEquals(1, released);
        lockB.unlock(lockB.lock(8303L, 2000L, tx()));
        assertNothingOpen();
    }

    private int locks() {
        return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM RESERVATION_LOCK", Integer.class);
    }

    // NOTE: the loser may get a duplicate key or a locking failure (TODO.md T-19); either way it holds no lock
    private static Integer tryLock(ReservationLockService service) {
        try {
            service.lock(8302L, 2002L, tx());
            return 1;
        } catch (DataAccessException e) {
            return 0;
        }
    }

    private static String tx() {
        return UUID.randomUUID().toString();
    }

    private List<String> paidRows() {
        for (long eventId : EVENTS) {
            // NOTE: the delay keeps the first round open while the second one starts
            stubSeat("confirm", eventId, okJson("{\"status\":\"SOLD\",\"reservationId\":" + eventId + "}").withFixedDelay(200));
        }
        return EVENTS.stream().map(eventId -> insertRow(eventId, "PAID", 0)).toList();
    }

    private void assertConfirmedOnce(List<String> transactionIds) {
        for (int i = 0; i < EVENTS.size(); i++) {
            assertEquals(1, calls("/confirm/event/" + EVENTS.get(i) + "/seat/" + SEAT));
            assertEquals(List.of("PAID|CONFIRMED|" + ReservationReasons.saleConfirmed(EVENTS.get(i))),
                         history(transactionIds.get(i)));
        }
        assertNothingOpen();
    }

    private static Integer run(ReconcilerJob job) {
        job.reconcile();
        return 0;
    }

    private static List<Integer> runAtOnce(Callable<Integer> first, Callable<Integer> second) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<Integer> a = executor.submit(() -> awaitAndCall(start, first));
            Future<Integer> b = executor.submit(() -> awaitAndCall(start, second));
            start.countDown();
            return List.of(a.get(), b.get());
        }
    }

    private static Integer awaitAndCall(CountDownLatch start, Callable<Integer> call) throws Exception {
        start.await();
        return call.call();
    }
}
