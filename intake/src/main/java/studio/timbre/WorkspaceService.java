package studio.timbre;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;
import static studio.timbre.WorkspaceCase.*;

/**
 * Single-process studio pilot with durable SQL state. A database row lock serializes
 * changes to one staff workspace. Other staff identities have independent calendars.
 * Every accepted action, reservation and its case history share one transaction.
 */
@Service
final class WorkspaceService {
    record Create(String title, String musician, String message, String date, String start,
                  Integer durationMinutes, Integer people, Boolean stepFree, Boolean reviewed,
                  UUID draftId, String requestId) {}
    record Action(Long revision, String type, String roomId, String quoteId, String acceptedBy,
                  String operationId, Boolean loseReply, Long registerOre, Long invoiceOre, String reason) {}
    record Metrics(long total, long active, long awaitingApproval, long booked, long onHold,
                   long closed, long approvedOre) {}
    record View(List<WorkspaceCase> cases, Metrics metrics, List<Room> rooms, String mode, String currency) {}
    private record Catalog(String id, String name, int capacity, boolean stepFree, long hourlyOre) {}
    private static final List<Catalog> CATALOG = List.of(
        new Catalog("alder", "Alder", 3, false, 12_000),
        new Catalog("birch", "Birch", 6, true, 16_500),
        new Catalog("cedar", "Cedar", 8, true, 27_000));
    private final JdbcTemplate sql;
    private final TransactionTemplate transaction;
    private final ObjectMapper json;

    WorkspaceService(JdbcTemplate sql, PlatformTransactionManager manager, ObjectMapper json) {
        this.sql = sql;
        this.transaction = new TransactionTemplate(manager);
        this.transaction.setTimeout(15);
        this.json = json;
    }

    View workspace(String owner) {
        prepare(owner);
        return locked(owner, () -> {
            var cases = sql.query("SELECT state_json FROM desk_case WHERE owner_key=? ORDER BY updated_at DESC, id",
                (rs, row) -> decode(rs.getString(1)), owner);
            cases.forEach(c -> decorate(owner, c));
            long active = cases.stream().filter(c -> !terminal(c)).count();
            long waiting = cases.stream().filter(c -> "QUOTED".equals(c.status)).count();
            long booked = cases.stream().filter(c -> c.booking != null).count();
            long held = cases.stream().filter(c -> "BILLING_HOLD".equals(c.status)).count();
            long closed = cases.stream().filter(c -> "CLOSED".equals(c.status)).count();
            long total = cases.stream().filter(c -> c.booking != null).mapToLong(c -> c.booking.amountOre()).sum();
            var rooms = CATALOG.stream().map(r -> new Room(r.id, r.name, r.capacity, r.stepFree,
                r.hourlyOre, r.hourlyOre * 2, true, true)).toList();
            return new View(cases, new Metrics(cases.size(), active, waiting, booked, held, closed, total),
                rooms, "server", "NOK");
        });
    }

    WorkspaceCase get(String owner, String id) {
        validateId(id, "case ID");
        return decorate(owner, read(owner, id));
    }

    WorkspaceCase create(String owner, Create request, String source) {
        validate(request);
        String requestKey = request.requestId == null ? UUID.randomUUID().toString()
            : validateId(request.requestId, "request ID");
        String fingerprint = fingerprint(request);
        prepare(owner);
        return locked(owner, () -> {
            var existing = sql.query("SELECT id, request_hash FROM desk_case WHERE owner_key=? AND request_key=?",
                (rs, row) -> new String[] {rs.getString(1), rs.getString(2)}, owner, requestKey);
            if (!existing.isEmpty()) {
                if (!fingerprint.equals(existing.getFirst()[1]))
                    throw WorkspaceError.conflict("request_reused", "This request ID belongs to different details. Reload the original request or create a new one.");
                return decorate(owner, read(owner, existing.getFirst()[0]));
            }
            WorkspaceCase c = new WorkspaceCase();
            c.id = UUID.randomUUID().toString();
            c.revision = 1;
            c.status = "REQUESTED";
            c.title = request.title.trim();
            c.musician = request.musician.trim();
            c.message = request.message.trim();
            c.date = request.date;
            c.start = request.start;
            c.durationMinutes = request.durationMinutes;
            c.people = request.people;
            c.stepFree = request.stepFree;
            c.source = "spring-ai".equals(source) ? "spring-ai" : "manual";
            c.createdAt = c.updatedAt = Instant.now().toString();
            event(c, owner, "request_created", "Staff reviewed the rehearsal request. Intake source: " + c.source + ".");
            sql.update("INSERT INTO desk_case(id, owner_key, request_key, request_hash, revision, updated_at, state_json) VALUES(?,?,?,?,?,?,?)",
                c.id, owner, requestKey, fingerprint, c.revision, c.updatedAt, json.writeValueAsString(c));
            return decorate(owner, c);
        });
    }

