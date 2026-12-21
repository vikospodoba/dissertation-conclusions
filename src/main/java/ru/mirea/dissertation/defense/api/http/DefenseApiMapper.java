package ru.mirea.dissertation.defense.api.http;

import ru.mirea.dissertation.defense.application.api.CreateDefenseCommand;
import ru.mirea.dissertation.defense.application.api.DefenseResult;

final class DefenseApiMapper {
    private DefenseApiMapper() {
    }

    static CreateDefenseCommand toCommand(CreateDefenseRequest request) {
        return new CreateDefenseCommand(
                request.councilCode(), request.applicantName(),
                request.degree(), request.scheduledDate()
        );
    }

    static DefenseResponse toResponse(DefenseResult result) {
        return new DefenseResponse(
                result.id(), result.councilCode(), result.applicantName(),
                result.degree(), result.scheduledDate()
        );
    }
}
