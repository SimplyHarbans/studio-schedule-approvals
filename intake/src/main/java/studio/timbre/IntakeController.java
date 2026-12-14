package studio.timbre;

import jakarta.servlet.http.HttpSession;
import java.util.UUID;
import java.security.Principal;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** The only write is a session draft. Export is a portable input to the desk, never a booking. */
@RestController
@RequestMapping("/api")
class IntakeController {
    record Session(String staff, String csrf, boolean modelEnabled) {}
    record Message(String text) {}
    record Ticket(UUID id, String status, DraftService.Candidate candidate) {}
    record Review(UUID id, Integer people, Boolean stepFree, String start, Boolean reviewed) {}
    record Brief(String schema, int people, boolean stepFree, String start, String source) {}
    private static final String CURRENT = "intake.draft";
    record BoundDraft(Ticket ticket, String text, String owner) {}

    // Claim the session before doing slow inference. An earlier reply must never
    // supersede a newer request from a second tab.
    private static final class Pending {}

    private final DraftService service;

    IntakeController(DraftService service) {
        this.service = service;
    }

    @GetMapping("/session")
    Session session(Principal who, CsrfToken token) {
        return new Session(who.getName(), token.getToken(), service.enabled());
    }

    @GetMapping("/observability")
    DraftTelemetry.Snapshot observability(Principal who, HttpSession session) {
        return DraftTelemetry.forSession(session, who.getName()).snapshot(service.model(), service.enabled());
    }

    @PostMapping("/draft")
    Ticket draft(Principal who, @RequestBody Message request, HttpSession session) {
        if (request.text() == null || request.text().isBlank() || request.text().length() > 500)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        var attempt = new Pending();
        synchronized (session) {
            session.setAttribute(CURRENT, attempt);
        }
        var suggestion = service.suggest(request.text());
        var ticket = new Ticket(suggestion.trace().id(), suggestion.status(), suggestion.candidate());
        synchronized (session) {
            DraftTelemetry.forSession(session, who.getName()).record(suggestion.trace());
            if (session.getAttribute(CURRENT) != attempt)
                throw new ResponseStatusException(HttpStatus.CONFLICT);
            session.setAttribute(CURRENT, new BoundDraft(ticket, request.text(), who.getName()));
        }
        return ticket;
    }

    @PostMapping("/export")
    ResponseEntity<Brief> export(Principal who, @RequestBody Review review, HttpSession session) {
        if (!(session.getAttribute(CURRENT) instanceof BoundDraft draft) || !draft.ticket().id().equals(review.id())
            || !who.getName().equals(draft.owner()))
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        if (!Boolean.TRUE.equals(review.reviewed()) ||
                !DraftService.valid(review.people(), review.stepFree(), review.start()))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        var suggestion = draft.ticket().candidate();
        boolean unchanged = suggestion != null && review.people().equals(suggestion.people()) &&
                review.stepFree().equals(suggestion.stepFree()) && review.start().equals(suggestion.start());
        var brief = new Brief("timbre.intake.v1", review.people(), review.stepFree(),
            review.start(), unchanged ? "spring-ai" : "manual");
        return ResponseEntity.ok().header("Content-Disposition", "attachment; filename=\"timbre-intake.json\"")
            .body(brief);
    }
}