    WorkspaceCase action(String owner, String id, Action request) {
        validateId(id, "case ID");
        if (request == null || request.type == null || request.revision == null || request.revision < 1)
            throw WorkspaceError.bad("Include the action and the current case revision.");
        prepare(owner);
        return locked(owner, () -> {
            WorkspaceCase c = read(owner, id);
            // A known operation can be recovered before the revision check. Its intent must still match.
            if ("book".equals(request.type) && c.booking != null) {
                validateId(request.operationId, "operation ID");
                if (c.booking.operationId().equals(request.operationId) && c.booking.quoteId().equals(request.quoteId)) {
                    c.replayed = true;
                    return decorate(owner, c);
                }
                throw WorkspaceError.conflict("already_booked", "This case is already booked. Open its saved confirmation.");
            }
            if (c.revision != request.revision)
                throw WorkspaceError.conflict("stale_revision", "This case changed in another window. Reload it before deciding.");
            if (terminal(c)) throw WorkspaceError.conflict("case_finished", "This case is finished. Its history is read-only.");
            switch (request.type) {
                case "quote" -> quote(owner, c, request.roomId);
                case "approve" -> approve(owner, c, request);
                case "book" -> book(owner, c, request);
                case "reconcile" -> reconcile(owner, c, request.registerOre, request.invoiceOre);
                case "correct" -> correct(owner, c);
                case "close" -> close(owner, c);
                case "cancel" -> cancel(owner, c, request.reason);
                case "simulate-conflict" -> conflict(owner, c);
                default -> throw WorkspaceError.bad("Choose a supported workspace action.");
            }
            c.revision++;
            c.updatedAt = Instant.now().toString();
            c.rooms = List.of();
            int saved = sql.update("UPDATE desk_case SET revision=?, updated_at=?, state_json=? WHERE id=? AND owner_key=? AND revision=?",
                c.revision, c.updatedAt, json.writeValueAsString(c), c.id, owner, request.revision);
            if (saved != 1) throw WorkspaceError.conflict("stale_revision", "The case changed before this action was saved. Reload it.");
            return decorate(owner, c);
        });
    }

    private void quote(String owner, WorkspaceCase c, String roomId) {
        requireUnbooked(c);
        Catalog room = catalog(roomId);
        if (c.people > room.capacity || (c.stepFree && !room.stepFree))
            throw WorkspaceError.bad("That room does not meet the group size and access requirements.");
        if (!available(owner, c, room.id, null))
            throw WorkspaceError.conflict("room_taken", "That room is already reserved for this time. Choose another available room.");
        boolean changed = c.quote != null;
        c.quote = new Quote(UUID.randomUUID().toString(), room.id, room.name,
            room.hourlyOre * c.durationMinutes / 60, c.date, c.start, c.durationMinutes, Instant.now().toString());
        c.approval = null;
        c.status = "QUOTED";
        event(c, owner, changed ? "quote_revised" : "quote_created",
            room.name + " offered for NOK " + money(c.quote.amountOre()) + ". The musician must approve this offer.");
    }

    private void approve(String owner, WorkspaceCase c, Action request) {
        if (!"QUOTED".equals(c.status) || c.quote == null)
            throw WorkspaceError.conflict("offer_required", "Create a current room offer before recording approval.");
        sameQuote(c, request.quoteId);
        text(request.acceptedBy, "Name of the musician approving", 120);
        c.approval = new Approval(c.quote.id(), owner, request.acceptedBy.trim(), Instant.now().toString());
        c.status = "APPROVED";
        event(c, owner, "approval_recorded", "Coordinator recorded approval by " + c.approval.acceptedBy()
            + " for " + c.quote.roomName() + " at NOK " + money(c.quote.amountOre()) + ".");
    }

