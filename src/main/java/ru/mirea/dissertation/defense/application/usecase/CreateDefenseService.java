package ru.mirea.dissertation.defense.application.usecase;

import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Service;
import ru.mirea.dissertation.defense.application.api.CreateDefenseCommand;
import ru.mirea.dissertation.defense.application.api.CreateDefenseUseCase;
import ru.mirea.dissertation.defense.application.api.DefenseResult;
import ru.mirea.dissertation.defense.application.port.DefenseRepository;
import ru.mirea.dissertation.defense.domain.Defense;
import ru.mirea.dissertation.defense.domain.DefenseId;
import ru.mirea.dissertation.defense.domain.DissertationDegree;

@Service
final class CreateDefenseService implements CreateDefenseUseCase {
    private final DefenseRepository repository;

    CreateDefenseService(DefenseRepository repository) {
        this.repository = repository;
    }

    @Override
    public DefenseResult create(CreateDefenseCommand command) {
        Objects.requireNonNull(command, "Create command is required");
        DissertationDegree degree = switch (command.degree()) {
            case CANDIDATE -> DissertationDegree.CANDIDATE;
            case DOCTOR -> DissertationDegree.DOCTOR;
        };
        Defense defense = new Defense(
                new DefenseId(UUID.randomUUID()),
                command.councilCode(),
                command.applicantName(),
                degree,
                command.scheduledDate()
        );
        repository.add(defense);
        return DefenseResultMapper.toResult(defense);
    }
}
