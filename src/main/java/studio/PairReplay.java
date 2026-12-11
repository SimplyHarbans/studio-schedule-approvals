package studio;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Offline interoperability exercise. Both subjects are fictional fixtures. */
public final class PairReplay {
    private PairReplay() {}

    private static Schedule.Slot live(int minute) {
        var start = LocalDate.of(2031, 3, 14).atStartOfDay().plusMinutes(minute);
        return new Schedule.Slot("live", start, start.plusHours(2));
    }

    public static void main(String[] args) throws IOException {
        if (args.length != 2 || !args[0].equals("--approve-fixture")) {
            throw new IllegalArgumentException("Expected --approve-fixture proposal.tsv");
        }
        var lines = Files.readAllLines(Path.of(args[1]));
        if (lines.size() != 1) throw new IllegalArgumentException("Expected one proposal");
        String[] cells = lines.get(0).split("\t", -1);
        if (cells.length != 5 || !cells[0].equals("pair-v1") || !cells[1].equals("ridge")
                || !cells[2].equals("0") || !cells[3].equals("glass")
                || !Set.of("960", "1080").contains(cells[4])) {
            throw new IllegalArgumentException("Unexpected fixture or revision");
        }

        int minute = Integer.parseInt(cells[4]);
        var service = new Schedule(Set.of("live"), List.of(new Schedule.Booking("ridge", live(840), 0)));
        var proposer = new Schedule.Actor("coordinator", Set.of(Schedule.Role.COORDINATOR));
        var reviewer = new Schedule.Actor("manager", Set.of(Schedule.Role.APPROVER));
        UUID proposal = service.proposePair(proposer, cells[1], 0, live(minute), cells[3]);
        service.approve(reviewer, proposal);
        var snapshot = service.snapshot();
        if (snapshot.size() != 2 || !live(minute).equals(snapshot.get("ridge").slot())
                || !live(840).equals(snapshot.get("glass").slot())) {
            throw new IllegalStateException("Unexpected schedule after approval");
        }
        System.out.printf("approved-v1\tridge\t%d\tglass\t%d\t%s%n",
                snapshot.get("ridge").revision(), minute, proposal);
    }
}
