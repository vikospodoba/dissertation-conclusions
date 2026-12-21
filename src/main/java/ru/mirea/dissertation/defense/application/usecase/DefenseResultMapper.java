package ru.mirea.dissertation.defense.application.usecase;

import ru.mirea.dissertation.defense.application.api.DefenseResult;
import ru.mirea.dissertation.defense.application.api.Degree;
import ru.mirea.dissertation.defense.domain.Defense;

final class DefenseResultMapper {
    private DefenseResultMapper() {
    }

    static DefenseResult toResult(Defense defense) {
        Degree degree = switch (defense.degree()) {
            case CANDIDATE -> Degree.CANDIDATE;
            case DOCTOR -> Degree.DOCTOR;
        };
        return new DefenseResult(
                defense.id().value(),
                defense.councilCode(),
                defense.applicantName(),
                degree,
                defense.scheduledDate()
        );
    }
}
