package studio.timbre;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;

class WorkspaceServiceTest {
    @TempDir Path folder;
    WorkspaceService desk;
    JdbcTemplate database;
    String url;
    final String staff = "studio-owner";

    @BeforeEach void openDatabase() {
        url = "jdbc:h2:file:" + folder.resolve("studio").toAbsolutePath() + ";WRITE_DELAY=0;LOCK_TIMEOUT=10000";
        reopen();
    }

    private void reopen() {
        var source = new DriverManagerDataSource(url, "sa", "");
        new ResourceDatabasePopulator(new ClassPathResource("schema.sql")).execute(source);
        database = new JdbcTemplate(source);
        desk = new WorkspaceService(database, new DataSourceTransactionManager(source), JsonMapper.builder().build());
    }

    private WorkspaceService.Create request(String id, String start, int duration) {
        return new WorkspaceService.Create("Northbound rehearsal", "Northbound", "Four musicians need step-free access.",
            "2026-12-28", start, duration, 4, true, true, null, id);
    }

    private WorkspaceCase create() {
        return desk.create(staff, request(UUID.randomUUID().toString(), "10:00", 120), "manual");
    }

    private WorkspaceService.Action command(WorkspaceCase c, String type, String room, String quote, String operation,
                                             Long register, Long invoice) {
        return new WorkspaceService.Action(c.revision, type, room, quote, "Musician Alex", operation, false,
            register, invoice, "Rehearsal no longer needed");
    }

    private WorkspaceCase act(WorkspaceCase c, String type) {
        return desk.action(staff, c.id, command(c, type, "birch", c.quote == null ? null : c.quote.id(), null, null, null));
    }

    private WorkspaceCase approve(WorkspaceCase c, String room) {
        c = desk.action(staff, c.id, command(c, "quote", room, null, null, null, null));
        return act(c, "approve");
    }

    private WorkspaceCase book(WorkspaceCase c, String operation) {
        return desk.action(staff, c.id, command(c, "book", null, c.quote.id(), operation, null, null));
    }

    @Test void changedRoomRequiresNewApprovalAndTwoWrongRecordsDoNotPass() {
        WorkspaceCase original = approve(create(), "birch");
        assertEquals(33_000, original.quote.amountOre());
        WorkspaceCase conflict = act(original, "simulate-conflict");
        assertNull(conflict.approval);
        assertEquals("REQUESTED", conflict.status);
        assertFalse(conflict.rooms.stream().filter(r -> r.id().equals("birch")).findFirst().orElseThrow().available());
        assertEquals("approval_required", assertThrows(WorkspaceError.class,
            () -> book(conflict, UUID.randomUUID().toString())).code);
        WorkspaceCase replacement = desk.action(staff, conflict.id, command(conflict, "quote", "cedar", null, null, null, null));
        assertEquals(54_000, replacement.quote.amountOre());
        assertEquals("offer_changed", assertThrows(WorkspaceError.class, () -> desk.action(staff, replacement.id,
            command(replacement, "approve", null, original.quote.id(), null, null, null))).code);
        WorkspaceCase booked = book(act(replacement, "approve"), UUID.randomUUID().toString());
        WorkspaceCase held = desk.action(staff, booked.id, command(booked, "reconcile", null, null, null, 33_000L, 33_000L));
        assertEquals("BILLING_HOLD", held.status);
        assertEquals(-21_000, held.billing.deltaOre());
        assertEquals(54_000, held.billing.approvedOre());
        assertEquals("billing_unresolved", assertThrows(WorkspaceError.class, () -> act(held, "close")).code);
        WorkspaceCase ready = act(held, "correct");
        WorkspaceCase closed = act(ready, "close");
        assertEquals("CLOSED", closed.status);
        assertEquals(54_000, closed.billing.invoiceOre());
        assertEquals(54_000, closed.booking.amountOre());
        assertEquals(54_000, desk.workspace(staff).metrics().approvedOre());
        assertEquals("case_finished", assertThrows(WorkspaceError.class, () -> act(closed, "quote")).code);
        assertEquals(1L, desk.workspace(staff).metrics().closed());
    }

    @Test void quoteChangeExpiresApprovalEvenWhenThePriceIsTheSame() {
        WorkspaceCase first = approve(create(), "birch");
        WorkspaceCase changed = desk.action(staff, first.id, command(first, "quote", "birch", null, null, null, null));
        assertNotEquals(first.quote.id(), changed.quote.id());
        assertNull(changed.approval);
        assertEquals("approval_required", assertThrows(WorkspaceError.class, () -> book(changed, UUID.randomUUID().toString())).code);
    }

    @Test void idempotentBookingRetainsOneReservationAndHistoryAfterDatabaseReopen() {
        WorkspaceCase approved = approve(create(), "cedar");
        String operation = UUID.randomUUID().toString();
        WorkspaceCase booked = book(approved, operation);
        long revision = booked.revision;
        database.execute("SHUTDOWN");
        reopen();
        WorkspaceCase read = desk.get(staff, booked.id);
        assertEquals(booked.booking, read.booking);
        assertEquals(booked.events, read.events);
        WorkspaceCase replayed = book(approved, operation); // Old revision is valid for this exact operation.
        assertTrue(replayed.replayed);
        assertEquals(revision, replayed.revision);
        assertEquals(booked.booking.id(), replayed.booking.id());
        assertEquals(1, database.queryForObject("SELECT COUNT(*) FROM desk_reservation WHERE case_id=?", Integer.class, booked.id));
        WorkspaceCase second = approve(create(), "birch");
        assertEquals("operation_reused", assertThrows(WorkspaceError.class, () -> book(second, operation)).code);
        assertEquals("already_booked", assertThrows(WorkspaceError.class,
            () -> desk.action(staff, approved.id, command(approved, "book", null, UUID.randomUUID().toString(), operation, null, null))).code);
    }

