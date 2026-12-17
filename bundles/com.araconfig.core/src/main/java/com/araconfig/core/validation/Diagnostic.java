package com.araconfig.core.validation;

import java.util.Objects;

/**
 * One validation finding.
 *
 * <p>Like DaVinci's validation view, a finding may carry a <em>solving
 * action</em>: a model change that resolves it. {@link #fix()} is
 * {@code null} when the finding needs an engineering decision.
 */
public final class Diagnostic {

    public enum Severity { ERROR, WARNING, INFO }

    public enum Domain {
        CONSISTENCY("Model consistency"),
        SAFETY("ISO 26262 functional safety"),
        SECURITY("ISO/SAE 21434 cybersecurity");

        public final String label;

        Domain(String label) {
            this.label = label;
        }
    }

    /** A solving action. */
    public interface Fix {
        String description();

        void apply();
    }

    private final String ruleId;
    private final Severity severity;
    private final Domain domain;
    private final String element;
    private final String message;
    private final Fix fix;

    public Diagnostic(String ruleId, Severity severity, Domain domain, String element, String message, Fix fix) {
        this.ruleId = Objects.requireNonNull(ruleId);
        this.severity = Objects.requireNonNull(severity);
        this.domain = Objects.requireNonNull(domain);
        this.element = element == null ? "" : element;
        this.message = Objects.requireNonNull(message);
        this.fix = fix;
    }

    public String ruleId() {
        return ruleId;
    }

    public Severity severity() {
        return severity;
    }

    public Domain domain() {
        return domain;
    }

    /** Path of the offending element, e.g. {@code Processes/RadarProc}. */
    public String element() {
        return element;
    }

    public String message() {
        return message;
    }

    public Fix fix() {
        return fix;
    }

    @Override
    public String toString() {
        return String.format("%-7s %-7s %s: %s", severity, ruleId, element, message);
    }
}
