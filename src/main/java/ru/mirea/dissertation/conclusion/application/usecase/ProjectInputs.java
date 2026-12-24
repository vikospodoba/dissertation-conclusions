package ru.mirea.dissertation.conclusion.application.usecase;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import ru.mirea.dissertation.conclusion.application.api.ConclusionProjects.*;
import ru.mirea.dissertation.conclusion.domain.PublicationRules;
import ru.mirea.dissertation.defense.application.api.DefenseResult;
import ru.mirea.dissertation.documents.application.api.CardCorrections;
import ru.mirea.dissertation.documents.application.api.DefenseExtractions;
import ru.mirea.dissertation.documents.application.api.ExtractDocuments;

final class ProjectInputs {
    private ProjectInputs() {}
    static final Map<String, String> LABELS = Map.ofEntries(
            Map.entry("applicant", "ФИО соискателя"), Map.entry("title", "Тема диссертации"),
            Map.entry("degree", "Искомая степень"), Map.entry("specialty", "Специальность"),
            Map.entry("council", "Шифр совета"), Map.entry("defenseDate", "Дата защиты"),
            Map.entry("workplace", "Место выполнения работы"), Map.entry("supervisor", "Руководитель или консультант"),
            Map.entry("novelty", "Научная новизна"), Map.entry("propositions", "Положения на защиту"),
            Map.entry("theoreticalSignificance", "Теоретическая значимость"), Map.entry("practicalSignificance", "Практическая значимость"),
            Map.entry("reliability", "Достоверность результатов"),
            Map.entry("publications", "Сведения о публикациях"), Map.entry("personalContribution", "Личный вклад"),
            Map.entry("assessment", "Итоговая оценка отзыва"), Map.entry("reviewAuthor", "Автор отзыва"),
            Map.entry("name", "ФИО"), Map.entry("academicTitle", "Учёное звание"), Map.entry("organization", "Организация"),
            Map.entry("position", "Должность"), Map.entry("author", "Автор"), Map.entry("date", "Дата"),
            Map.entry("role", "Роль"), Map.entry("remarks", "Замечания"), Map.entry("characterization", "Характеристика работы"),
            Map.entry("decisionKind", "Вид решения"), Map.entry("decisionDate", "Дата решения"), Map.entry("decisionNumber", "Номер решения"),
            Map.entry("opponents", "Официальные оппоненты"), Map.entry("leadingOrganization", "Ведущая организация"),
            Map.entry("reviewSignature", "Подпись и сведения об авторе отзыва"),
            Map.entry("reviewDegree", "Учёная степень автора отзыва"), Map.entry("reviewPosition", "Должность автора отзыва"), Map.entry("reviewDate", "Дата отзыва"), Map.entry("reviewOrganization", "Организация автора отзыва"));

