package studio.timbre;

import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;
import java.util.regex.Pattern;

/** Candidate values are suggestions. Even a grounded suggestion needs staff review. */
class DraftService {
    record Candidate(Boolean clear, Integer people, Boolean stepFree, String start,
                     String groupQuote, String timeQuote, String accessQuote) {}
    record Agents(String model, Function<String, Candidate> proposer, Function<String, Candidate> reviewer) {}
    record Draft(String status, Candidate candidate, DraftTelemetry.Trace trace) {}

    private final Optional<Agents> agents;
    // A single CPU model runner. Reject saturation immediately rather than queuing staff requests.
    private final Semaphore capacity = new Semaphore(1);

    private final long deadlineMs;

    DraftService(Optional<Agents> agents) {
        this(agents, 25_000);
    }

    DraftService(Optional<Agents> agents, long deadlineMs) {
        this.agents = agents;
        this.deadlineMs = deadlineMs;
    }

    boolean enabled() {
        return agents.isPresent();
    }

    String model() {
        return agents.map(Agents::model).orElse("disabled");
    }

    Draft suggest(String text) {
        var timer = new DraftTelemetry.Timer();
        if (agents.isEmpty()) return stopped(timer, "disabled", "disabled");
        return run(agents.get(), text, timer);
    }

    private static final class Busy extends RuntimeException {}

    private Candidate invoke(Function<String, Candidate> role, String text) {
        if (!capacity.tryAcquire()) throw new Busy();
        // Release only when the provider call actually exits, even if the caller timed out.
        var task = new FutureTask<Candidate>(() -> {
            try {
                return role.apply(text);
            } finally {
                capacity.release();
            }
        });
        Thread worker = Thread.startVirtualThread(task);
        try {
            return task.get(deadlineMs, TimeUnit.MILLISECONDS);
        } catch (InterruptedException interrupted) {
            worker.interrupt();
            Thread.currentThread().interrupt();
            throw new IllegalStateException();
        } catch (TimeoutException | ExecutionException unavailable) {
            worker.interrupt();
            throw new IllegalStateException();
        }
    }

    private static Draft stopped(DraftTelemetry.Timer timer, String reason, String status) {
        timer.finish("proposer", reason);
        timer.skip("grounding");
        timer.skip("reviewer");
        return new Draft(status, null, timer.close(status));
    }

    private Draft run(Agents agents, String text, DraftTelemetry.Timer timer) {
        Candidate proposal;
        try {
            proposal = invoke(agents.proposer(), text);
        } catch (Busy busy) {
            return stopped(timer, "busy", "unavailable");
        } catch (RuntimeException unavailable) {
            return stopped(timer, "unavailable", "unavailable");
        }
        timer.finish("proposer", proposal != null && Boolean.TRUE.equals(proposal.clear()) ? "passed" : "withheld");
        if (!grounded(text, proposal)) {
            timer.finish("grounding", "withheld");
            timer.skip("reviewer");
            return new Draft("clarify", null, timer.close("clarify"));
        }
        timer.finish("grounding", "passed");

        // Blind second reading. The reviewer never receives the proposal or a previous conversation.
        Candidate second;
        try {
            second = invoke(agents.reviewer(), text);
        } catch (Busy busy) {
            timer.finish("reviewer", "busy");
            return new Draft("unavailable", null, timer.close("unavailable"));
        } catch (RuntimeException unavailable) {
            timer.finish("reviewer", "unavailable");
            return new Draft("unavailable", null, timer.close("unavailable"));
        }
        if (!proposal.equals(second)) {
            timer.finish("reviewer", "withheld");
            return new Draft("clarify", null, timer.close("clarify"));
        }
        timer.finish("reviewer", "passed");
        return new Draft("grounded", proposal, timer.close("grounded"));
    }

    private static final int FLAGS = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
    private static final Pattern GROUP = Pattern.compile(
        "\\b([1-8])\\s+(?:people|persons?|players?|musicians?|guests?|personer|musikere|gjester)\\b", FLAGS);
    private static final Pattern START = Pattern.compile("\\b[0-9]{1,2}[:.][0-9]{2}\\b");
    private static final Pattern ACCESS = Pattern.compile(
        "\\b(step[- ]free(?: access)?|trinnfri(?: adkomst)?|stairs are fine|trapper er greit)\\b", FLAGS);
    private static final Pattern UNCERTAIN = Pattern.compile(
        "\\b(?:or|eller|maybe|kanskje|either|not|no|ikke|uten|ingen|probably|between|mellom|possibly|cancel[a-z]*|policy|policies|avbestill[a-zæøå]*|regler)\\b", FLAGS);
    private static final Pattern NUMBER = Pattern.compile("\\d+");

    static boolean valid(Integer people, Boolean stepFree, String start) {
        return people != null && people >= 1 && people <= 8 && stepFree != null &&
            ("10:00".equals(start) || "13:00".equals(start));
    }

    /** Extract evidence independently. A language model must never manufacture the quotations. */
    static Candidate compare(String text, Interpretation.Proposal proposal) {
        if (proposal == null) return null;
        var group = GROUP.matcher(text);
        var time = START.matcher(text);
        var access = ACCESS.matcher(text);
        if (!group.find() || !time.find() || !access.find()) return null;
        return new Candidate(proposal.rehearsal(), proposal.people(), proposal.stepFree(), proposal.start(),
            group.group(), time.group(), access.group());
    }

    static boolean grounded(String text, Candidate c) {
        if (c == null || !Boolean.TRUE.equals(c.clear()) || !valid(c.people(), c.stepFree(), c.start())
                || UNCERTAIN.matcher(text).find() || NUMBER.matcher(text).results().count() != 3) return false;
        var group = GROUP.matcher(text);
        var time = START.matcher(text);
        var access = ACCESS.matcher(text);
        if (!group.find() || !group.group().equals(c.groupQuote()) || Integer.parseInt(group.group(1)) != c.people()
                || !time.find() || !time.group().equals(c.timeQuote()) || !time.group().equals(c.start())
                || !access.find() || !access.group().equals(c.accessQuote())) return false;
        boolean required = !("stairs are fine".equalsIgnoreCase(access.group())
            || "trapper er greit".equalsIgnoreCase(access.group()));
        return c.stepFree() == required && !group.find() && !time.find() && !access.find();
    }
}
