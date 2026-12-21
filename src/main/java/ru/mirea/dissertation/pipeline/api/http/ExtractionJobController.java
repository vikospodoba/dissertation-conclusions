package ru.mirea.dissertation.pipeline.api.http;
import java.io.IOException;
import java.util.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import ru.mirea.dissertation.pipeline.application.api.ExtractionJobs;
import ru.mirea.dissertation.documents.application.api.ExtractDocuments;
@RestController
@RequestMapping("/api/v1/defenses/{defenseId}/extraction-jobs")
final class ExtractionJobController {
    private final ExtractionJobs jobs;
    ExtractionJobController(ExtractionJobs jobs){this.jobs=jobs;}
    @PostMapping(consumes="multipart/form-data") ResponseEntity<?> enqueue(@PathVariable UUID defenseId,@RequestPart("files") List<MultipartFile> files,@RequestPart("manifest") Manifest manifest)throws IOException{
        if(files.isEmpty()||files.size()>40||manifest.documents()==null||manifest.documents().isEmpty()||manifest.documents().size()>40)throw new IllegalArgumentException("Нужно от 1 до 40 файлов и документов");
        var used=new HashSet<Integer>();var inputs=new ArrayList<ExtractDocuments.Input>();
        for(var entry:manifest.documents()){
            if(entry==null||entry.fileIndex()==null||entry.fileIndex()<0||entry.fileIndex()>=files.size())throw new IllegalArgumentException("Некорректный fileIndex");
            var file=files.get(entry.fileIndex());used.add(entry.fileIndex());
            inputs.add(new ExtractDocuments.Input(file.getOriginalFilename(),entry.kind(),file.getBytes(),entry.fromPage()==null?1:entry.fromPage(),entry.toPage()==null?1000:entry.toPage(),entry.ocr()));
        }
        if(used.size()!=files.size())throw new IllegalArgumentException("Каждый файл должен быть указан в manifest");
        var job=jobs.enqueue(defenseId,manifest.requestKey(),manifest.expectedSnapshotId(),inputs,manifest.retainedDocumentIds());
        return ResponseEntity.accepted().header(HttpHeaders.CACHE_CONTROL,"no-store").body(job);
    }
    @GetMapping("/{jobId}") Object find(@PathVariable UUID defenseId,@PathVariable UUID jobId){return jobs.find(defenseId,jobId);}
    @GetMapping Object list(@PathVariable UUID defenseId){return jobs.list(defenseId);}
    @PostMapping("/{jobId}/retry") Object retry(@PathVariable UUID defenseId,@PathVariable UUID jobId){return jobs.retry(defenseId,jobId);}
    @ExceptionHandler(NoSuchElementException.class) ProblemDetail missing(NoSuchElementException e){return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND,e.getMessage());}
    @ExceptionHandler(IllegalArgumentException.class) ProblemDetail invalid(IllegalArgumentException e){return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,e.getMessage());}
    @ExceptionHandler(IllegalStateException.class) ProblemDetail conflict(IllegalStateException e){return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,e.getMessage());}
    record Manifest(UUID requestKey,UUID expectedSnapshotId,List<Entry> documents,List<String> retainedDocumentIds){}
    record Entry(Integer fileIndex,String kind,Integer fromPage,Integer toPage,ExtractDocuments.OcrSupplement ocr){}
}
