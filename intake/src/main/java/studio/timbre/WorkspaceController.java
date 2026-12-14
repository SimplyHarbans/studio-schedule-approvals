package studio.timbre;

import jakarta.servlet.http.HttpSession;
import java.net.URI;
import java.security.Principal;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
final class WorkspaceController {
    private final WorkspaceService workspace;

    WorkspaceController(WorkspaceService workspace) {
        this.workspace = workspace;
    }

    @GetMapping({"/workspace", "/workspace/"})
    ResponseEntity<Void> page() {
        return ResponseEntity.status(302).location(URI.create("/workspace/index.html")).build();
    }

    @GetMapping({"/api/workspace", "/api/workspace/cases"})
    WorkspaceService.View list(Principal staff) {
        return workspace.workspace(staff.getName());
    }

    @PostMapping("/api/workspace/cases")
    WorkspaceCase create(Principal staff, @RequestBody WorkspaceService.Create request, HttpSession session) {
        String source = "manual";
        if (request.draftId() != null) {
            if (!(session.getAttribute("intake.draft") instanceof IntakeController.Ticket ticket)
                || !ticket.id().equals(request.draftId())
                || !staff.getName().equals(session.getAttribute(IntakeController.CURRENT_OWNER)))
                throw WorkspaceError.conflict("draft_changed", "This AI draft has expired or been replaced. Prepare a new draft, or review the details manually.");
            var candidate = ticket.candidate();
            if (request.message() != null && request.message().equals(session.getAttribute(IntakeController.CURRENT_TEXT))
                && candidate != null && candidate.people().equals(request.people())
                && candidate.stepFree().equals(request.stepFree()) && candidate.start().equals(request.start()))
                source = "spring-ai";
        }
        return workspace.create(staff.getName(), request, source);
    }

    @GetMapping("/api/workspace/cases/{id}")
    WorkspaceCase get(Principal staff, @PathVariable String id) {
        return workspace.get(staff.getName(), id);
    }

    @PostMapping("/api/workspace/cases/{id}/actions")
    ResponseEntity<?> action(Principal staff, @PathVariable String id, @RequestBody WorkspaceService.Action request) {
        WorkspaceCase result = workspace.action(staff.getName(), id, request);
        if ("book".equals(request.type()) && Boolean.TRUE.equals(request.loseReply()) && !result.replayed) {
            // The transaction has already returned successfully. This response simulates the lost reply.
            // It cannot roll back the reservation and never instructs a new operation ID.
            return ResponseEntity.status(503).body(new WorkspaceAdvice.Error("reply_interrupted",
                "The confirmation reply was interrupted. Recover this case or retry the same operation before creating any new booking."));
        }
        return ResponseEntity.ok(result);
    }

    @GetMapping("/api/workspace/cases/{id}/export")
    ResponseEntity<WorkspaceCase> export(Principal staff, @PathVariable String id) {
        WorkspaceCase result = workspace.get(staff.getName(), id);
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION,
            "attachment; filename=\"timbre-case-" + result.id + ".json\"").body(result);
    }
}
