package ru.mirea.dissertation.documents.api.http;

import java.io.IOException;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import ru.mirea.dissertation.documents.application.api.ReadUploadedText;

@RestController
@RequestMapping("/api/v1/document-text")
final class DocumentTextController {
    private final ReadUploadedText reader;
    DocumentTextController(ReadUploadedText reader) { this.reader = reader; }
    @PostMapping(value="/docx",consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    ResponseEntity<TextResponse> docx(@RequestPart("file") MultipartFile file) throws IOException {
        if (file.getSize() > 5 * 1024 * 1024) throw new IllegalArgumentException("DOCX должен быть не больше 5 МБ");
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new TextResponse(reader.docx(file.getOriginalFilename(),file.getBytes())));
    }
    @ExceptionHandler(IllegalArgumentException.class)
    ProblemDetail invalid(IllegalArgumentException e) { return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,e.getMessage()); }
    record TextResponse(String text) {}
}
