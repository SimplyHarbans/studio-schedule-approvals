package studio.timbre;

import java.util.ArrayList;
import java.util.List;

/** The persisted aggregate. API clients cannot bind request bodies to this class. */
final class WorkspaceCase {
    public String id;
    public long revision;
    public String status;
    public String title;
    public String musician;
    public String message;
    public String date;
    public String start;
    public int durationMinutes;
    public int people;
    public boolean stepFree;
    public String source;
    public String createdAt;
    public String updatedAt;
    public Quote quote;
    public Approval approval;
    public Booking booking;
    public Billing billing;
    public List<Event> events = new ArrayList<>();
    public List<Room> rooms = List.of();
    public boolean replayed;

    record Quote(String id, String roomId, String roomName, long amountOre, String date,
                 String start, int durationMinutes, String createdAt) {}
    record Approval(String quoteId, String recordedBy, String acceptedBy, String at) {}
    record Booking(String id, String operationId, String quoteId, String roomId, String roomName,
                   String date, String start, int durationMinutes, long amountOre, String at) {}
    record Billing(String invoiceId, Long registerOre, Long invoiceOre, long approvedOre,
                   Long deltaOre, String decision) {}
    record Event(String id, String at, String actor, String type, String detail) {}
    record Room(String id, String name, int capacity, boolean stepFree, long hourlyOre,
                long amountOre, boolean available, boolean eligible) {}
}
