package application.analysis;

/** Sposób zakończenia pojedynczej analizy zdarzeń. */
public enum AnalysisOutcome {
    COMPLETED,
    NO_EVENTS,
    NO_ACTIVE_RULES,
    FAILED
}
