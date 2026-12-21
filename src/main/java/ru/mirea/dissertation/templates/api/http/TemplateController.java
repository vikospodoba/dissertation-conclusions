package ru.mirea.dissertation.templates.api.http;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import ru.mirea.dissertation.templates.application.api.TemplateCatalog;
@RestController @RequestMapping("/api/v1/conclusion-templates")
final class TemplateController {
    private final TemplateCatalog templates;
    TemplateController(TemplateCatalog templates){this.templates=templates;}
    @GetMapping Object list(){return templates.list();}
    @GetMapping("/{id}/chain") Object chain(@PathVariable UUID id){return templates.chain(id);}
    @PostMapping(value="/versions",consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    Object publish(@RequestPart("definition") DefinitionRequest d,@RequestPart(value="file",required=false) MultipartFile file)throws IOException{
        if(file!=null&&file.getSize()>5*1024*1024)throw new IllegalArgumentException("Шаблон должен быть до 5 МБ");
        if(d.expectedVersion()==null)throw new IllegalArgumentException("Укажите ожидаемую версию серии");
        return templates.publish(new TemplateCatalog.Definition(d.code(),d.expectedVersion(),d.level(),d.parentId(),d.degree(),d.council(),
                d.validFrom(),d.validTo(),d.actor(),d.approvalBasis(),d.requiredPlaceholders()),file==null?null:file.getOriginalFilename(),file==null?null:file.getBytes());
    }
    @PostMapping(consumes="multipart/form-data") Object upload(@RequestPart("file") MultipartFile file,@RequestParam String degree,
            @RequestParam(defaultValue="")String council,@RequestParam String actor,@RequestParam(defaultValue="")String approvalBasis)throws IOException{
        if(file.getSize()>5*1024*1024)throw new IllegalArgumentException("Шаблон должен быть до 5 МБ");
        return templates.upload(file.getOriginalFilename(),file.getBytes(),degree,council,actor,approvalBasis);
    }
    @GetMapping("/{id}/original") ResponseEntity<byte[]> original(@PathVariable UUID id){var entry=templates.find(id);return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION,ContentDisposition.attachment().filename(entry.filename(),StandardCharsets.UTF_8).build().toString())
            .contentType(MediaType.APPLICATION_OCTET_STREAM).body(templates.original(id));}
    @ExceptionHandler(IllegalArgumentException.class) ProblemDetail invalid(IllegalArgumentException e){return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,e.getMessage());}
    @ExceptionHandler(NoSuchElementException.class) ProblemDetail missing(NoSuchElementException e){return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND,e.getMessage());}
    @ExceptionHandler(IllegalStateException.class) ProblemDetail conflict(IllegalStateException e){return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,e.getMessage());}
    record DefinitionRequest(String code,Integer expectedVersion,String level,UUID parentId,String degree,String council,
                             java.time.LocalDate validFrom,java.time.LocalDate validTo,String actor,String approvalBasis,List<String> requiredPlaceholders){}
}
