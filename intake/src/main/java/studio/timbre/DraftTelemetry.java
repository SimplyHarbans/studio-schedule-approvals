package studio.timbre;

import jakarta.servlet.http.HttpSession;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/** A bounded per-session view. No prompts, candidates, exceptions or principal names in the response. */
final class DraftTelemetry {
    private static final String KEY = DraftTelemetry.class.getName();
    private static final int LIMIT = 32;
    record Span(String role, String status, long durationMs) {}
    record Trace(UUID id, String status, long durationMs, String startedAt, List<Span> spans) {}
    record Snapshot(String model, boolean enabled, int total, long grounded, long clarify, long unavailable,
                    long disabled, long modelCalls, long p95Ms, List<Trace> traces) {}

    static final class Timer {
        private final String startedAt = Instant.now().toString();
        private final long started = System.nanoTime();
        private final List<Span> spans = new ArrayList<>(4);
        private long last = started;

        void finish(String role, String status) {
            long now = System.nanoTime();
            spans.add(new Span(role, status, TimeUnit.NANOSECONDS.toMillis(now - last)));
            last = now;
        }

        void skip(String role) {
            spans.add(new Span(role, "skipped", 0));
        }

        Trace close(String status) {
            finish("decision", "grounded".equals(status) ? "passed" : "withheld");
            return new Trace(UUID.randomUUID(), status, TimeUnit.NANOSECONDS.toMillis(last - started),
                startedAt, List.copyOf(spans));
        }
    }

    private final String owner;
    private final ArrayDeque<Trace> completed = new ArrayDeque<>();

    private DraftTelemetry(String owner) {
        this.owner = owner;
    }

    static DraftTelemetry forSession(HttpSession session, String staff) {
        synchronized (session) {
            if (session.getAttribute(KEY) instanceof DraftTelemetry window && window.owner.equals(staff))
                return window;
            var window = new DraftTelemetry(staff);
            session.setAttribute(KEY, window);
            return window;
        }
    }

    synchronized void record(Trace trace) {
        completed.addFirst(trace);
        if (completed.size() > LIMIT) completed.removeLast();
    }

    synchronized Snapshot snapshot(String model, boolean enabled) {
        long[] times = completed.stream().mapToLong(Trace::durationMs).sorted().toArray();
        long calls = completed.stream().flatMap(trace -> trace.spans().stream())
            .filter(span -> span.role().equals("proposer") || span.role().equals("reviewer"))
            .filter(span -> switch (span.status()) {
                case "passed", "withheld", "unavailable" -> true;
                default -> false;
            }).count();
        // Nearest-rank percentile includes disabled and saturated requests in this window.
        long p95 = times.length == 0 ? 0 : times[(int) Math.ceil(times.length * .95) - 1];
        return new Snapshot(model, enabled, completed.size(), count("grounded"), count("clarify"),
            count("unavailable"), count("disabled"), calls, p95, List.copyOf(completed));
    }

    private long count(String status) {
        return completed.stream().filter(trace -> trace.status().equals(status)).count();
    }
}
