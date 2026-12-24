package ru.mirea.dissertation.documents.application.usecase;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import ru.mirea.dissertation.documents.application.api.ExtractDocuments;
import ru.mirea.dissertation.documents.application.port.ReadDocument;
import ru.mirea.dissertation.documents.domain.ExtractionMap;
import ru.mirea.dissertation.documents.domain.ReviewRemarks;
import ru.mirea.dissertation.documents.domain.IdentityResolver;
import ru.mirea.dissertation.documents.domain.ParticipantTable;

@Service
public class ExtractDocumentsService implements ExtractDocuments {
    private final ReadDocument reader;
    public ExtractDocumentsService(ReadDocument reader) { this.reader = reader; }

    @Override public Card extract(List<Input> inputs) {
        return card(readInputs(inputs, 0));
    }
    private List<Document> readInputs(List<Input> inputs, int offset) {
        if (inputs.isEmpty() || inputs.size() > 40) throw new IllegalArgumentException("Нужно от 1 до 40 файлов");
        var documents = new ArrayList<Document>();
        // A collection of reviews may reference the same PDF many times. Read/OCR it once per request.
        var originals = new LinkedHashMap<String, ReadDocument.Result>();
        for (Input input : inputs) {
            if (input.kind() == null || !ExtractionMap.KINDS.contains(input.kind())) throw new IllegalArgumentException("Неизвестный вид документа: " + input.kind());
            if (input.fromPage() < 1 || input.toPage() < input.fromPage()) throw new IllegalArgumentException("Некорректный диапазон страниц");
            byte[] content = input.content();
            String hash = sha256(content);
            var original = originals.computeIfAbsent(hash, ignored -> reader.read(content));
            documents.add(extractOne(input, "doc-" + (offset + documents.size() + 1), hash, original));
        }
        return List.copyOf(documents);
    }
    @Override public Card extend(Card source, List<String> retainedDocumentIds, List<Input> additions) {
        if (retainedDocumentIds == null || new java.util.HashSet<>(retainedDocumentIds).size() != retainedDocumentIds.size()
                || retainedDocumentIds.stream().anyMatch(id -> source.documents().stream().noneMatch(d -> d.id().equals(id))))
            throw new IllegalArgumentException("Проверьте список сохраняемых документов");
        if (additions == null || retainedDocumentIds.size() + additions.size() > 40)
            throw new IllegalArgumentException("Новая версия может содержать не более 40 документов");
        int offset = source.documents().stream().mapToInt(d -> d.id().matches("doc-\\d+") ? Integer.parseInt(d.id().substring(4)) : 0).max().orElse(0);
        var merged = new ArrayList<>(source.documents().stream().filter(d -> retainedDocumentIds.contains(d.id())).toList());
        merged.addAll(readInputs(additions, offset));
        return card(merged);
    }
    @Override public Card reanalyze(Card source) {
        var documents=new ArrayList<Document>();
        for(var doc:source.documents()) {
            var pages=doc.pages().stream().map(p->new ReadDocument.Page(p.number(),p.text(),p.issue()==null?"":p.issue(),p.method())).toList();
            var read=new ReadDocument.Result(pages,doc.status().equals("UNREADABLE")?"Исходный файл не прочитан; повторное извлечение из сохранённого текста невозможно":"",
                    doc.reasons().stream().filter(r->!r.startsWith("Граница списка замечаний")&&!r.startsWith("Список публикаций прерывается")
                            &&!r.startsWith("Дата отзыва не установлена")&&!r.startsWith("Граница текстового раздела")).toList());
            documents.add(extractOne(new Input(doc.filename(),doc.kind(),new byte[0]),doc.id(),doc.sha256(),read));
        }
        return card(documents);
    }
    private Card card(List<Document> documents) {
        var sources = new ArrayList<IdentityResolver.Candidate>();
        for (var document : documents) document.fields().forEach((field, values) -> {
            for (int index = 0; index < values.values().size(); index++)
                sources.add(new IdentityResolver.Candidate(document.id(), document.kind(), field, index,
                        values.values().get(index).value(), ""));
        });
        var canonical = new LinkedHashMap<String, CanonicalField>();
        var conflicts = new LinkedHashMap<String, List<String>>();
        IdentityResolver.resolve(sources).forEach((field, result) -> {
            var identityDocuments = documents.stream().filter(d -> d.kind().equals("DISSERTATION") || d.kind().equals("ABSTRACT")
                    || field.equals("workplace") && d.kind().equals("ORGANIZATION_CONCLUSION")).toList();
            boolean incompleteIdentity = identityDocuments.isEmpty() || identityDocuments.stream().anyMatch(d -> !d.status().equals("READ"));
            String status = result.status().equals("NOT_FOUND") && incompleteIdentity ? "INSUFFICIENT_DATA" : result.status();
            canonical.put(field, new CanonicalField(status, result.suggestedValue(), IdentityResolver.VERSION,
                    result.candidates().stream().map(c -> new Candidate(c.documentId(), c.field(), c.evidenceIndex(),
                            c.value(), c.normalized())).toList()));
            if (result.status().equals("CONFLICT")) conflicts.put(field,
                    result.candidates().stream().map(IdentityResolver.Candidate::value).distinct().toList());
        });
        return new Card("PRELIMINARY_REQUIRES_REVIEW", List.copyOf(documents), conflicts,
                java.util.Collections.unmodifiableMap(canonical));
    }

