package application.alerts;

import domain.Alert;
import domain.AlertStatus;
import java.util.Objects;
import java.util.Optional;

/** Wynik udanej operacji. Tylko rzeczywista zmiana zwraca alert po zapisie. */
public final class ReviewResult {
    private final ReviewStatus status;
    private final Optional<Alert> alert;

    private ReviewResult(ReviewStatus status, Optional<Alert> alert) {
        this.status = status;
        this.alert = alert;
    }

    /** Wymaga potwierdzonego alertu ze statusem REVIEWED. */
    public static ReviewResult updated(Alert alert) {
        Objects.requireNonNull(alert, "alert");
        if (alert.status() != AlertStatus.REVIEWED) {
            throw new IllegalArgumentException("Expected a reviewed alert");
        }
        return new ReviewResult(ReviewStatus.UPDATED, Optional.of(alert));
    }

    public static ReviewResult alreadyReviewed() {
        return new ReviewResult(ReviewStatus.ALREADY_REVIEWED, Optional.empty());
    }

    public static ReviewResult notFound() {
        return new ReviewResult(ReviewStatus.NOT_FOUND, Optional.empty());
    }

    public ReviewStatus status() {
        return status;
    }

    public Optional<Alert> alert() {
        return alert;
    }
}
