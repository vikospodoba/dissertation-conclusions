package ru.mirea.dissertation.documents.application.api;

import java.util.List;
import java.util.Map;

public interface ExtractDocuments {
    Card extract(List<Input> documents);
    Card reanalyze(Card card);
    Card extend(Card source, List<String> retainedDocumentIds, List<Input> additions);

    record Input(String filename, String kind, byte[] content, int fromPage, int toPage, OcrSupplement ocr) {
        public Input(String filename, String kind, byte[] content, int fromPage, int toPage) {
            this(filename, kind, content, fromPage, toPage, null);
        }
        public Input(String filename, String kind, byte[] content) { this(filename, kind, content, 1, 1000); }
        public Input {
            if (filename == null || filename.isBlank()) throw new IllegalArgumentException("Нужно имя исходного файла");
            content = content.clone();
        }
        @Override public byte[] content() { return content.clone(); }
    }
    record OcrPage(int pageNumber, String text) {}
    record OcrSupplement(String filename, int totalPages, String sourceSha256, List<OcrPage> pages) {
        public OcrSupplement { pages = List.copyOf(pages); }
    }
    record Evidence(String value, int page, String quote, int start, int end, String method) {}
    record Field(String status, List<Evidence> values) {
        public Field { values = List.copyOf(values); }
    }
    record PageText(int number, String text, String issue, String method) {}
    record ReviewRemark(String id, int number, String status, String text, List<Evidence> sources) {
        public ReviewRemark { sources = List.copyOf(sources); }
    }
    record Participant(String id, String role, String status, Map<String, Field> fields) {
        public Participant { fields = java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap<>(fields)); }
    }
    record Candidate(String documentId, String field, int evidenceIndex, String value, String normalized) {}
    record CanonicalField(String status, String suggestedValue, String ruleVersion, List<Candidate> candidates) {
        public CanonicalField { candidates = List.copyOf(candidates); }
    }
    record Document(String id, String filename, String sha256, String kind, String status,
                    boolean manualReview, List<String> reasons, Map<String, Field> fields,
                    List<PageText> pages, List<Participant> participants, List<ReviewRemark> remarks) {
        public Document(String id, String filename, String sha256, String kind, String status,
                        boolean manualReview, List<String> reasons, Map<String, Field> fields,
                        List<PageText> pages, List<Participant> participants) {
            this(id, filename, sha256, kind, status, manualReview, reasons, fields, pages, participants, List.of());
        }
        public Document {
            reasons = List.copyOf(reasons);
            fields = java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap<>(fields));
            pages = List.copyOf(pages);
            participants = List.copyOf(participants);
            // Snapshots stored before structured remarks have no remarks property.
            remarks = remarks == null ? List.of() : List.copyOf(remarks);
        }
    }
    record Card(String status, List<Document> documents, Map<String, List<String>> conflicts,
                Map<String, CanonicalField> canonicalFields) {
        public Card {
            documents = List.copyOf(documents);
            var conflictCopy = new java.util.LinkedHashMap<String, List<String>>();
            conflicts.forEach((key, values) -> conflictCopy.put(key, List.copyOf(values)));
            conflicts = java.util.Collections.unmodifiableMap(conflictCopy);
            canonicalFields = java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap<>(canonicalFields));
        }
    }
}
