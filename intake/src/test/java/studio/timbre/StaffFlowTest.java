package studio.timbre;

import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"TIMBRE_PASSWORD=only-in-test-context", "timbre.ollama.enabled=false"})
class StaffFlowTest {
    @Autowired WebApplicationContext context;
    MockMvc http;

    @BeforeEach void setup() {
        http = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test void formLoginSessionAndLogout() throws Exception {
        http.perform(get("/")).andExpect(status().is3xxRedirection());
        http.perform(get("/login?logout")).andExpect(status().isOk());
        http.perform(get("/desk/index.html")).andExpect(status().is3xxRedirection());
        http.perform(get("/api/session")).andExpect(status().isUnauthorized());
        http.perform(get("/api/session").with(user("viewer").roles("VIEWER"))).andExpect(status().isForbidden());
        var result = http.perform(formLogin().user("coordinator").password("only-in-test-context"))
            .andExpect(authenticated().withUsername("coordinator")).andReturn();
        var session = (MockHttpSession) result.getRequest().getSession(false);
        http.perform(get("/api/session").session(session)).andExpect(status().isOk())
            .andExpect(jsonPath("$.csrf").isNotEmpty()).andExpect(jsonPath("$.modelEnabled").value(false));
        http.perform(post("/api/draft").session(session).contentType("application/json").content("{}"))
            .andExpect(status().isForbidden());
        http.perform(post("/logout").session(session).with(csrf())).andExpect(unauthenticated());
        assertTrue(session.isInvalid());
    }

    @Test void manuallyReviewedExportIsBoundToTheLatestSessionDraft() throws Exception {
        var session = new MockHttpSession();
        var staff = user("coordinator").roles("COORDINATOR");
        var result = http.perform(post("/api/draft").session(session).with(staff).with(csrf())
            .contentType("application/json").content("{\"text\":\"Vi er 4 musikere ved døra\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("disabled")).andReturn();
        String id = JsonMapper.builder().build().readTree(result.getResponse().getContentAsString()).path("id").asString();
        String reviewed = """
            {"id":"%s","people":4,"stepFree":true,"start":"10:00","reviewed":true}
            """.formatted(id);
        var response = http.perform(post("/api/export").session(session).with(staff).with(csrf())
            .contentType("application/json").content(reviewed)).andExpect(status().isOk()).andReturn();
        var mapper = JsonMapper.builder().build();
        assertEquals(mapper.readTree("""
            {"schema":"timbre.intake.v1","people":4,"stepFree":true,"start":"10:00","source":"manual"}
            """), mapper.readTree(response.getResponse().getContentAsString()));
        http.perform(post("/api/export").with(staff).with(csrf()).contentType("application/json").content(reviewed))
            .andExpect(status().isConflict());
        for (String invalid : new String[] { reviewed.replace("4,", "9,"),
                reviewed.replace("10:00", "14:00"), reviewed.replace("true}", "false}"),
                reviewed.replace("true}", "true,\"price\":1}") }) {
            http.perform(post("/api/export").session(session).with(staff).with(csrf())
                .contentType("application/json").content(invalid)).andExpect(status().isBadRequest());
        }
        http.perform(post("/api/draft").session(session).with(staff).with(csrf())
            .contentType("application/json").content("{\"text\":\"Another rehearsal\"}")).andExpect(status().isOk());
        http.perform(post("/api/export").session(session).with(staff).with(csrf())
            .contentType("application/json").content(reviewed)).andExpect(status().isConflict());
    }

    @Test void observabilityIsAuthenticatedAndBoundToTheCurrentSession() throws Exception {
        http.perform(get("/api/observability")).andExpect(status().isUnauthorized());
        http.perform(get("/api/observability").with(user("viewer").roles("VIEWER"))).andExpect(status().isForbidden());
        var session = new MockHttpSession();
        var staff = user("coordinator").roles("COORDINATOR");
        var result = http.perform(post("/api/draft").session(session).with(staff).with(csrf())
            .contentType("application/json").content("{\"text\":\"synthetic-only-mark\"}"))
            .andExpect(status().isOk()).andReturn();
        var id = JsonMapper.builder().build().readTree(result.getResponse().getContentAsString()).path("id").asString();
        var stats = http.perform(get("/api/observability").session(session).with(staff))
            .andExpect(status().isOk()).andExpect(jsonPath("$.disabled").value(1))
            .andExpect(jsonPath("$.modelCalls").value(0)).andExpect(jsonPath("$.traces[0].id").value(id))
            .andReturn().getResponse().getContentAsString();
        assertFalse(stats.contains("synthetic-only-mark"));
        assertFalse(stats.contains("coordinator"));
        http.perform(get("/api/observability").session(new MockHttpSession()).with(staff))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
        http.perform(get("/api/observability").session(session).with(user("other").roles("COORDINATOR")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
    }

    @Test void staffCorrectionChangesProvenance() {
        var ctl = new IntakeController(new DraftService(Optional.of(new DraftService.Agents("fixture",
            text -> DraftServiceTest.ANSWER, text -> DraftServiceTest.ANSWER))));
        var session = new MockHttpSession();
        var ticket = ctl.draft(() -> "coordinator", new IntakeController.Message(DraftServiceTest.REQUEST), session);
        var same = new IntakeController.Review(ticket.id(), 4, true, "10:00", true);
        var corrected = new IntakeController.Review(ticket.id(), 5, true, "10:00", true);
        assertEquals("spring-ai", ctl.export(() -> "coordinator", same, session).getBody().source());
        assertEquals("manual", ctl.export(() -> "coordinator", corrected, session).getBody().source());
    }
}