    private void book(String owner, WorkspaceCase c, Action request) {
        if (!"APPROVED".equals(c.status) || c.approval == null || c.quote == null)
            throw WorkspaceError.conflict("approval_required", "Record the musician's approval of the current offer before booking.");
        sameQuote(c, request.quoteId);
        if (!c.approval.quoteId().equals(c.quote.id()))
            throw WorkspaceError.conflict("approval_expired", "The accepted offer has changed. Ask the musician to approve the new offer.");
        validateId(request.operationId, "operation ID");
        Integer reused = sql.queryForObject("SELECT COUNT(*) FROM desk_reservation WHERE owner_key=? AND operation_key=?", Integer.class,
            owner, request.operationId);
        if (reused != null && reused > 0)
            throw WorkspaceError.conflict("operation_reused", "This operation ID was used by a different booking. Recover that operation or start a new one.");
        if (!available(owner, c, c.quote.roomId(), null))
            throw WorkspaceError.conflict("room_taken", "The room was reserved after the offer. Choose an available room and obtain a new approval.");
        String at = Instant.now().toString();
        String bookingId = reserve(owner, c, request.operationId, c.quote.id(), c.quote.amountOre(), at);
        c.booking = new Booking(bookingId, request.operationId, c.quote.id(), c.quote.roomId(), c.quote.roomName(),
            c.date, c.start, c.durationMinutes, c.quote.amountOre(), at);
        c.billing = new Billing("I-" + bookingId.substring(2), null, null, c.quote.amountOre(), null, "unreviewed");
        c.status = "BOOKED";
        event(c, owner, "booking_committed", bookingId + " reserved " + c.quote.roomName() + " for NOK " + money(c.quote.amountOre()) + ".");
        if (Boolean.TRUE.equals(request.loseReply))
            event(c, owner, "reply_interrupted", "Demonstration of a reply lost after commit. The reservation is saved and can be recovered.");
    }

    private void reconcile(String owner, WorkspaceCase c, Long register, Long invoice) {
        requireBooked(c);
        amount(register);
        amount(invoice);
        long expected = c.booking.amountOre();
        boolean matched = register == expected && invoice == expected;
        c.billing = new Billing(c.billing.invoiceId(), register, invoice, expected, invoice - expected, matched ? "matched" : "hold");
        c.status = matched ? "READY" : "BILLING_HOLD";
        event(c, owner, matched ? "billing_matched" : "billing_held", matched
            ? "Both billing records match the accepted NOK " + money(expected) + " offer."
            : "Invoice held. Register NOK " + money(register) + ", invoice NOK " + money(invoice)
                + ", accepted offer NOK " + money(expected) + ".");
    }

    private void correct(String owner, WorkspaceCase c) {
        requireBooked(c);
        if (!"BILLING_HOLD".equals(c.status))
            throw WorkspaceError.conflict("no_billing_hold", "Compare the billing records before applying a correction.");
        long agreed = c.booking.amountOre();
        c.billing = new Billing(c.billing.invoiceId(), agreed, agreed, agreed, 0L, "matched");
        c.status = "READY";
        event(c, owner, "billing_corrected", "Both synthetic billing records corrected to the accepted NOK " + money(agreed) + " price.");
    }

    private void close(String owner, WorkspaceCase c) {
        requireBooked(c);
        if (!"READY".equals(c.status) || c.billing == null || !"matched".equals(c.billing.decision())
            || !Objects.equals(c.billing.registerOre(), c.booking.amountOre())
            || !Objects.equals(c.billing.invoiceOre(), c.booking.amountOre()))
            throw WorkspaceError.conflict("billing_unresolved", "The invoice and register must match the accepted price before closing.");
        c.status = "CLOSED";
        event(c, owner, "case_closed", "Coordinator signed off the matched invoice and closed the case. No payment was taken.");
    }

    private void cancel(String owner, WorkspaceCase c, String reason) {
        requireUnbooked(c);
        text(reason, "Cancellation reason", 300);
        c.status = "CANCELLED";
        c.approval = null;
        event(c, owner, "request_cancelled", reason.trim() + " No booking or invoice was created.");
    }