    @Test void staleActionsAndOtherOwnersCannotMutateOrReadCases() {
        WorkspaceCase requested = create();
        WorkspaceCase offer = act(requested, "quote");
        assertEquals("stale_revision", assertThrows(WorkspaceError.class, () -> act(requested, "cancel")).code);
        assertEquals(404, assertThrows(WorkspaceError.class, () -> desk.get("another-owner", requested.id)).status);
        assertEquals(404, assertThrows(WorkspaceError.class, () -> desk.action("another-owner", requested.id,
            command(offer, "approve", null, offer.quote.id(), null, null, null))).status);
        assertEquals(0, desk.workspace("another-owner").cases().size());
        assertEquals("QUOTED", desk.get(staff, requested.id).status);
    }

    @Test void sameRequestIdHasOneCaseAndRejectsDifferentDetails() {
        String id = UUID.randomUUID().toString();
        var request = request(id, "10:00", 120);
        var first = desk.create(staff, request, "manual");
        var again = desk.create(staff, request, "manual");
        assertEquals(first.id, again.id);
        assertEquals(1, desk.workspace(staff).cases().size());
        assertEquals("request_reused", assertThrows(WorkspaceError.class,
            () -> desk.create(staff, request(id, "13:00", 120), "manual")).code);
    }

    @Test void simultaneousApprovalsCannotDoubleBookAnOverlappingSlot() throws Exception {
        WorkspaceCase first = approve(create(), "birch");
        WorkspaceCase second = desk.create(staff, request(UUID.randomUUID().toString(), "11:00", 90), "manual");
        second = approve(second, "birch");
        List<WorkspaceCase> attempts = List.of(first, second);
        var gate = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var results = pool.invokeAll(attempts.stream().<Callable<Integer>>map(c -> () -> {
                gate.await();
                try { book(c, UUID.randomUUID().toString()); return 200; }
                catch (WorkspaceError e) { return e.status; }
            }).toList());
            assertEquals(List.of(200, 409), results.stream().map(f -> {
                try { return f.get(); } catch (Exception e) { throw new RuntimeException(e); }
            }).sorted().toList());
        }
        assertEquals(1, database.queryForObject("SELECT COUNT(*) FROM desk_reservation WHERE owner_key=?", Integer.class, staff));
        assertEquals(1L, desk.workspace(staff).metrics().booked());
    }

    @Test void simultaneousRetriesReuseTheSameOperation() throws Exception {
        WorkspaceCase approved = approve(create(), "birch");
        String operation = UUID.randomUUID().toString();
        var gate = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            Callable<WorkspaceCase> attempt = () -> { gate.await(); return book(approved, operation); };
            var responses = pool.invokeAll(List.of(attempt, attempt));
            var left = responses.get(0).get();
            var right = responses.get(1).get();
            assertEquals(left.booking.id(), right.booking.id());
            assertEquals(left.revision, right.revision);
            assertNotEquals(left.replayed, right.replayed);
        }
        assertEquals(1, database.queryForObject("SELECT COUNT(*) FROM desk_reservation WHERE case_id=?", Integer.class, approved.id));
    }

    @Test void adjacentReservationsFitAndFractionalHoursUseIntegerOre() {
        WorkspaceCase first = desk.create(staff, request(UUID.randomUUID().toString(), "10:00", 90), "manual");
        first = book(approve(first, "birch"), UUID.randomUUID().toString());
        assertEquals(24_750, first.booking.amountOre());
        WorkspaceCase adjacent = desk.create(staff, request(UUID.randomUUID().toString(), "11:30", 90), "manual");
        assertEquals("BOOKED", book(approve(adjacent, "birch"), UUID.randomUUID().toString()).status);
    }

    @Test void insufficientCapacityAndAccessAreRejected() {
        var c = create();
        assertEquals(400, assertThrows(WorkspaceError.class,
            () -> desk.action(staff, c.id, command(c, "quote", "alder", null, null, null, null))).status);
        assertEquals("REQUESTED", desk.get(staff, c.id).status);
        assertEquals(400, assertThrows(WorkspaceError.class,
            () -> desk.create(staff, request(UUID.randomUUID().toString(), "22:00", 120), "manual")).status);
    }

    @Test void cancellationNeverCreatesAReservationAndCannotEraseABookedCase() {
        var cancelled = act(create(), "cancel");
        assertEquals("CANCELLED", cancelled.status);
        assertNull(cancelled.booking);
        assertEquals(0, database.queryForObject("SELECT COUNT(*) FROM desk_reservation", Integer.class));
        var booked = book(approve(create(), "cedar"), UUID.randomUUID().toString());
        assertEquals("already_booked", assertThrows(WorkspaceError.class, () -> act(booked, "cancel")).code);
        assertEquals("BOOKED", desk.get(staff, booked.id).status);
    }
}