    private Document extractOne(Input input, String id, String hash, ReadDocument.Result original) {
        var reasons = new ArrayList<String>();
        var read = input.ocr() != null && original.error().isEmpty()
                ? mergeOcr(input, original, reasons) : original;
        if (!read.error().isEmpty()) reasons.add(read.error());
        reasons.addAll(read.warnings());
        read.pages().stream().filter(p -> p.number() >= input.fromPage() && p.number() <= input.toPage())
                .filter(p -> !p.issue().isEmpty()).forEach(p -> reasons.add("Страница " + p.number() + ": " + p.issue()));
        if (!read.pages().isEmpty() && input.fromPage() > read.pages().size()) reasons.add("Диапазон вне документа");
        boolean readingIncomplete = !reasons.isEmpty();
        var remarks = new ArrayList<ReviewRemark>();
        if (ExtractionMap.fields(input.kind()).containsKey("remarks")) {
            var pages = read.pages().stream().filter(page -> page.number() >= input.fromPage() && page.number() <= input.toPage()).toList();
            var items = ReviewRemarks.extract(pages.stream()
                    .map(page -> new ReviewRemarks.Page(page.number(), page.text(), page.issue().isEmpty())).toList());
            for (var item : items) {
                var sources = item.sources().stream().map(source -> {
                    var page = pages.stream().filter(p -> p.number() == source.page()).findFirst().orElseThrow();
                    String quote = page.text().substring(source.start(), source.end());
                    return new Evidence(quote.replaceAll("\\s+", " ").trim(), page.number(), quote, source.start(), source.end(), page.method());
                }).toList();
                remarks.add(new ReviewRemark(id + "-remark-" + (remarks.size() + 1), item.number(),
                        item.incomplete() ? "PARTIAL" : "REQUIRES_REVIEW",
                        sources.stream().map(Evidence::value).collect(java.util.stream.Collectors.joining(" ")), sources));
            }
            if (items.stream().anyMatch(ReviewRemarks.Item::incomplete))
                reasons.add("Граница списка замечаний не подтверждена или есть разрыв страниц; проверьте полноту замечаний вручную");
        }
        var fields = new LinkedHashMap<String, Field>();
        if (input.kind().equals("SPECIALTY_PASSPORT")) {
            var pages = read.pages().stream().filter(p -> p.number() >= input.fromPage() && p.number() <= input.toPage()).toList();
            var passportPages = new ArrayList<>(pages.stream()
                    .map(p -> new ru.mirea.dissertation.documents.domain.PassportPoints.Page(p.number(), p.text(), p.issue().isEmpty())).toList());
            if (!pages.isEmpty() && read.pages().stream().anyMatch(p -> p.number() > input.toPage()))
                passportPages.add(new ru.mirea.dissertation.documents.domain.PassportPoints.Page(pages.getLast().number() + 1, "", false));
            var points = ru.mirea.dissertation.documents.domain.PassportPoints.extract(passportPages);
            for (var point : points) {
                var evidence = point.spans().stream().map(s -> {
                    var page = pages.stream().filter(p -> p.number() == s.page()).findFirst().orElseThrow();
                    String quote = page.text().substring(s.start(), s.end());
                    return new Evidence(quote.replaceAll("\\s+", " ").trim(), s.page(), quote, s.start(), s.end(), page.method());
                }).toList();
                String key = "passportPoint." + point.number();
                var prior = fields.get(key);
                if (prior != null) { var combined = new ArrayList<>(prior.values()); combined.addAll(evidence); evidence = List.copyOf(combined); }
                fields.put(key, new Field(point.partial() || prior != null ? "требуется ручная проверка" : "найдено", evidence));
            }
            if (points.isEmpty()) fields.put("passportPoints", new Field("не найдено", List.of()));
        }
        ExtractionMap.fields(input.kind()).forEach((key, regex) -> {
            var values = new ArrayList<Evidence>();
            if (key.equals("remarks") && !remarks.isEmpty()) {
                remarks.forEach(remark -> values.addAll(remark.sources()));
                fields.put(key, new Field("найдено", values));
                return;
            }
            var pattern = Pattern.compile(regex, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE | Pattern.UNICODE_CHARACTER_CLASS);
            // Capitalization is significant for names and uppercase cover titles.
            if (key.equals("applicant") || key.equals("title") || key.equals("author")) pattern = Pattern.compile(regex);
            for (var page : read.pages()) {
                if (page.number() < input.fromPage() || page.number() > input.toPage()) continue;
                if ((input.kind().equals("DISSERTATION") || input.kind().equals("ABSTRACT"))
                        && List.of("applicant", "title", "degree", "specialty").contains(key) && page.number() != 1) continue;
                if (!page.issue().isEmpty()) continue;
                var matcher = pattern.matcher(page.text());
                if (List.of("DISSERTATION", "ABSTRACT").contains(input.kind()) && List.of("title", "applicant").contains(key)) {
                    int end = ExtractionMap.coverIdentityEnd(page.text());
                    int start = key.equals("title") ? Math.min(ExtractionMap.titleRegionStart(page.text()), end) : 0;
                    matcher.region(start, end);
                }
                while (matcher.find()) {
                    if (key.equals("passportSpecialty")) {
                        boolean afterDirections = read.pages().stream().filter(p -> p.number() < page.number())
                                .anyMatch(p -> p.text().toLowerCase(java.util.Locale.ROOT).matches("(?s).*направления\\s+(?:научных\\s+)?исследований.*"))
                                || page.text().substring(0, matcher.start()).toLowerCase(java.util.Locale.ROOT).matches("(?s).*направления\\s+(?:научных\\s+)?исследований.*");
                        if (afterDirections) continue;
                    }
                    if (key.equals("title") && matcher.start() < ExtractionMap.titleRegionStart(page.text())) continue;
                    int start = key.equals("supervisor") ? matcher.start("value") : matcher.start();
                    int end = key.equals("supervisor") ? matcher.end("value") : matcher.end();
                    String quote = page.text().substring(start, end);
                    values.add(new Evidence(quote.replaceAll("\\s+", " ").trim(), page.number(), quote, start, end, page.method()));
                }
            }
            fields.put(key, new Field(values.isEmpty() ? (reasons.isEmpty() ? "не найдено" : "требуется ручная проверка") : "найдено", List.copyOf(values)));
        });
        if (List.of("COMMISSION_DECISION", "ACCEPTANCE_DECISION").contains(input.kind())) {
            // Requisites belong to the document header, not to legislation quoted in its body.
            for (String key : List.of("decisionDate", "decisionNumber")) {
                var evidence = new ArrayList<Evidence>();
                for (var page : read.pages()) {
                    if (page.number() != 1 || page.number() < input.fromPage() || !page.issue().isEmpty()) continue;
                    for (var span : ru.mirea.dissertation.documents.domain.DecisionHeader.extract(page.text(), key)) {
                        String quote = page.text().substring(span.start(), span.end());
                        evidence.add(new Evidence(quote.replaceAll("\\s+", " ").trim(), page.number(), quote, span.start(), span.end(), page.method()));
                    }
                }
                fields.put(key, new Field(evidence.isEmpty() ? (readingIncomplete ? "требуется ручная проверка" : "не найдено") : "найдено", List.copyOf(evidence)));
            }
        }
        if (List.of("DISSERTATION", "ABSTRACT", "ORGANIZATION_CONCLUSION").contains(input.kind())) {
            var pages = read.pages().stream().filter(p -> p.number() >= input.fromPage() && p.number() <= input.toPage()).toList();
            var passages = ru.mirea.dissertation.documents.domain.SectionPassages.extract(pages.stream()
                    .map(p -> new ru.mirea.dissertation.documents.domain.SectionPassages.Page(p.number(), p.text(), p.issue().isEmpty())).toList());
            var keys = input.kind().equals("ORGANIZATION_CONCLUSION") ? List.of("personalContribution")
                    : List.of("novelty", "propositions", "theoreticalSignificance", "practicalSignificance", "reliability", "personalContribution");
            for (String key : keys) {
                var matching = passages.stream().filter(p -> p.field().equals(key)).toList();
                var evidence = matching.stream().flatMap(p -> p.spans().stream()).map(span -> {
                    var page = pages.stream().filter(p -> p.number() == span.page()).findFirst().orElseThrow();
                    String quote = page.text().substring(span.start(), span.end());
                    return new Evidence(quote.replaceAll("\\s+", " ").trim(), page.number(), quote, span.start(), span.end(), page.method());
                }).toList();
                boolean incomplete = matching.stream().anyMatch(ru.mirea.dissertation.documents.domain.SectionPassages.Passage::incomplete);
                fields.put(key, new Field(incomplete || evidence.isEmpty() && readingIncomplete ? "требуется ручная проверка"
                        : evidence.isEmpty() ? "не найдено" : "найдено", evidence));
                if (incomplete) reasons.add("Граница текстового раздела «" + key + "» не подтверждена; проверьте полноту фрагмента вручную");
            }
        }
        if (List.of("SUPERVISOR_REVIEW", "OPPONENT_REVIEW", "LEADING_ORGANIZATION_REVIEW", "ABSTRACT_REVIEW", "DISSERTATION_REVIEW").contains(input.kind())) {
            var details = new LinkedHashMap<String, List<Evidence>>();
            for (String key : List.of("reviewAuthor", "reviewDate", "reviewSignature", "reviewOrganization", "reviewDegree", "reviewPosition")) details.put(key, new ArrayList<>());
            for (var page : read.pages()) {
                if (page.number() < input.fromPage() || page.number() > input.toPage() || !page.issue().isEmpty()) continue;
                for (var value : ru.mirea.dissertation.documents.domain.ReviewDetails.extract(page.text())) {
                    String quote = page.text().substring(value.start(), value.end());
                    details.get(value.field()).add(new Evidence(quote.replaceAll("\\s+", " ").trim(), page.number(),
                            quote, value.start(), value.end(), page.method()));
                }
            }
            details.forEach((key, values) -> fields.put(key, new Field(values.isEmpty() ? (reasons.isEmpty() ? "не найдено" : "требуется ручная проверка") : "найдено", values)));
            if(details.get("reviewDate").isEmpty()&&(!fields.get("date").values().isEmpty()||!details.get("reviewSignature").isEmpty())) {
                fields.put("reviewDate",new Field("требуется ручная проверка",List.of()));
                reasons.add("Дата отзыва не установлена однозначно: дата подписи, согласия или заверения не назначается датой отзыва автоматически");
            }
        }
        if(input.kind().equals("ABSTRACT")) {
            var pages=read.pages().stream().filter(p->p.number()>=input.fromPage()&&p.number()<=input.toPage()).toList();
            var publications=ru.mirea.dissertation.documents.domain.PublicationList.extract(pages.stream()
                    .map(p->new ru.mirea.dissertation.documents.domain.PublicationList.Page(p.number(),p.text(),p.issue().isEmpty())).toList());
            int index=0;
            for(var item:publications) {
                index++;
                for(var entry:Map.of("publication."+index,item.sources(),"publicationCategory."+index,item.category()).entrySet()) {
                    var evidence=entry.getValue().stream().map(span->{var page=pages.stream().filter(p->p.number()==span.page()).findFirst().orElseThrow();
                        String quote=page.text().substring(span.start(),span.end());return new Evidence(quote.replaceAll("\\s+"," ").trim(),span.page(),quote,span.start(),span.end(),page.method());}).toList();
                    fields.put(entry.getKey(),new Field(item.partial()?"требуется ручная проверка":evidence.isEmpty()?"не найдено":"найдено",evidence));
                }
            }
            if(publications.stream().anyMatch(ru.mirea.dissertation.documents.domain.PublicationList.Item::partial))reasons.add("Список публикаций прерывается непрочитанной страницей; проверьте продолжение вручную");
        }
        // Extraction is deliberately candidate based, never an approved official conclusion.
        var participants = new ArrayList<Participant>();
        String role = "";
        if (input.kind().equals("PARTICIPANTS")) for (var page : read.pages()) {
            if (page.number() < input.fromPage() || page.number() > input.toPage() || !page.issue().isEmpty()) {
                role = ""; // Never carry an identity through an unreadable or excluded page.
                continue;
            }
            var parsed = ParticipantTable.parse(page.text(), role);
            role = parsed.endingRole();
            if (parsed.unresolvedNames() > 0) {
                readingIncomplete = true;
                reasons.add("Страница " + page.number() + ": не удалось разобрать ФИО в " + parsed.unresolvedNames()
                        + " строках сведений об участниках; проверьте распознавание по оригиналу");
            }
            for (var person : parsed.participants()) {
                var personFields = new LinkedHashMap<String, Field>();
                person.fields().forEach((key, span) -> {
                    String quote = page.text().substring(span.start(), span.end());
                    String value = ParticipantTable.value(key, quote);
                    personFields.put(key, new Field(value.isBlank() ? "не найдено" : "найдено", value.isBlank() ? List.of()
                            : List.of(new Evidence(value, page.number(), quote, span.start(), span.end(), page.method()))));
                });
                participants.add(new Participant(id + "-participant-" + (participants.size() + 1), person.role(),
                        "REQUIRES_REVIEW", java.util.Collections.unmodifiableMap(personFields)));
            }
        }
        return new Document(id, input.filename(), hash, input.kind(),
                !read.error().isEmpty() ? "UNREADABLE" : readingIncomplete ? "PARTIAL" : "READ",
                true, List.copyOf(reasons), java.util.Collections.unmodifiableMap(fields),
                read.pages().stream().filter(p -> p.number() >= input.fromPage() && p.number() <= input.toPage())
                        .map(p -> new PageText(p.number(), p.text(), p.issue(), p.method())).toList(), List.copyOf(participants), remarks);
    }

