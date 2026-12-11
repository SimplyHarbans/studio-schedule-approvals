package studio;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class BookingReviewTest {
    private static final String LINE = "timbre-change-v1\tf1234567-1234-4444-a444-123456789abc\t"
            + "f94e4649d1aa4207bc4dfb00ca08f848\tR-101\tCedar\t10:00\t54000\tCedar\t13:00";
    private static final String REPORT = """
            {"schema":"timbre.pilot.v1","bookings":[{"booking_id":"f94e4649d1aa4207bc4dfb00ca08f848",
            "request_id":"R-101","room":"Cedar","slot":"10:00","amount_minor":54000,"currency":"NOK"}],
            "events":[{"type":"competing_booking","room":"Birch","slot":"10:00"}]}
            """;

    @TempDir Path directory;

    @Test void approvalAndDeclineAreFirstDecisionWinsAcrossCalls() throws IOException {
        var snapshot = BookingReview.snapshot(REPORT);
        var proposal = BookingReview.proposal(LINE + "\r\n");
        assertEquals("approved\t" + LINE, BookingReview.review(directory.resolve("approve"), proposal, snapshot, "approved"));
        assertEquals("approved\t" + LINE, BookingReview.review(directory.resolve("approve"), proposal, snapshot, "declined"));
        assertEquals("declined\t" + LINE, BookingReview.review(directory.resolve("decline"), proposal, snapshot, "declined"));
        assertEquals("declined\t" + LINE, BookingReview.review(directory.resolve("decline"), proposal, snapshot, "approved"));
        assertEquals("10:00", snapshot.bookings().get(proposal.before().id()).slot().start());
    }

    @Test void changedSnapshotOverridesAnEarlierApprovalForThisReview() throws IOException {
        var proposal = BookingReview.proposal(LINE);
        var current = BookingReview.snapshot(REPORT);
        assertEquals("approved\t" + LINE, BookingReview.review(directory, proposal, current, "approved"));
        var changed = BookingReview.snapshot(REPORT.replace("54000", "55000"));
        assertEquals("outdated\t" + LINE, BookingReview.review(directory, proposal, changed, "approved"));
        assertEquals("approved\t" + LINE + "\n", Files.readString(directory.resolve(proposal.id() + ".tsv")));
    }

    @Test void occupiedDestinationDoesNotCreateAReview() throws IOException {
        var line = LINE.replace("\tCedar\t13:00", "\tBirch\t10:00");
        var proposal = BookingReview.proposal(line);
        assertEquals("outdated\t" + line, BookingReview.review(directory, proposal,
                BookingReview.snapshot(REPORT), "approved"));
        assertFalse(Files.exists(directory.resolve(proposal.id() + ".tsv")));
    }

    @Test void sameProposalIdCannotBeReusedForAnEditedDestination() throws IOException {
        var current = BookingReview.snapshot(REPORT);
        BookingReview.review(directory, BookingReview.proposal(LINE), current, "approved");
        assertThrows(IllegalArgumentException.class, () -> BookingReview.review(directory,
                BookingReview.proposal(LINE.replace("13:00", "16:00")), current, "approved"));
    }

    @Test void rejectsMalformedInputAndRepeatedJsonKeys() {
        assertThrows(IllegalArgumentException.class, () -> BookingReview.proposal(LINE + "\n" + LINE));
        assertThrows(IllegalArgumentException.class, () -> BookingReview.proposal(LINE.replace("54000", "054000")));
        assertThrows(IOException.class, () -> BookingReview.snapshot(REPORT.replace(
                "\"events\":", "\"events\":[],\"events\":")));
    }
}
