package ru.mirea.dissertation.conclusion.application.usecase;

import java.util.*;
import java.util.regex.Pattern;
import ru.mirea.dissertation.conclusion.application.api.ConclusionProjects.*;
import ru.mirea.dissertation.conclusion.application.api.SectionSynthesis.Issue;
import ru.mirea.dissertation.conclusion.domain.StatementText;

final class SynthesisGrounding {
    private static final Pattern COUNCIL_DECISION = Pattern.compile("(?iu)(совет\\s+(решил|постановил|присуждает)|присудить\\s+уч[её]ную|досто[и́]н.{0,35}присуждени|работа\\s+соответствует.{0,45}(критериям|требованиям|паспорту))");
    private static final Pattern PERSON = Pattern.compile("[А-ЯЁ][а-яё]{2,}\\s+[А-ЯЁ]\\.\\s*[А-ЯЁ]\\.|[А-ЯЁ]\\.\\s*[А-ЯЁ]\\.\\s*[А-ЯЁ][а-яё]{2,}|[А-ЯЁ][а-яё]{2,}\\s+[А-ЯЁ][а-яё]{2,}\\s+[А-ЯЁ][а-яё]{2,}");
    private static final Pattern PARTIAL_COVERAGE = Pattern.compile("(?iu)(фрагментарн|частично\\s+рассмотр|рассмотрен.{0,25}частично)");
    private static final Pattern ABSOLUTE_ABSENCE = Pattern.compile("(?iu)(не\\s+(?:рассмотрен|исследован|изучен)|вообще\\s+отсутств)");
    private SynthesisGrounding() {}
    static List<Issue> inspect(SynthesisInput input, List<SynthesizedClaim> claims) {
        var issues = new ArrayList<Issue>();
        if (claims == null || claims.isEmpty() || claims.size() > 12) return List.of(new Issue("CLAIM_COUNT", "Нужно от 1 до 12 утверждений", 0));
        var sources = new HashMap<String,SynthesisSource>(); input.sources().forEach(s -> sources.put(s.id(), s));
        var seen = new HashSet<String>(); var coveredReviews = new HashSet<String>(); int total = 0; int quoteTotal = 0;
        for (int i = 0; i < claims.size(); i++) {
            var claim = claims.get(i); int index = i + 1;
            if (claim == null || claim.text() == null || claim.text().isBlank() || claim.text().length() > 4000) {
                issues.add(new Issue("CLAIM_TEXT", "Пустое или слишком длинное утверждение", index)); continue;
            }
            total += claim.text().length();
            if (!seen.add(StatementText.normalize(claim.text()).toLowerCase(Locale.ROOT))) issues.add(new Issue("DUPLICATE_CLAIM", "Утверждение повторяется", index));
            if (COUNCIL_DECISION.matcher(claim.text()).find()) issues.add(new Issue("COUNCIL_DECISION", "Модель сформулировала оценочный вывод совета", index));
            if (claim.citations().isEmpty() || claim.citations().size() > 8) issues.add(new Issue("CITATIONS", "У утверждения нет допустимого набора оснований", index));
            var evidence = new StringBuilder(); var citationKeys = new HashSet<String>();
            var documentIds = new HashSet<String>();
            for (var citation : claim.citations()) {
                var source = citation == null ? null : sources.get(citation.sourceId());
                if (source == null) { issues.add(new Issue("UNKNOWN_SOURCE", "Модель указала неизвестный источник", index)); continue; }
                documentIds.add(source.source().documentId());
                String quote = citation.quote();
                if (quote == null || quote.strip().length() < 12 || quote.length() > 1800 || !source.source().quote().contains(quote)) {
                    issues.add(new Issue("QUOTE_MISMATCH", "Цитата модели не совпадает с переданным фрагментом источника", index)); continue;
                }
                quoteTotal += quote.length();
                if (!citationKeys.add(citation.sourceId() + "\n" + quote)) issues.add(new Issue("DUPLICATE_CITATION", "Повтор основания утверждения", index));
                evidence.append(quote).append('\n');
            }
            if (input.sectionId().equals("reviews") && documentIds.size() > 1)
                issues.add(new Issue("MIXED_REVIEWS", "В одном утверждении объединены разные отзывы. Разделите их и сохраните собственные основания каждого.", index));
            if (input.sectionId().equals("reviews")) {
                coveredReviews.addAll(documentIds);
                if (PARTIAL_COVERAGE.matcher(evidence).find() && ABSOLUTE_ABSENCE.matcher(claim.text()).find())
                    issues.add(new Issue("REVIEW_MODALITY", "Частичное рассмотрение подменено полным отсутствием. Сохраните формулировку замечания автора.", index));
            }
            if (input.sectionId().equals("personalContribution") && Pattern.compile("(?iu)опубликован[оы]").matcher(claim.text()).find())
                issues.add(new Issue("UNRELATED_PUBLICATIONS", "Сводные сведения о публикациях относятся к отдельному разделу, а не к личному вкладу.", index));
            var unknown = new TreeSet<>(StatementText.numbers(claim.text())); unknown.removeAll(StatementText.numbers(evidence.toString()));
            if (!unknown.isEmpty()) issues.add(new Issue("UNSUPPORTED_NUMBER", "В цитатах не найдены числа: " + String.join(", ", unknown), index));
            var names = PERSON.matcher(claim.text());
            while (names.find()) if (!evidence.toString().replaceAll("\\s+", "").contains(names.group().replaceAll("\\s+", "")))
                issues.add(new Issue("UNSUPPORTED_NAME", "Имя или инициалы не совпадают с цитатами: " + names.group(), index));
        }
        if (input.sectionId().equals("reviews")) {
            var missing = new TreeSet<String>(); input.sources().forEach(s -> missing.add(s.source().documentId())); missing.removeAll(coveredReviews);
            if (!missing.isEmpty()) issues.add(new Issue("MISSING_REVIEWS", "В кратком обзоре не представлены отзывы: " + String.join(", ", missing), 0));
        }
        if (total > 20000) issues.add(new Issue("SECTION_SIZE", "Слишком длинный результат генерации", 0));
        if (quoteTotal > 16000) issues.add(new Issue("EVIDENCE_SIZE", "Слишком большой объём цитат для смысловой проверки", 0));
        return List.copyOf(issues);
    }
}