    private void conflict(String owner, WorkspaceCase c) {
        requireUnbooked(c);
        if (c.quote == null || !("QUOTED".equals(c.status) || "APPROVED".equals(c.status)))
            throw WorkspaceError.conflict("offer_required", "Choose a room before demonstrating a competing reservation.");
        if (!available(owner, c, c.quote.roomId(), null))
            throw WorkspaceError.conflict("room_taken", "That room is already reserved. Select another offer.");
        String at = Instant.now().toString();
        sql.update("INSERT INTO desk_reservation(id, owner_key, case_id, operation_key, quote_id, room_id, rehearsal_date, starts_at, ends_at, amount_ore, created_at) VALUES(?,?,?,?,?,?,?,?,?,?,?)",
            "X-" + UUID.randomUUID(), owner, null, UUID.randomUUID().toString(), null, c.quote.roomId(), c.date,
            minute(c.start), minute(c.start) + c.durationMinutes, 0, at);
        event(c, owner, "room_conflict", "Demonstration band reserved " + c.quote.roomName() + ". The previous approval is invalid. Choose a new offer.");
        c.approval = null;
        c.status = "REQUESTED";
    }

    private String reserve(String owner, WorkspaceCase c, String operation, String quote, long amount, String at) {
        // Short human-readable references are backed by a unique SQL key. A collision is retried.
        for (int i = 0; i < 4; i++) {
            String id = "B-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(java.util.Locale.ROOT);
            try {
                sql.update("INSERT INTO desk_reservation(id, owner_key, case_id, operation_key, quote_id, room_id, rehearsal_date, starts_at, ends_at, amount_ore, created_at) VALUES(?,?,?,?,?,?,?,?,?,?,?)",
                    id, owner, c.id, operation, quote, c.quote.roomId(), c.date, minute(c.start),
                    minute(c.start) + c.durationMinutes, amount, at);
                return id;
            } catch (DuplicateKeyException collision) {
                if (i == 3) throw WorkspaceError.conflict("reservation_conflict", "The reservation could not be committed. Reload and reconcile before retrying.");
            }
        }
        throw new IllegalStateException("Unreachable reservation branch");
    }

    private WorkspaceCase decorate(String owner, WorkspaceCase c) {
        c.rooms = CATALOG.stream().map(r -> new Room(r.id, r.name, r.capacity, r.stepFree, r.hourlyOre,
            r.hourlyOre * c.durationMinutes / 60, available(owner, c, r.id, c.booking == null ? null : c.booking.id()),
            c.people <= r.capacity && (!c.stepFree || r.stepFree))).toList();
        return c;
    }

    private boolean available(String owner, WorkspaceCase c, String room, String except) {
        Integer count = sql.queryForObject("SELECT COUNT(*) FROM desk_reservation WHERE owner_key=? AND room_id=? AND rehearsal_date=? AND starts_at<? AND ends_at>? AND (? IS NULL OR id<>?)",
            Integer.class, owner, room, c.date, minute(c.start) + c.durationMinutes, minute(c.start), except, except);
        return count == null || count == 0;
    }

    private WorkspaceCase read(String owner, String id) {
        var rows = sql.query("SELECT state_json FROM desk_case WHERE id=? AND owner_key=?",
            (rs, row) -> decode(rs.getString(1)), id, owner);
        if (rows.isEmpty()) throw new WorkspaceError(404, "case_not_found", "That request is not available in your workspace.");
        return rows.getFirst();
    }

    private WorkspaceCase decode(String value) {
        return json.readValue(value, WorkspaceCase.class);
    }

    private <T> T locked(String owner, Supplier<T> body) {
        return transaction.execute(status -> {
            sql.queryForObject("SELECT owner_key FROM desk_workspace WHERE owner_key=? FOR UPDATE", String.class, owner);
            return body.get();
        });
    }

    private void prepare(String owner) {
        text(owner, "Staff identity", 190);
        try {
            sql.update("INSERT INTO desk_workspace(owner_key) SELECT ? WHERE NOT EXISTS (SELECT 1 FROM desk_workspace WHERE owner_key=?)", owner, owner);
        } catch (DuplicateKeyException concurrentFirstVisit) {
            // Another request has already initialized this staff workspace.
        }
    }

