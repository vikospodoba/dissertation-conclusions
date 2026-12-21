package ru.mirea.dissertation.defense.application.api;

import java.time.LocalDate;
import java.util.UUID;

public record DefenseResult(
        UUID id,
        String councilCode,
        String applicantName,
        Degree degree,
        LocalDate scheduledDate
) {
}
