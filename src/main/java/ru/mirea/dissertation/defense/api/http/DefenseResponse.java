package ru.mirea.dissertation.defense.api.http;

import java.time.LocalDate;
import java.util.UUID;
import ru.mirea.dissertation.defense.application.api.Degree;

public record DefenseResponse(
        UUID id,
        String councilCode,
        String applicantName,
        Degree degree,
        LocalDate scheduledDate
) {
}
