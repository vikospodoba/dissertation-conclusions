package ru.mirea.dissertation.conclusion;

import static org.assertj.core.api.Assertions.*;
import org.junit.jupiter.api.Test;
import ru.mirea.dissertation.conclusion.domain.TranscriptChecks;

class TranscriptChecksTest {
    @Test void comparesMeetingNotesAndLabelledVotesWithExactOriginalLocators() {
        String text = "😀 Председатель: УЧЁТ   погрешности выполнен.\nОтвет: Расчёт приведён в приложении.\nПрисутствовали: 15. За — 12, против: 2, недействительных бюллетеней: 1.";
        var result = TranscriptChecks.compare(text, "Учёт погрешности выполнен.", "Расчёт приведён в приложении.", 15, 12, 2, 1);
        assertThat(result).hasSize(6).allMatch(r -> r.status().equals("FOUND"));
        assertThat(result).allSatisfy(r -> assertThat(r.fragments()).isNotEmpty().allSatisfy(f ->
                assertThat(text.substring(f.start(), f.end())).isEqualTo(f.quote())));
        assertThat(result.getFirst().fragments().getFirst().quote()).isEqualTo("УЧЁТ   погрешности выполнен.");
    }
    @Test void contextExcerptsKeepWholeSupplementaryCharactersAtBothBoundaries() {
        String text = "😀" + "x".repeat(58) + " За: 2" + "y".repeat(59) + "😀";
        var result = TranscriptChecks.compare(text, "", "", null, 2, null, null);
        var fragment = result.stream().filter(r -> r.key().equals("meeting.forVotes")).findFirst().orElseThrow().fragments().getFirst();
        assertThat(fragment.start()).isZero(); assertThat(fragment.end()).isEqualTo(text.length());
        assertThat(fragment.quote()).isEqualTo(text.substring(fragment.start(), fragment.end()));
        assertThat(fragment.quote().codePoints()).noneMatch(cp -> cp >= Character.MIN_SURROGATE && cp <= Character.MAX_SURROGATE);
    }
    @Test void flagsDifferentNumbersAndKeepsParaphrasesForHumanReview() {
        var result = TranscriptChecks.compare("За: 11. Против — 3. Ответ: расчёт представлен в приложении.",
                "Указано ограничение модели.", "Расчёт приведён в приложении.", 15, 12, 2, 1);
        assertThat(result).filteredOn(r -> r.key().equals("meeting.forVotes")).singleElement().satisfies(r -> assertThat(r.status()).isEqualTo("CONFLICT"));
        assertThat(result).filteredOn(r -> r.key().startsWith("meeting.responses")).allMatch(r -> r.status().equals("REQUIRES_REVIEW"));
        assertThat(result).filteredOn(r -> r.key().equals("meeting.invalidVotes")).singleElement().satisfies(r -> assertThat(r.status()).isEqualTo("INSUFFICIENT_DATA"));
    }
    @Test void multipleBallotContextsAreAmbiguousEvenWhenOneMatches() {
        var result = TranscriptChecks.compare("Тайное: за — 12. Открытое: за — 15.", "", "", null, 12, 2, 1);
        assertThat(result).filteredOn(r -> r.key().equals("meeting.forVotes")).singleElement().satisfies(r -> {
            assertThat(r.status()).isEqualTo("REQUIRES_REVIEW"); assertThat(r.fragments()).hasSize(2);
        });
        assertThat(result).filteredOn(r -> r.key().equals("meeting.present")).singleElement().satisfies(r -> assertThat(r.recordedValue()).isEmpty());
    }
    @Test void unrelatedUnlabelledNumbersAndSubstringsAreNotVotes() {
        var result = TranscriptChecks.compare("Показатели: 12, 2, 1. База 12. Противоречий 2. Защит 12.", "", "", null, 12, 2, 1);
        assertThat(result).filteredOn(r -> r.key().endsWith("Votes")).allMatch(r -> r.status().equals("INSUFFICIENT_DATA"));
    }
}