    private static Catalog catalog(String id) {
        return CATALOG.stream().filter(r -> r.id.equals(id)).findFirst()
            .orElseThrow(() -> WorkspaceError.bad("Choose a room from the current catalog."));
    }

    private static void sameQuote(WorkspaceCase c, String quote) {
        if (quote == null || !c.quote.id().equals(quote))
            throw WorkspaceError.conflict("offer_changed", "This offer has been replaced. Reload and review the current price.");
    }

    private static boolean terminal(WorkspaceCase c) {
        return "CLOSED".equals(c.status) || "CANCELLED".equals(c.status);
    }

    private static void requireUnbooked(WorkspaceCase c) {
        if (c.booking != null) throw WorkspaceError.conflict("already_booked", "A saved booking cannot be changed through an offer. Resolve its invoice or open a new request.");
    }

    private static void requireBooked(WorkspaceCase c) {
        if (c.booking == null) throw WorkspaceError.conflict("booking_required", "Confirm the booking before reviewing its invoice.");
    }

    private static void validate(Create r) {
        if (r == null) throw WorkspaceError.bad("Enter the rehearsal details.");
        text(r.title, "Request title", 120);
        text(r.musician, "Band or musician name", 120);
        text(r.message, "Original request", 2000);
        if (!Boolean.TRUE.equals(r.reviewed)) throw WorkspaceError.bad("Review the musician's request before saving.");
        if (r.people == null || r.people < 1 || r.people > 8 || r.stepFree == null)
            throw WorkspaceError.bad("Enter 1–8 musicians and confirm the access requirement.");
        if (r.durationMinutes == null || !List.of(60, 90, 120, 180).contains(r.durationMinutes))
            throw WorkspaceError.bad("Choose a rehearsal lasting 60, 90, 120 or 180 minutes.");
        try {
            if (r.date == null || !r.date.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) throw new IllegalArgumentException();
            LocalDate day = LocalDate.parse(r.date);
            if (day.getYear() < 2020 || day.getYear() > 2100) throw new IllegalArgumentException();
            if (r.start == null || !r.start.matches("[0-9]{2}:[0-9]{2}")) throw new IllegalArgumentException();
            LocalTime time = LocalTime.parse(r.start);
            int minutes = time.getHour() * 60 + time.getMinute();
            if (time.getMinute() % 30 != 0 || minutes < 8 * 60 || minutes + r.durationMinutes > 23 * 60)
                throw new IllegalArgumentException();
        } catch (RuntimeException invalid) {
            throw WorkspaceError.bad("Use a valid date and a half-hour start from 08:00, finishing by 23:00.");
        }
    }

    private static void text(String value, String label, int maximum) {
        if (value == null || value.isBlank() || value.length() > maximum || value.indexOf('\0') >= 0)
            throw WorkspaceError.bad(label + " must contain 1–" + maximum + " characters.");
    }

    private static void amount(Long value) {
        if (value == null || value < 0 || value > 100_000_000L)
            throw WorkspaceError.bad("Enter each amount as an integer from 0 to 100000000 in minor units (NOK 0.00 to NOK 1,000,000.00).");
    }

    private static String validateId(String value, String label) {
        try {
            if (value == null || value.length() != 36 || !UUID.fromString(value).toString().equals(value))
                throw new IllegalArgumentException();
            return value;
        } catch (RuntimeException invalid) {
            throw WorkspaceError.bad("Use a valid " + label + ".");
        }
    }

    private static int minute(String time) {
        LocalTime value = LocalTime.parse(time);
        return value.getHour() * 60 + value.getMinute();
    }

    private static void event(WorkspaceCase c, String owner, String type, String detail) {
        c.events.add(new Event(UUID.randomUUID().toString(), Instant.now().toString(), owner, type, detail));
    }

    private static String money(long ore) {
        return java.math.BigDecimal.valueOf(ore, 2).stripTrailingZeros().toPlainString();
    }

    private String fingerprint(Create r) {
        try {
            // Request ID and session draft ID do not change the musician's intended rehearsal.
            var value = List.of(r.title.trim(), r.musician.trim(), r.message.trim(), r.date, r.start,
                r.durationMinutes.toString(), r.people.toString(), r.stepFree.toString());
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsString(value).getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException(unavailable);
        }
    }
}
