package ru.mirea.dissertation.conclusion.domain;

import java.util.List;

/** Workflow invariants independent of transport, authentication and legal policy data. */
public final class ProjectRules {
    private ProjectRules() {}
    public static final List<String> REQUIRED_FACTS = List.of("identity.applicant", "identity.title",
            "identity.degree", "identity.specialty", "council", "defenseDate", "workplace", "supervisor");
    public static void actor(String actor) {
        if (actor == null || actor.isBlank() || actor.length() > 200)
            throw new IllegalArgumentException("Укажите имя проверяющего (до 200 символов)");
    }
    public static void text(String text, int max, String field) {
        if (text == null || text.length() > max || text.codePoints().anyMatch(c -> c < 32 && c != 9 && c != 10 && c != 13))
            throw new IllegalArgumentException("Некорректное значение: " + field);
    }
    public static void writable(String status) {
        if ("ACCEPTED".equals(status) || "FORMALIZED".equals(status) || "NEGATIVE_VOTE".equals(status))
            throw new IllegalStateException("Зафиксированная версия неизменяема. Создайте новую редакцию с причиной.");
    }
    public static void reason(String reason) {
        text(reason, 2000, "причина");
        if (reason.isBlank()) throw new IllegalArgumentException("Укажите причину новой редакции");
    }
}