    static List<Fact> collect(DefenseExtractions.Snapshot snapshot, CardCorrections.Result corrections, DefenseResult defense) {
        var facts = new ArrayList<Fact>();
        var docs = snapshot.card().documents();
        for (String field : List.of("applicant", "title", "degree", "specialty")) {
            var canonical = snapshot.card().canonicalFields().get(field);
            var sources = new ArrayList<Source>();
            if (canonical != null) for (var candidate : canonical.candidates()) {
                docs.stream().filter(d -> d.id().equals(candidate.documentId())).findFirst().ifPresent(doc -> {
                    var values = doc.fields().get(candidate.field());
                    if (values != null && candidate.evidenceIndex() >= 0 && candidate.evidenceIndex() < values.values().size())
                        sources.add(source(snapshot.id(), doc, values.values().get(candidate.evidenceIndex())));
                });
            }
            String key = "identity." + field;
            String original = corrections.originalValues().getOrDefault(key, "");
            facts.add(fact(key, label(field), corrections.values().getOrDefault(key, original), corrections.values().containsKey(key), sources));
        }
        for (String field : List.of("council", "defenseDate", "workplace", "supervisor")) {
            var sources = new ArrayList<Source>();
            var extractedValues = new ArrayList<String>();
            for (var doc : docs) {
                if (field.equals("supervisor") && !List.of("ABSTRACT", "DISSERTATION").contains(doc.kind())) continue;
                if (field.equals("workplace") && !List.of("ABSTRACT", "DISSERTATION", "ORGANIZATION_CONCLUSION").contains(doc.kind())) continue;
                var f = doc.fields().get(field);
                if (f != null) f.values().forEach(e -> { sources.add(source(snapshot.id(), doc, e)); extractedValues.add(e.value()); });
            }
            var values = extractedValues.stream().filter(v -> !v.isBlank()).map(v -> java.text.Normalizer.normalize(v, java.text.Normalizer.Form.NFKC)
                    .replace('\u00a0', ' ').replaceAll("\\s+", " ").strip().toLowerCase(Locale.ROOT)).distinct().toList();
            String fallback = field.equals("council") ? defense.councilCode() : field.equals("defenseDate") ? defense.scheduledDate().toString() : "";
            String correctionKey = "identity." + field;
            boolean manual = corrections.values().containsKey(correctionKey);
            String value = manual ? corrections.values().get(correctionKey) : values.size() == 1 ? extractedValues.stream().filter(v -> !v.isBlank()).findFirst().orElse("") : sources.isEmpty() ? fallback : "";
            facts.add(fact(field, label(field), value, manual || sources.isEmpty() && !fallback.isBlank(), sources));
            // Keep each candidate addressable when the aggregate is unresolved.
            if (List.of("workplace", "supervisor").contains(field)) for (var doc : docs) {
                var f = doc.fields().get(field);
                if (f != null) facts.add(fact("document." + doc.id() + "." + field, label(field) + " — " + doc.filename(),
                        String.join("\n", f.values().stream().map(ExtractDocuments.Evidence::value).distinct().toList()), false,
                        f.values().stream().map(e -> source(snapshot.id(), doc, e)).toList()));
            }
        }
        for (var doc : docs) {
            for (var entry : doc.fields().entrySet()) {
                String field = entry.getKey();
                if (List.of("applicant", "title", "degree", "specialty", "council", "defenseDate", "workplace", "supervisor").contains(field)) continue;
                String correctionKey = "review." + doc.id() + "." + field;
                String key = "document." + doc.id() + "." + field;
                var sources = entry.getValue().values().stream().map(e -> source(snapshot.id(), doc, e)).toList();
                String value = corrections.values().getOrDefault(correctionKey,
                        String.join("\n", entry.getValue().values().stream().map(ExtractDocuments.Evidence::value).distinct().toList()));
                facts.add(fact(key, label(field) + " — " + doc.filename() + " (" + doc.id() + ")", value, corrections.values().containsKey(correctionKey), sources));
            }
            if (doc.kind().endsWith("REVIEW")) for (String field : List.of("reviewAuthor", "reviewDegree", "reviewPosition", "reviewDate", "reviewOrganization", "assessment")) {
                String key = "document." + doc.id() + "." + field;
                if (facts.stream().noneMatch(f -> f.key().equals(key))) {
                    String override = corrections.values().getOrDefault("review." + doc.id() + "." + field, "");
                    facts.add(fact(key, label(field) + " — " + doc.filename(), override, !override.isBlank(), List.of()));
                }
            }
            for (var person : doc.participants()) for (var entry : person.fields().entrySet()) {
                String key = "participant." + person.id() + "." + entry.getKey();
                String original = corrections.originalValues().getOrDefault(key, "");
                facts.add(fact(key, "Участник (" + person.role() + "): " + (entry.getKey().equals("degree") ? "Учёная степень" : label(entry.getKey())),
                        corrections.values().getOrDefault(key, original), corrections.values().containsKey(key),
                        entry.getValue().values().stream().map(e -> source(snapshot.id(), doc, e)).toList()));
            }
        }
        return List.copyOf(facts);
    }
    static Fact fact(String key, String label, String value, boolean manual, List<Source> sources) {
        String signature = key.startsWith("identity.") || !key.contains(".") ? key : key.substring(key.lastIndexOf('.') + 1);
        String digest = hash(signature + "\n" + value + "\n" + sources.stream().map(s -> s.sha256() + ":" + s.page() + ":" + s.quote() + ":" + s.method()).sorted().toList());
        return new Fact(key, label, value, value, manual, false, digest, sources, "", null);
    }
    static Source source(UUID snapshot, ExtractDocuments.Document doc, ExtractDocuments.Evidence evidence) {
        return new Source(snapshot, doc.id(), doc.sha256(), doc.filename(), evidence.page(), evidence.quote(), evidence.method());
    }
    static String label(String field) {
        if (field.startsWith("passportPoint.")) return "Пункт паспорта " + field.substring(14);
        if (field.equals("passportSpecialty")) return "Специальность паспорта";
        if (field.equals("passportPoints")) return "Направления исследований паспорта";
        return field.startsWith("publication.") ? "Публикация "+field.substring(12) : field.startsWith("publicationCategory.") ? "Категория в источнике для публикации "+field.substring(20) : LABELS.getOrDefault(field, field);
    }
    static List<Publication> extractedPublications(List<Fact> facts,List<Publication> existing) {
        var candidates=facts.stream().filter(f->f.key().matches("document\\.[^.]+\\.publication\\.\\d+")&&!f.value().isBlank()).toList();
        var result=new ArrayList<Publication>();var seen=new HashSet<String>();
        for(var prior:existing) {
            // Entry numbers change after reparsing. Rebind only by a unique complete citation,
            // never because the same positional source key now names a different publication.
            var matches=candidates.stream().filter(f->PublicationRules.normalized(f.value().replaceFirst("^\\d+[.)]\\s*", ""))
                    .equals(PublicationRules.normalized(prior.citation()))).toList();
            String source=matches.size()==1?matches.getFirst().key():prior.sourceKey();
            result.add(new Publication(prior.id(),prior.citation(),prior.category(),source,prior.verified()&&source.equals(prior.sourceKey())));
            seen.add(PublicationRules.normalized(prior.citation()));
        }
        var existingSources=result.stream().map(Publication::sourceKey).collect(java.util.stream.Collectors.toSet());
        for(var f:facts)if(f.key().matches("document\\.[^.]+\\.publication\\.\\d+")&&!f.value().isBlank()&&!existingSources.contains(f.key())) {
            String citation=f.value().replaceFirst("^\\d+[.)]\\s*","");
            if(seen.add(PublicationRules.normalized(citation)))result.add(new Publication("extracted-"+hash(f.key()+citation).substring(0,20),citation,"OTHER",f.key(),false));
        }
        return List.copyOf(result);
    }
    static String hash(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
    static List<Section> initialSections(List<Fact> facts, List<ExtractDocuments.Document> documents) {
        var abstractIds = documents.stream().filter(d -> d.kind().equals("ABSTRACT")).map(ExtractDocuments.Document::id).toList();
        var nominationIds = documents.stream().flatMap(d -> d.participants().stream())
                .filter(p -> List.of("OPPONENT", "LEADING_ORGANIZATION").contains(p.role())).map(ExtractDocuments.Participant::id).toList();
        var sections = new ArrayList<Section>();
        sections.add(new Section("identity", "Сведения о защите", "", false, false, List.of()));
        for (String id : List.of("novelty", "theoreticalSignificance", "practicalSignificance", "reliability", "personalContribution", "opponents", "reviews", "evaluation")) {
            String title = switch (id) {
                case "theoreticalSignificance" -> "Теоретическая значимость";
                case "practicalSignificance" -> "Практическая значимость";
                case "reliability" -> "Достоверность результатов";
                case "opponents" -> "Выбор оппонентов и ведущей организации";
                case "reviews" -> "Обзор отзывов и замечаний";
                case "evaluation" -> "Вывод совета (вносится человеком)";
                default -> label(id);
            };
            var bases = facts.stream().filter(f -> f.key().endsWith("." + id) && !f.value().isBlank()).toList();
            // A missing named section is not a missing scientific result. Offer explicit result fragments
            // as candidate grounds without inventing a theoreticalSignificance field in the source card.
            if (id.equals("theoreticalSignificance") && bases.isEmpty()) bases = facts.stream()
                    .filter(f -> (f.key().endsWith(".novelty") || f.key().endsWith(".propositions")) && !f.value().isBlank()).toList();
            // Prefer the abstract for repeated scientific sections; the other document's values remain in the card.
            if (List.of("novelty", "theoreticalSignificance", "practicalSignificance", "reliability", "personalContribution").contains(id)) {
                var abstractBases = bases.stream().filter(f -> f.sources().stream().anyMatch(s -> abstractIds.contains(s.documentId()))).toList();
                if (!abstractBases.isEmpty()) bases = abstractBases;
            }
            if (id.equals("reviews")) bases = facts.stream().filter(f -> (f.key().endsWith(".remarks") || f.key().endsWith(".assessment")) && !f.value().isBlank()).toList();
            if (id.equals("opponents")) bases = facts.stream().filter(f -> (f.key().endsWith(".opponents") || f.key().endsWith(".leadingOrganization")
                    || nominationIds.stream().anyMatch(pid -> f.key().startsWith("participant." + pid + "."))) && !f.value().isBlank()).toList();
            String text = String.join("\n\n", bases.stream().map(Fact::value).toList());
            // Source extracts are explicitly a draft. Council evaluations are never synthesized.
            sections.add(new Section(id, title, text, false, false, bases.stream().map(Fact::key).toList()));
        }
        return List.copyOf(sections);
    }
}
