package ru.mirea.dissertation.defense.application.api;

import java.time.LocalDate;

/** Input of the create-defense use case, independent of HTTP. */
public record CreateDefenseCommand(
        String councilCode,
        String applicantName,
        Degree degree,
        LocalDate scheduledDate
) {
    public CreateDefenseCommand {
        if (councilCode == null || councilCode.isBlank()
                || applicantName == null || applicantName.isBlank()
                || degree == null || scheduledDate == null) {
            throw new IllegalArgumentException("All defense fields are required");
        }
    }
}
