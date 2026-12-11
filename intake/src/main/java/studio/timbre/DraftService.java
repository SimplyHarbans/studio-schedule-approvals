package studio.timbre;

import java.util.Optional;
import java.util.function.Function;
import java.util.regex.Pattern;

/** Candidate values are suggestions. Even a grounded suggestion needs staff review. */
class DraftService {
    record Candidate(Boolean clear, Integer people, Boolean stepFree, String start,
                     String groupQuote, String timeQuote, String accessQuote) {}
    record Draft(String status, Candidate candidate) {}

    private final Optional<Function<String, Candidate>> model;

    DraftService(Optional<Function<String, Candidate>> model) {
        this.model = model;
    }

    boolean enabled() {
        return model.isPresent();
    }

    Draft suggest(String text) {
        if (model.isEmpty()) return new Draft("disabled", null);
        try {
            Candidate c = model.get().apply(text);
            return grounded(text, c) ? new Draft("grounded", c) : new Draft("clarify", null);
        } catch (RuntimeException invalidOrUnavailable) {
            // Never return an exception, request text or a partial model reply to the operator.
            return new Draft("unavailable", null);
        }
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