    private ReadDocument.Result mergeOcr(Input input, ReadDocument.Result original, List<String> reasons) {
        var supplement = input.ocr();
        if (!input.filename().equals(supplement.filename()))
            throw new IllegalArgumentException("Имя PDF не совпадает с filename в OcrFiles JSON");
        if (supplement.totalPages() != original.pages().size())
            throw new IllegalArgumentException("Число страниц PDF не совпадает с totalPages в OcrFiles JSON");
        if (supplement.sourceSha256() != null && !supplement.sourceSha256().isBlank()) {
            if (!sha256(input.content()).equalsIgnoreCase(supplement.sourceSha256()))
                throw new IllegalArgumentException("SHA-256 PDF не совпадает с источником OCR");
        } else {
            reasons.add("OcrFiles JSON не содержит sourceSha256: соответствие оригиналу подтверждено только именем и числом страниц; нужна ручная проверка");
        }
        var imported = new LinkedHashMap<Integer, String>();
        for (var page : supplement.pages()) {
            if (page.pageNumber() < 1 || page.pageNumber() > supplement.totalPages()
                    || page.text() == null || imported.putIfAbsent(page.pageNumber(), page.text()) != null)
                throw new IllegalArgumentException("Некорректная или повторяющаяся страница OcrFiles JSON");
        }
        var merged = new ArrayList<ReadDocument.Page>();
        for (var page : original.pages()) {
            String text = imported.get(page.number());
            if (text == null || page.issue().isEmpty()) { merged.add(page); continue; }
            String issue = "";
            if (text.contains("<!-- OCR failed") || text.contains("[BLANK_PAGE]")) {
                issue = "OcrFiles сообщил об ошибке OCR или пустой странице; нужна ручная проверка";
            } else {
                // Preserve offsets and line breaks while excluding generated image descriptions.
                var matcher = Pattern.compile("(?:IMAGE_?|КАРТИНКА_?)\\{\\{\\{(?:[^\\r\\n]*?\\}{2,3}|[^\\r\\n]*)").matcher(text);
                text = matcher.replaceAll(match -> {
                    var masked = new StringBuilder();
                    for (int i = 0; i < match.group().length(); i++) {
                        char character = match.group().charAt(i);
                        masked.append(character == '\r' || character == '\n' ? character : ' ');
                    }
                    return masked.toString();
                });
                if (text.chars().filter(Character::isLetter).count() < 25 || text.indexOf('\uFFFD') >= 0)
                    issue = "Недостаточно читаемого текста OcrFiles; нужна ручная проверка";
            }
            merged.add(new ReadDocument.Page(page.number(), text, issue, "OCRFILES_TRANSCRIPTION"));
        }
        return new ReadDocument.Result(List.copyOf(merged), original.error());
    }

    private static String sha256(byte[] bytes) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); }
        catch (NoSuchAlgorithmException e) { throw new IllegalStateException("SHA-256 unavailable", e); }
    }
}
