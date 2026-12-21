package ru.mirea.dissertation.defense.application.api;

public interface CreateDefenseUseCase {
    DefenseResult create(CreateDefenseCommand command);
}
