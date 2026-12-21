package ru.mirea.dissertation.conclusion.domain;

import java.util.*;

/** Counts a verified lower bound. Thresholds and applicability are supplied as data, never legal defaults. */
public final class PublicationRules {
    private PublicationRules() {}
    public enum Status { PASS, FAIL, INSUFFICIENT_DATA, NOT_APPLICABLE }
    public record Input(String id, String citation, String category, boolean verified) {}
    public record Result(Status status, List<String> countedIds, List<String> uncertainIds) {
        public Result { countedIds = List.copyOf(countedIds); uncertainIds = List.copyOf(uncertainIds); }
    }

    public static String normalized(String citation) {
        return citation.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
    }

    public static Result evaluate(List<Input> inputs, Set<String> categories, Integer minimum,
                                  String applicability, boolean applicabilityExplained,
                                  boolean ruleConfirmed, boolean listComplete) {
        var groups = new LinkedHashMap<String, List<Input>>();
        for (var input : inputs) groups.computeIfAbsent(normalized(input.citation()), ignored -> new ArrayList<>()).add(input);
        var counted = new ArrayList<String>(); var uncertain = new ArrayList<String>();
        for (var group : groups.values()) {
            boolean consistent = !normalized(group.getFirst().citation()).isEmpty() && group.stream().map(Input::category).distinct().count() == 1;
            var verified = group.stream().filter(Input::verified).findFirst();
            if (!consistent || verified.isEmpty()) group.forEach(i -> uncertain.add(i.id()));
            else if (categories.contains(verified.get().category())) counted.add(verified.get().id());
        }
        Status status;
        if (!ruleConfirmed || !applicabilityExplained || "UNKNOWN".equals(applicability)) status = Status.INSUFFICIENT_DATA;
        else if ("NOT_APPLICABLE".equals(applicability)) status = Status.NOT_APPLICABLE;
        else if (minimum == null || categories.isEmpty()) status = Status.INSUFFICIENT_DATA;
        else if (counted.size() >= minimum) status = Status.PASS;
        else if (!listComplete || !uncertain.isEmpty()) status = Status.INSUFFICIENT_DATA;
        else status = Status.FAIL;
        return new Result(status, counted, uncertain);
    }
}
