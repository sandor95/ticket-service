package hu.otp.ticket.service.ticket.api.it;

import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.LongStream;

import hu.otp.ticket.service.ticket.api.TicketApiApplication;
import hu.otp.ticket.service.ticket.api.reconciler.Reconciler;
import hu.otp.ticket.service.ticket.api.reconciler.ReconcilerJob;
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
import org.springframework.test.context.TestPropertySource;

// NOTE: M5: pod A is the test context, pod B a second context on the same database and stubs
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
