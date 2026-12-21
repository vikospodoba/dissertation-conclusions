package ru.mirea.dissertation.defense.api.http;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import ru.mirea.dissertation.defense.application.api.Degree;

public record CreateDefenseRequest(
        @NotBlank @Size(max = 100) String councilCode,
        @NotBlank @Size(max = 300) String applicantName,
        @NotNull Degree degree,
        @NotNull LocalDate scheduledDate
) {
}
