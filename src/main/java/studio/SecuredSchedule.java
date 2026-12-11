package studio;

import java.util.EnumSet;
import java.util.UUID;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.authentication.AuthenticationTrustResolverImpl;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

/** Entry point for trusted, already-authenticated Spring Security callers. */
final class SecuredSchedule {
    private final Schedule schedule;
    private final AuthenticationTrustResolverImpl trust = new AuthenticationTrustResolverImpl();

    SecuredSchedule(Schedule schedule) {
        this.schedule = schedule;
    }

    UUID propose(String bookingId, long revision, Schedule.Slot destination) {
        try {
            return schedule.propose(actor(), bookingId, revision, destination);
        } catch (Schedule.Denied denied) {
            throw new AccessDeniedException(denied.getMessage(), denied);
        }
    }

    UUID proposePair(String bookingId, long revision, Schedule.Slot destination, String incomingId) {
        try {
            return schedule.proposePair(actor(), bookingId, revision, destination, incomingId);
        } catch (Schedule.Denied denied) {
            throw new AccessDeniedException(denied.getMessage(), denied);
        }
    }

    Schedule.Booking approve(UUID proposalId) {
        try {
            return schedule.approve(actor(), proposalId);
        } catch (Schedule.Denied denied) {
            throw new AccessDeniedException(denied.getMessage(), denied);
        }
    }

    private Schedule.Actor actor() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated() || trust.isAnonymous(authentication)
                || trust.isRememberMe(authentication)) {
            throw new AuthenticationCredentialsNotFoundException("Full authentication required");
        }
        String id = authentication.getName();
        if (id == null || id.isBlank()) {
            throw new AuthenticationCredentialsNotFoundException("Stable subject ID required");
        }
        var roles = EnumSet.noneOf(Schedule.Role.class);
        for (GrantedAuthority authority : authentication.getAuthorities()) {
            if ("ROLE_COORDINATOR".equals(authority.getAuthority())) roles.add(Schedule.Role.COORDINATOR);
            if ("ROLE_APPROVER".equals(authority.getAuthority())) roles.add(Schedule.Role.APPROVER);
        }
        return new Schedule.Actor(id, roles);
    }
}
