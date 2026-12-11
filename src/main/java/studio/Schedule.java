package studio;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Single-studio, in-memory aggregate. Each operation checks and writes under the same lock. */
final class Schedule {
    enum Role { COORDINATOR, APPROVER }

    record Actor(String id, Set<Role> roles) {
        Actor {
            if (id == null || id.isBlank()) throw new IllegalArgumentException("Actor ID required");
            roles = Set.copyOf(roles);
        }

        void require(Role role) {
            if (!roles.contains(role)) throw new Denied("Role required: " + role);
        }
    }

    record Slot(String room, LocalDateTime start, LocalDateTime end) {
        Slot {
            if (room == null || room.isBlank()) throw new IllegalArgumentException("Room required");
            Objects.requireNonNull(start);
            Objects.requireNonNull(end);
            if (!start.isBefore(end)) throw new IllegalArgumentException("End must follow start");
        }

        Duration duration() {
            return Duration.between(start, end);
        }

        boolean overlaps(Slot other) {
            return room.equals(other.room) && start.isBefore(other.end) && other.start.isBefore(end);
        }
    }

    record Booking(String id, Slot slot, long revision) {
        Booking {
            if (id == null || id.isBlank()) throw new IllegalArgumentException("Booking ID required");
            Objects.requireNonNull(slot);
            if (revision < 0) throw new IllegalArgumentException("Invalid revision");
        }
    }

    private record Move(String bookingId, long revision, Slot destination, String proposer, String replacement) {}

    static final class Denied extends RuntimeException {
        Denied(String message) { super(message); }
    }

    static final class Conflict extends RuntimeException {
        Conflict(String message) { super(message); }
    }

    private final Map<String, Booking> bookings = new HashMap<>();
    private final Map<UUID, Move> pending = new HashMap<>();
    private final Set<String> rooms;

    Schedule(Set<String> rooms, Collection<Booking> initial) {
        this.rooms = Set.copyOf(rooms);
        for (Booking booking : initial) {
            if (bookings.containsKey(booking.id())) throw new IllegalArgumentException("Duplicate booking ID");
            requireFree(booking.id(), booking.slot());
            bookings.put(booking.id(), booking);
        }
    }

    synchronized Map<String, Booking> snapshot() {
        return Map.copyOf(bookings);
    }

    synchronized UUID propose(Actor actor, String bookingId, long revision, Slot destination) {
        return propose(actor, bookingId, revision, destination, null);
    }

    synchronized UUID proposePair(Actor actor, String bookingId, long revision,
                                  Slot destination, String incomingId) {
        if (incomingId == null || incomingId.isBlank()) throw new IllegalArgumentException("Incoming booking required");
        return propose(actor, bookingId, revision, destination, incomingId);
    }

    private UUID propose(Actor actor, String bookingId, long revision, Slot destination, String incomingId) {
        actor.require(Role.COORDINATOR);
        Booking current = requireRevision(bookingId, revision);
        if (destination.equals(current.slot())) throw new IllegalArgumentException("Move must change the slot");
        if (!current.slot().duration().equals(destination.duration())) {
            throw new IllegalArgumentException("Move must preserve booking duration");
        }
        requireFree(bookingId, destination);
        if (incomingId != null) checkReplacement(current, destination, incomingId);
        UUID id = UUID.randomUUID();
        pending.put(id, new Move(bookingId, revision, destination, actor.id(), incomingId));
        return id;
    }

    synchronized Booking approve(Actor actor, UUID proposalId) {
        actor.require(Role.APPROVER);
        Move move = pending.get(proposalId);
        if (move == null) throw new Conflict("Proposal is unknown or already applied");
        if (move.proposer().equals(actor.id())) throw new Denied("A different person must approve");
        Booking current = requireRevision(move.bookingId(), move.revision());
        requireFree(current.id(), move.destination());
        Booking updated = new Booking(current.id(), move.destination(), Math.incrementExact(current.revision()));
        // Validate both effects before either becomes visible. The original booking
        // must still own the slot and the incoming party must still be unbooked.
        if (move.replacement() != null) {
            checkReplacement(current, move.destination(), move.replacement());
            Booking incoming = new Booking(move.replacement(), current.slot(), 0);
            bookings.put(incoming.id(), incoming);
        }
        bookings.put(updated.id(), updated);
        pending.remove(proposalId);
        return updated;
    }

    private void checkReplacement(Booking current, Slot destination, String incomingId) {
        if (bookings.containsKey(incomingId)) throw new Conflict("Incoming booking already exists");
        if (current.slot().overlaps(destination)) throw new Conflict("Move would overlap the incoming session");
    }

    private Booking requireRevision(String id, long revision) {
        Booking booking = bookings.get(id);
        if (booking == null || booking.revision() != revision) throw new Conflict("Booking is missing or stale");
        return booking;
    }

    private void requireFree(String id, Slot destination) {
        if (!rooms.contains(destination.room())) throw new IllegalArgumentException("Unknown room");
        for (Booking booking : bookings.values()) {
            if (!booking.id().equals(id) && booking.slot().overlaps(destination)) {
                throw new Conflict("Destination overlaps another booking");
            }
        }
    }
}
