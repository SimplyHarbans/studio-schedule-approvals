package studio.timbre;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpSession;
import static org.junit.jupiter.api.Assertions.*;
import static studio.timbre.DraftServiceTest.ANSWER;
import static studio.timbre.DraftServiceTest.REQUEST;

class OrchestrationTest {
    private static DraftService service(Function<String, DraftService.Candidate> reviewer) {
        return new DraftService(Optional.of(new DraftService.Agents("fixture", ignored -> ANSWER, reviewer)));
    }

    @Test void twoReadingsMustAgreeAndUnsafeMessagesStopEarly() {
        AtomicInteger calls = new AtomicInteger();
        var enabled = service(text -> {
            calls.incrementAndGet();
            return REQUEST.equals(text) ? ANSWER : null;
        });
        var first = enabled.suggest(REQUEST);
        assertEquals("grounded", first.status());
        assertEquals(ANSWER, first.candidate());
        assertEquals(List.of("proposer", "grounding", "reviewer", "decision"),
            first.trace().spans().stream().map(DraftTelemetry.Span::role).toList());
        assertTrue(first.trace().spans().stream().allMatch(span -> "passed".equals(span.status())));
        var rejected = enabled.suggest("Cancel. " + REQUEST);
        assertEquals("clarify", rejected.status());
        assertNull(rejected.candidate());
        assertEquals("skipped", rejected.trace().spans().get(2).status());
        assertEquals(1, calls.get());

        var disagreement = service(text -> new DraftService.Candidate(true, 5, true, "10:00",
            "4 musicians", "10:00", "step-free access")).suggest(REQUEST);
        assertEquals("clarify", disagreement.status());
        assertNull(disagreement.candidate());
        assertEquals("withheld", disagreement.trace().spans().get(2).status());

        var outage = service(text -> { throw new IllegalStateException(text); }).suggest(REQUEST);
        assertEquals("unavailable", outage.status());
        assertNull(outage.candidate());
        assertFalse(outage.trace().toString().contains(REQUEST));

        var window = DraftTelemetry.forSession(new MockHttpSession(), "staff");
        for (var draft : List.of(first, rejected, disagreement, outage)) window.record(draft.trace());
        var snapshot = window.snapshot("fixture", true);
        assertEquals(7, snapshot.modelCalls());
        assertEquals(1, snapshot.grounded());
        assertEquals(2, snapshot.clarify());
        assertEquals(1, snapshot.unavailable());
        assertEquals(outage.trace(), snapshot.traces().getFirst());
    }

    @Test void timedOutCallCannotGrowAnUnboundedQueue() throws Exception {
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var pipeline = new DraftService(Optional.of(new DraftService.Agents("fixture", text -> {
            started.countDown();
            // Simulate a backend that ignores an interruption until its transport exits.
            while (release.getCount() > 0) {
                try {
                    if (!release.await(3, TimeUnit.SECONDS)) return null;
                } catch (InterruptedException ignored) { }
            }
            return ANSWER;
        }, text -> ANSWER)), 100);
        try {
            var slow = pipeline.suggest(REQUEST);
            assertTrue(started.await(1, TimeUnit.SECONDS));
            assertEquals("unavailable", slow.status());
            assertNull(slow.candidate());
            assertEquals("busy", pipeline.suggest(REQUEST).trace().spans().getFirst().status());
        } finally {
            release.countDown();
        }
    }

    @Test void percentileUsesOnlyTheLatest32CompletedRequests() {
        var window = DraftTelemetry.forSession(new MockHttpSession(), "staff");
        for (int i = 40; i >= 1; i--) {
            window.record(new DraftTelemetry.Trace(UUID.randomUUID(), "disabled", i, "fixture", List.of()));
        }
        var snapshot = window.snapshot("disabled", false);
        assertEquals(32, snapshot.total());
        assertEquals(31, snapshot.p95Ms());
        assertEquals(32, snapshot.disabled());
        assertEquals(0, snapshot.modelCalls());
    }

    @Test void slowFirstRequestCannotReplaceTheSecondTabsDraft() throws Exception {
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var ai = new DraftService(Optional.of(new DraftService.Agents("test", text -> {
            entered.countDown();
            try { release.await(4, TimeUnit.SECONDS); }
            catch (InterruptedException e) { throw new IllegalStateException(e); }
            return ANSWER;
        }, ignored -> ANSWER)));
        var controller = new IntakeController(ai);
        var session = new MockHttpSession();
        var message = new IntakeController.Message(REQUEST);
        try (var workers = java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor()) {
            var first = workers.submit(() -> controller.draft(() -> "coordinator", message, session));
            assertTrue(entered.await(3, TimeUnit.SECONDS));
            var latest = controller.draft(() -> "coordinator", new IntakeController.Message("New request"), session);
            release.countDown();
            var failure = assertThrows(java.util.concurrent.ExecutionException.class,
                () -> first.get(5, TimeUnit.SECONDS));
            var conflict = assertInstanceOf(org.springframework.web.server.ResponseStatusException.class, failure.getCause());
            assertEquals(409, conflict.getStatusCode().value());
            var bound = assertInstanceOf(IntakeController.BoundDraft.class, session.getAttribute("intake.draft"));
            assertEquals(latest, bound.ticket());
            assertEquals("New request", bound.text());
        }
    }
}
