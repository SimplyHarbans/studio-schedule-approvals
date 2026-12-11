package studio;

import static org.junit.jupiter.api.Assertions.*;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

class ScheduleTest {
    static final Schedule.Actor COORDINATOR = new Schedule.Actor("subject-a", Set.of(Schedule.Role.COORDINATOR));
    static final Schedule.Actor APPROVER = new Schedule.Actor("subject-b", Set.of(Schedule.Role.APPROVER));
    static final Schedule.Actor DUAL = new Schedule.Actor("subject-c", Set.of(Schedule.Role.COORDINATOR, Schedule.Role.APPROVER));
    static final Schedule.Slot TARGET = slot("Live", 16, 18);

    static Schedule.Slot slot(String room, int start, int end) {
        return new Schedule.Slot(room, LocalDateTime.of(2031, 3, 14, start, 0),
                LocalDateTime.of(2031, 3, 14, end, 0));
    }

    static Schedule fixture() {
        return new Schedule(Set.of("Live", "Isolation"), List.of(
                new Schedule.Booking("ridge", slot("Live", 14, 16), 0),
                new Schedule.Booking("glass", slot("Isolation", 14, 16), 0)));
    }

    private final Schedule schedule = fixture();

    @Test
    void sameIncomingSessionCannotBeAllocatedTwice() {
        var first = schedule.proposePair(COORDINATOR, "ridge", 0, TARGET, "guest");
        var second = schedule.proposePair(COORDINATOR, "glass", 0, slot("Isolation", 16, 18), "guest");
        schedule.approve(APPROVER, first);
        var after = schedule.snapshot();
        assertThrows(Schedule.Conflict.class, () -> schedule.approve(APPROVER, second));
        assertEquals(after, schedule.snapshot());
        assertEquals(3, after.size());
    }

    @Test
    void overlapOrChangedDestinationLeavesBothSidesUntouched() {
        assertThrows(Schedule.Conflict.class, () ->
                schedule.proposePair(COORDINATOR, "ridge", 0, slot("Live", 15, 17), "guest"));
        var pair = schedule.proposePair(COORDINATOR, "ridge", 0, TARGET, "guest");
        var move = schedule.propose(COORDINATOR, "glass", 0, TARGET);
        schedule.approve(APPROVER, move);
        var after = schedule.snapshot();
        assertThrows(Schedule.Conflict.class, () -> schedule.approve(APPROVER, pair));
        assertEquals(after, schedule.snapshot());
        assertFalse(schedule.snapshot().containsKey("guest"));
    }

    @Test
    void proposesWithoutWritingThenAppliesExactlyOnce() {
        var before = schedule.snapshot();
        UUID id = schedule.propose(COORDINATOR, "ridge", 0, TARGET);
        assertEquals(before, schedule.snapshot());
        var applied = schedule.approve(APPROVER, id);
        assertEquals(new Schedule.Booking("ridge", TARGET, 1), applied);
        assertEquals(applied, schedule.snapshot().get("ridge"));
        assertEquals(before.get("glass"), schedule.snapshot().get("glass"));
        assertThrows(Schedule.Conflict.class, () -> schedule.approve(APPROVER, id));
    }

    @Test
    void wrongRolesCannotProposeOrApprove() {
        var before = schedule.snapshot();
        assertThrows(Schedule.Denied.class, () -> schedule.propose(APPROVER, "ridge", 0, TARGET));
        UUID id = schedule.propose(COORDINATOR, "ridge", 0, TARGET);
        assertThrows(Schedule.Denied.class, () -> schedule.approve(COORDINATOR, id));
        assertEquals(before, schedule.snapshot());
        assertEquals(TARGET, schedule.approve(APPROVER, id).slot());
    }

    @Test
    void dualRoleCannotApproveItsOwnRequestEvenWithDifferentAuthorities() {
        var before = schedule.snapshot();
        UUID id = schedule.propose(DUAL, "ridge", 0, TARGET);
        var sameSubject = new Schedule.Actor(DUAL.id(), Set.of(Schedule.Role.APPROVER));
        assertThrows(Schedule.Denied.class, () -> schedule.approve(sameSubject, id));
        assertEquals(before, schedule.snapshot());
        assertEquals(TARGET, schedule.approve(APPROVER, id).slot());
    }

    @Test
    void rejectsUnknownOrStaleBookingsAndUnknownProposals() {
        assertThrows(Schedule.Conflict.class, () -> schedule.propose(COORDINATOR, "missing", 0, TARGET));
        assertThrows(Schedule.Conflict.class, () -> schedule.propose(COORDINATOR, "ridge", 1, TARGET));
        assertThrows(Schedule.Conflict.class, () -> schedule.approve(APPROVER, UUID.randomUUID()));
    }

    @Test
    void rejectsInvalidSlotUnknownRoomNoOpAndKnownConflict() {
        var before = schedule.snapshot();
        assertThrows(IllegalArgumentException.class, () -> slot("Live", 16, 16));
        assertThrows(IllegalArgumentException.class, () -> slot("Live", 18, 16));
        assertThrows(IllegalArgumentException.class, () -> schedule.propose(COORDINATOR, "ridge", 0, slot("Unknown", 16, 18)));
        assertThrows(IllegalArgumentException.class, () -> schedule.propose(COORDINATOR, "ridge", 0, before.get("ridge").slot()));
        assertThrows(IllegalArgumentException.class, () -> schedule.propose(COORDINATOR, "ridge", 0, slot("Live", 16, 17)));
        assertThrows(Schedule.Conflict.class, () -> schedule.propose(COORDINATOR, "ridge", 0, slot("Isolation", 15, 17)));
        assertEquals(before, schedule.snapshot());
    }

    @Test
    void rechecksBookingRevisionEvenIfTheOtherTargetIsFree() {
        var first = schedule.propose(COORDINATOR, "ridge", 0, TARGET);
        var stale = schedule.propose(COORDINATOR, "ridge", 0, slot("Live", 18, 20));
        schedule.approve(APPROVER, first);
        var before = schedule.snapshot();
        assertThrows(Schedule.Conflict.class, () -> schedule.approve(APPROVER, stale));
        assertEquals(before, schedule.snapshot());
    }

    @Test
    void rechecksDestinationAfterAnotherBookingMoves() {
        var first = schedule.propose(COORDINATOR, "glass", 0, TARGET);
        var blocked = schedule.propose(COORDINATOR, "ridge", 0, TARGET);
        schedule.approve(APPROVER, first);
        var before = schedule.snapshot();
        assertThrows(Schedule.Conflict.class, () -> schedule.approve(APPROVER, blocked));
        assertEquals(before, schedule.snapshot());
    }

    @Test
    void competingApprovalsProduceExactlyOneMove() throws Exception {
        UUID first = schedule.propose(COORDINATOR, "glass", 0, TARGET);
        UUID second = schedule.propose(COORDINATOR, "ridge", 0, TARGET);
        var executor = Executors.newFixedThreadPool(2);
        try {
            var results = executor.invokeAll(List.of(approval(first), approval(second)), 5, TimeUnit.SECONDS);
            int applied = 0;
            for (var result : results) {
                if (result.get()) applied++;
            }
            assertEquals(1, applied);
            assertEquals(1, schedule.snapshot().values().stream().filter(booking -> booking.slot().equals(TARGET)).count());
        } finally {
            executor.shutdownNow();
        }
    }

    private Callable<Boolean> approval(UUID id) {
        return () -> {
            try {
                schedule.approve(APPROVER, id);
                return true;
            } catch (Schedule.Conflict conflict) {
                return false;
            }
        };
    }
}
