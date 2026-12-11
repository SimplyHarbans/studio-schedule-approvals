package studio;

import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Offline review against a separately supplied snapshot, with no calendar write. */
public final class BookingReview {
    private static final Set<String> ROOMS = Set.of("Juniper", "Birch", "Cedar");
    private static final Set<String> TARGET_ROOMS = Set.of("Birch", "Cedar");
    private static final Set<String> TIMES = Set.of("10:00", "13:00", "16:00");
    private static final Set<String> ACTIONS = Set.of("inspect", "approve", "decline");
    private static final Map<String, String> DECISIONS = Map.of("approve", "approved", "decline", "declined");
    private static final long MAX_MINOR = 9_007_199_254_740_991L;
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();

    private BookingReview() {}

    record Slot(String room, String start) {
        Slot {
            require(ROOMS.contains(room) && TIMES.contains(start), "Unknown room or start time");
        }
    }

    record Booking(String id, String request, Slot slot, long minor) {
        Booking {
            require(id.matches("[a-f0-9]{32}") && request.matches("[A-Z0-9-]{1,48}")
                    && minor > 0 && minor <= MAX_MINOR, "Invalid booking facts");
        }
    }

    record Proposal(String id, Booking before, Slot after, String line) {}
    record Snapshot(Map<String, Booking> bookings, Set<Slot> occupied) {
        String issue(Proposal proposal) {
            if (!proposal.before.equals(bookings.get(proposal.before.id))) {
                return "The source booking no longer matches the review snapshot.";
            }
            if (occupied.contains(proposal.after) || bookings.values().stream()
                    .anyMatch(booking -> !booking.id.equals(proposal.before.id) && booking.slot.equals(proposal.after))) {
                return "The proposed slot is occupied in the review snapshot.";
            }
            return "";
        }
    }

    public static void main(String[] args) {
        try {
            require(args.length > 0 && ACTIONS.contains(args[0])
                            && args.length == (args[0].equals("inspect") ? 3 : 4),
                    "Usage: BookingReview inspect report.json proposal.tsv, or "
                    + "BookingReview approve|decline report.json proposal.tsv ledger-directory");
            var snapshot = snapshot(read(Path.of(args[1]), 128 * 1024));
            var proposal = proposal(read(Path.of(args[2]), 1024));
            var issue = snapshot.issue(proposal);
            if (args[0].equals("inspect")) {
                System.out.printf("Booking %s (%s)%nRecorded: %s · %s · NOK %s%nProposed: %s · %s%n%s%n",
                        proposal.before.id, proposal.before.request, proposal.before.slot.room, proposal.before.slot.start,
                        java.math.BigDecimal.valueOf(proposal.before.minor, 2).toPlainString(),
                        proposal.after.room, proposal.after.start, issue.isEmpty()
                                ? "Matches the supplied snapshot. Availability and customer consent require separate checks."
                                : "Outdated. " + issue);
            } else {
                System.out.println(review(Path.of(args[3]), proposal, snapshot, DECISIONS.get(args[0])));
            }
        } catch (IllegalArgumentException | IOException error) {
            System.err.println("Review stopped. " + error.getMessage());
            System.exit(2);
        }
    }

    static String read(Path file, int limit) throws IOException {
        try (var source = Files.newInputStream(file)) {
            byte[] data = source.readNBytes(limit + 1);
            require(data.length <= limit, "Input file is too large");
            return StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(data)).toString();
        }
    }

    static Proposal proposal(String input) {
        String line = singleLine(input);
        String[] cells = line.split("\t", -1);
        require(cells.length == 9 && cells[0].equals("timbre-change-v1")
                && cells[1].matches("[a-f0-9]{8}-(?:[a-f0-9]{4}-){3}[a-f0-9]{12}")
                && cells[6].matches("[1-9][0-9]{0,15}"), "Invalid proposal format");
        var before = new Booking(cells[2], cells[3], new Slot(cells[4], cells[5]), Long.parseLong(cells[6]));
        var after = new Slot(cells[7], cells[8]);
        require(TARGET_ROOMS.contains(after.room) && !before.slot.equals(after), "Invalid destination for this proposal");
        return new Proposal(cells[1], before, after, line);
    }

    static Snapshot snapshot(String input) throws IOException {
        var report = JSON.readTree(input);
        require(report != null && report.path("schema").asText().equals("timbre.pilot.v1")
                && report.path("bookings").isArray() && report.path("events").isArray(), "Expected a Timbre report");
        Map<String, Booking> bookings = new HashMap<>();
        Set<String> requests = new HashSet<>();
        for (var row : report.path("bookings")) {
            var amount = row.path("amount_minor");
            require(text(row, "currency").equals("NOK") && amount.isIntegralNumber() && amount.canConvertToLong(),
                    "Expected integer NOK minor units");
            var booking = new Booking(text(row, "booking_id"), text(row, "request_id"),
                    slot(row), amount.longValue());
            require(bookings.putIfAbsent(booking.id, booking) == null && requests.add(booking.request),
                    "The report repeats a booking or request ID");
        }
        Set<Slot> occupied = new HashSet<>();
        for (var event : report.path("events")) {
            if (event.path("type").asText().equals("competing_booking")) occupied.add(slot(event));
        }
        return new Snapshot(Map.copyOf(bookings), Set.copyOf(occupied));
    }

    static String review(Path directory, Proposal proposal, Snapshot snapshot, String decision) throws IOException {
        require(DECISIONS.containsValue(decision), "Unknown review decision");
        if (!snapshot.issue(proposal).isEmpty()) return "outdated\t" + proposal.line;
        Files.createDirectories(directory);
        var lockFile = directory.resolve("reviews.lock");
        try (var channel = FileChannel.open(lockFile, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
             var lock = channel.lock()) {
            var record = directory.resolve(proposal.id + ".tsv");
            if (Files.exists(record)) {
                String previous = singleLine(read(record, 1024));
                int tab = previous.indexOf('\t');
                require(tab > 0 && DECISIONS.containsValue(previous.substring(0, tab))
                        && previous.substring(tab + 1).equals(proposal.line),
                        "This proposal ID is already bound to a different review");
                return previous;
            }
            String receipt = decision + "\t" + proposal.line;
            var pending = Files.createTempFile(directory, ".review-", ".tmp");
            try {
                Files.writeString(pending, receipt + "\n", StandardCharsets.UTF_8);
                Files.move(pending, record, StandardCopyOption.ATOMIC_MOVE);
            } finally {
                Files.deleteIfExists(pending);
            }
            return receipt;
        }
    }

    private static Slot slot(JsonNode row) {
        return new Slot(text(row, "room"), text(row, "slot"));
    }

    private static String text(JsonNode row, String field) {
        require(row.path(field).isTextual(), "Missing or invalid " + field);
        return row.path(field).textValue();
    }

    private static String singleLine(String value) {
        String line = value.replaceFirst("\\r?\\n\\z", "");
        require(!line.contains("\r") && !line.contains("\n"), "Expected one TSV line");
        return line;
    }

    private static void require(boolean condition, String reason) {
        if (!condition) throw new IllegalArgumentException(reason);
    }
}
