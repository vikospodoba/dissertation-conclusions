package ru.mirea.dissertation.defense.domain;

import java.time.LocalDate;
import java.util.Objects;

/** Immutable initial defense card; document workflow will be added separately. */
public record Defense(
        DefenseId id,
        String councilCode,
        String applicantName,
        DissertationDegree degree,
        LocalDate scheduledDate
) {
    public Defense {
        Objects.requireNonNull(id, "Defense ID is required");
        councilCode = requireText(councilCode, "Council code");
        applicantName = requireText(applicantName, "Applicant name");
        Objects.requireNonNull(degree, "Degree is required");
        Objects.requireNonNull(scheduledDate, "Scheduled date is required");
    }

    private static String requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
        return value.strip();
    }
}
