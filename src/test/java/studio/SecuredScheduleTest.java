package studio;

import static org.junit.jupiter.api.Assertions.*;
import static studio.ScheduleTest.TARGET;

import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.authentication.RememberMeAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;

class SecuredScheduleTest {
    private final Schedule schedule = ScheduleTest.fixture();
    private final SecuredSchedule gateway = new SecuredSchedule(schedule);

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void rejectsMissingUnauthenticatedAnonymousAndRememberMeIdentities() {
        var authorities = AuthorityUtils.createAuthorityList("ROLE_COORDINATOR");
        assertThrows(AuthenticationCredentialsNotFoundException.class, () -> gateway.propose("ridge", 0, TARGET));
        for (Authentication auth : List.of(
                UsernamePasswordAuthenticationToken.unauthenticated("subject-a", null),
                new AnonymousAuthenticationToken("test-token-type", "subject-a", authorities),
                new RememberMeAuthenticationToken("test-token-type", "subject-a", authorities))) {
            SecurityContextHolder.getContext().setAuthentication(auth);
            assertThrows(AuthenticationCredentialsNotFoundException.class, () -> gateway.propose("ridge", 0, TARGET));
        }
    }

    @Test
    void mapsOnlyExactRolesAndDerivesProposerAndApproverFromContext() {
        var before = schedule.snapshot();
        authenticate("subject-a", "COORDINATOR", "ROLE_ADMIN");
        assertThrows(AccessDeniedException.class, () -> gateway.propose("ridge", 0, TARGET));
        authenticate("subject-a", "ROLE_COORDINATOR", "ROLE_APPROVER");
        var proposal = gateway.propose("ridge", 0, TARGET);
        assertThrows(AccessDeniedException.class, () -> gateway.approve(proposal));
        authenticate("subject-b", "ROLE_COORDINATOR");
        assertThrows(AccessDeniedException.class, () -> gateway.approve(proposal));
        assertEquals(before, schedule.snapshot());
        authenticate("subject-b", "ROLE_APPROVER");
        assertEquals(TARGET, gateway.approve(proposal).slot());
    }

    @Test
    void coordinatorCanSubmitBothEffectsButCannotApproveThem() {
        authenticate("coordinator", "ROLE_COORDINATOR", "ROLE_APPROVER");
        var id = gateway.proposePair("ridge", 0, TARGET, "guest");
        var unchanged = schedule.snapshot();
        assertThrows(AccessDeniedException.class, () -> gateway.approve(id));
        assertEquals(unchanged, schedule.snapshot());
        authenticate("supervisor", "ROLE_APPROVER");
        gateway.approve(id);
        assertEquals(TARGET, schedule.snapshot().get("ridge").slot());
        assertEquals(unchanged.get("ridge").slot(), schedule.snapshot().get("guest").slot());
        assertThrows(Schedule.Conflict.class, () -> gateway.approve(id));
    }

    @Test
    void rejectsBlankSubject() {
        authenticate(" ", "ROLE_COORDINATOR");
        assertThrows(AuthenticationCredentialsNotFoundException.class, () -> gateway.propose("ridge", 0, TARGET));
    }

    private void authenticate(String subject, String... authorities) {
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(subject, null, AuthorityUtils.createAuthorityList(authorities)));
    }
}
