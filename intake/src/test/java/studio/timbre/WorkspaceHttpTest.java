package studio.timbre;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"TIMBRE_PASSWORD=only-in-test-context", "timbre.ollama.enabled=false"})
class WorkspaceHttpTest {
    @Autowired WebApplicationContext context;
    MockMvc http;
    String owner;
    JsonMapper json = JsonMapper.builder().build();

    @BeforeEach void initialize() {
        http = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        owner = "staff-" + UUID.randomUUID();
    }

    private Map<String, Object> request() {
        return new LinkedHashMap<>(Map.of("title", "Night rehearsal", "musician", "Northbound",
            "message", "Four musicians need step-free access.", "date", "2026-12-28", "start", "10:00",
            "durationMinutes", 120, "people", 4, "stepFree", true, "reviewed", true,
            "requestId", UUID.randomUUID().toString()));
    }

    private JsonNode body(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsString());
    }

    private JsonNode create() throws Exception {
        return body(http.perform(post("/api/workspace/cases").with(user(owner).roles("COORDINATOR")).with(csrf())
            .contentType("application/json").content(json.writeValueAsString(request())))
            .andExpect(status().isOk()).andReturn());
    }

    private JsonNode action(JsonNode c, String type, Map<String,Object> fields, int expected) throws Exception {
        var payload = new LinkedHashMap<String,Object>(fields);
        payload.put("revision", c.path("revision").asLong());
        payload.put("type", type);
        return body(http.perform(post("/api/workspace/cases/" + c.path("id").asString() + "/actions")
            .with(user(owner).roles("COORDINATOR")).with(csrf()).contentType("application/json")
            .content(json.writeValueAsString(payload))).andExpect(status().is(expected)).andReturn());
    }

    @Test void APIsRequireSessionRoleAndCsrf() throws Exception {
        http.perform(get("/api/workspace")).andExpect(status().isUnauthorized());
        http.perform(get("/workspace/")).andExpect(status().is3xxRedirection());
        http.perform(get("/api/workspace").with(user("viewer").roles("VIEWER"))).andExpect(status().isForbidden());
        http.perform(post("/api/workspace/cases").with(user(owner).roles("COORDINATOR"))
            .contentType("application/json").content(json.writeValueAsString(request())))
            .andExpect(status().isForbidden());
        http.perform(get("/api/workspace").with(user(owner).roles("COORDINATOR")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.mode").value("server"))
            .andExpect(jsonPath("$.cases").isEmpty());
    }

    @Test void onlyComparisonChildFramesAllowSameOriginEmbedding() throws Exception {
        for (String path : new String[] {"/comparison/booking/index.html", "/comparison/invoice/index.html"}) {
            http.perform(get(path)).andExpect(status().is3xxRedirection());
            http.perform(get(path).with(user("viewer").roles("VIEWER"))).andExpect(status().isForbidden());
            http.perform(get(path).with(user(owner).roles("COORDINATOR")))
                .andExpect(status().isOk()).andExpect(header().string("X-Frame-Options", "SAMEORIGIN"))
                .andExpect(header().string("Content-Security-Policy", org.hamcrest.Matchers.containsString("frame-ancestors 'self'")));
        }
        for (String path : new String[] {"/workspace/index.html", "/comparison/index.html"}) {
            http.perform(get(path).with(user(owner).roles("COORDINATOR")))
                .andExpect(status().isOk()).andExpect(header().string("X-Frame-Options", "DENY"))
                .andExpect(header().string("Content-Security-Policy", org.hamcrest.Matchers.containsString("frame-ancestors 'none'")));
        }
    }

    @Test void forgedOwnerPriceAndStateFieldsCannotReachTheAggregate() throws Exception {
        for (String field : new String[] {"owner", "source", "price", "status", "booking", "events"}) {
            var payload = request();
            payload.put(field, "forged");
            http.perform(post("/api/workspace/cases").with(user(owner).roles("COORDINATOR")).with(csrf())
                .contentType("application/json").content(json.writeValueAsString(payload)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("invalid_json"));
        }
        var fractionalPeople = request();
        fractionalPeople.put("people", 4.5);
        http.perform(post("/api/workspace/cases").with(user(owner).roles("COORDINATOR")).with(csrf())
            .contentType("application/json").content(json.writeValueAsString(fractionalPeople)))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("invalid_json"));
        JsonNode c = create();
        action(c, "quote", Map.of("roomId", "birch", "amountOre", 1), 400);
        action(c, "reconcile", Map.of("registerOre", 33000.5, "invoiceOre", 33000), 400);
        http.perform(get("/api/workspace/cases/" + c.path("id").asString()).with(user(owner).roles("COORDINATOR")))
            .andExpect(jsonPath("$.revision").value(1));
    }

    @Test void lostReplyCommitsAndSameOperationRetryReturnsTheSavedBooking() throws Exception {
        JsonNode requested = create();
        JsonNode offer = action(requested, "quote", Map.of("roomId", "cedar"), 200);
        String quote = offer.path("quote").path("id").asString();
        JsonNode approved = action(offer, "approve", Map.of("quoteId", quote, "acceptedBy", "Musician Alex"), 200);
        String operation = UUID.randomUUID().toString();
        Map<String,Object> command = Map.of("quoteId", quote, "operationId", operation, "loseReply", true);
        JsonNode lost = action(approved, "book", command, 503);
        assertEquals("reply_interrupted", lost.path("code").asString());
        JsonNode recovered = body(http.perform(get("/api/workspace/cases/" + requested.path("id").asString())
            .with(user(owner).roles("COORDINATOR"))).andExpect(status().isOk()).andReturn());
        assertEquals("BOOKED", recovered.path("status").asString());
        JsonNode replay = action(approved, "book", command, 200);
        assertTrue(replay.path("replayed").asBoolean());
        assertEquals(recovered.path("booking"), replay.path("booking"));
        assertEquals(recovered.path("events"), replay.path("events"));
        String id = requested.path("id").asString();
        http.perform(get("/api/workspace/cases/" + id + "/export").with(user(owner).roles("COORDINATOR")))
            .andExpect(status().isOk()).andExpect(header().string("Content-Disposition", "attachment; filename=\"timbre-case-" + id + ".json\""))
            .andExpect(jsonPath("$.booking.amountOre").value(54_000));
    }

    @Test void crossAccountReadsExportsAndActionsReturnTheSameNotFound() throws Exception {
        JsonNode c = create();
        String path = "/api/workspace/cases/" + c.path("id").asString();
        for (String route : new String[] {path, path + "/export"}) {
            http.perform(get(route).with(user("other-staff").roles("COORDINATOR")))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("case_not_found"));
        }
        http.perform(post(path + "/actions").with(user("other-staff").roles("COORDINATOR")).with(csrf())
            .contentType("application/json").content("{\"revision\":1,\"type\":\"cancel\",\"reason\":\"forged\"}"))
            .andExpect(status().isNotFound());
    }

    @Test void sessionDraftCannotBeReusedFromAnotherSession() throws Exception {
        var session = new MockHttpSession();
        JsonNode draft = body(http.perform(post("/api/draft").session(session).with(user(owner).roles("COORDINATOR")).with(csrf())
            .contentType("application/json").content("{\"text\":\"4 musicians at 10:00, step-free access\"}"))
            .andExpect(status().isOk()).andReturn());
        Map<String,Object> payload = request();
        payload.put("draftId", draft.path("id").asString());
        http.perform(post("/api/workspace/cases").with(user(owner).roles("COORDINATOR")).with(csrf())
            .contentType("application/json").content(json.writeValueAsString(payload)))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("draft_changed"));
        http.perform(post("/api/workspace/cases").session(session).with(user(owner).roles("COORDINATOR")).with(csrf())
            .contentType("application/json").content(json.writeValueAsString(payload)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.source").value("manual"));
    }

    @Test void changingTheOriginalMessageCannotKeepAiProvenance() throws Exception {
        var session = new MockHttpSession();
        String original = "4 musicians at 10:00, step-free access";
        UUID draftId = UUID.randomUUID();
        // A trusted server-side grounded draft fixture; inference itself has separate client tests.
        var candidate = new DraftService.Candidate(true, 4, true, "10:00", "4 musicians", "10:00", "step-free access");
        session.setAttribute("intake.draft", new IntakeController.Ticket(draftId, "grounded", candidate));
        session.setAttribute(IntakeController.CURRENT_TEXT, original);
        session.setAttribute(IntakeController.CURRENT_OWNER, owner);
        Map<String,Object> payload = request();
        payload.put("draftId", draftId.toString());
        payload.put("message", original);
        http.perform(post("/api/workspace/cases").session(session).with(user(owner).roles("COORDINATOR")).with(csrf())
            .contentType("application/json").content(json.writeValueAsString(payload)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.source").value("spring-ai"));
        payload.put("requestId", UUID.randomUUID().toString());
        payload.put("message", "Different message entered after the model was called.");
        http.perform(post("/api/workspace/cases").session(session).with(user(owner).roles("COORDINATOR")).with(csrf())
            .contentType("application/json").content(json.writeValueAsString(payload)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.source").value("manual"));
        http.perform(post("/api/workspace/cases").session(session).with(user("other-owner").roles("COORDINATOR")).with(csrf())
            .contentType("application/json").content(json.writeValueAsString(payload)))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("draft_changed"));
    }
}
