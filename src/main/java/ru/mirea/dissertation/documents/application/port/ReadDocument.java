package ru.mirea.dissertation.documents.application.port;

import java.util.List;

public interface ReadDocument {
    Result read(byte[] content);
    record Page(int number, String text, String issue, String method) {
        public Page(int number, String text, String issue) { this(number, text, issue, "PDF_TEXT"); }
    }
    record Result(List<Page> pages, String error, List<String> warnings) {
        public Result(List<Page> pages, String error) { this(pages,error,List.of()); }
        public Result { pages=List.copyOf(pages);warnings=List.copyOf(warnings); }
    }
}
