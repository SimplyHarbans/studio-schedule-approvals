package studio.timbre;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;

class DraftServiceTest {
    static final String REQUEST = "We need a room for 4 musicians at 10:00 with step-free access.";
    static final DraftService.Candidate ANSWER = new DraftService.Candidate(
        true, 4, true, "10:00", "4 musicians", "10:00", "step-free access");

    @Test void chatClientUsesStructuredOllamaRequestAndReturnsEvidence() throws Exception {
        var json = JsonMapper.builder().build();
        var sent = new AtomicReference<String>();
        var output = new AtomicReference<>(json.writeValueAsString(new Interpretation.Proposal(true, 4, true, "10:00")));
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/chat", exchange -> {
            sent.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            var response = json.writeValueAsBytes(Map.of("model", "example", "done", true,
                "created_at", "2026-10-01T00:00:00Z",
                "message", Map.of("role", "assistant", "content", output.get())));
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.start();
        try {
            var client = Interpretation.client("http://127.0.0.1:" + server.getAddress().getPort(), "example");
            var candidate = Interpretation.extract(client, REQUEST);
            assertEquals(ANSWER, candidate);
            var request = json.readTree(sent.get());
            assertTrue(request.path("format").path("properties").has("people"), sent.get());
            assertEquals("system", request.at("/messages/0/role").asString());
            assertEquals(REQUEST, request.at("/messages/1/content").asString());
            assertFalse(request.path("stream").asBoolean());
            var service = new Interpretation().intake(true, "example", "http://127.0.0.1:" + server.getAddress().getPort());
            assertEquals("grounded", service.suggest(REQUEST).status());
            var reviewer = json.readTree(sent.get());
            assertEquals(Interpretation.REVIEW, reviewer.at("/messages/0/content").asString());
            assertEquals(REQUEST, reviewer.at("/messages/1/content").asString());
            assertEquals(2, reviewer.path("messages").size());
            output.set("not structured");
            assertEquals("unavailable", service.suggest(REQUEST).status());
        } finally {
            server.stop(0);
        }
    }

    @Test void norwegianAndExplicitStairs() {
        assertTrue(DraftService.grounded("Vi er 4 musikere og trenger trinnfri adkomst kl. 10:00.",
            new DraftService.Candidate(true, 4, true, "10:00", "4 musikere", "10:00", "trinnfri adkomst")));
        assertTrue(DraftService.grounded("2 personer kl. 13:00. Trapper er greit.",
            new DraftService.Candidate(true, 2, false, "13:00", "2 personer", "13:00", "Trapper er greit")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"4 musicians at 10:00 with no step-free access.",
        "4 musicians at 10:00 with step-free access, or 13:00.",
        "4 musicians at 10:00 with step-free access for 2 guests.",
        "4 musicians at 10:00.", "4 musicians at 13:00 with step-free access.",
        "Cancel the room for 4 musicians at 10:00 with step-free access.",
        "What is the policy for 4 musicians at 10:00 with step-free access?",
        "14 musicians at 10:00 with step-free access.", "4 musicians at 10:00, stairs are fine."})
    void noPrefillOnIncompleteConflictingOrInventedEvidence(String text) {
        var draft = new DraftService(Optional.of(new DraftService.Agents("fixture", ignored -> ANSWER, ignored -> ANSWER))).suggest(text);
        assertEquals("clarify", draft.status());
        assertNull(draft.candidate());
    }

    @Test void policyQuestionStaysWithStaffEvenIfModelSaysBooking() {
        var request = "Hva er avbestillingsreglene for 4 musikere kl. 10:00 med trinnfri adkomst?";
        var result = DraftService.compare(request, new Interpretation.Proposal(true, 4, true, "10:00"));
        assertFalse(DraftService.grounded(request, result));
    }

    @Test void disagreementOrModelErrorLeavesManualRoute() {
        assertFalse(DraftService.grounded(REQUEST, new DraftService.Candidate(
            true, 4, false, "10:00", "4 musicians", "10:00", "step-free access")));
        assertFalse(DraftService.grounded(REQUEST, new DraftService.Candidate(
            false, 4, true, "10:00", "4 musicians", "10:00", "step-free access")));
        var failed = new DraftService(Optional.of(new DraftService.Agents("fixture",
            text -> { throw new IllegalStateException(); }, ignored -> ANSWER))).suggest(REQUEST);
        assertEquals("unavailable", failed.status());
        assertNull(failed.candidate());
        var disabled = new DraftService(Optional.empty()).suggest(REQUEST);
        assertEquals("disabled", disabled.status());
        assertNull(disabled.candidate());
    }
}
