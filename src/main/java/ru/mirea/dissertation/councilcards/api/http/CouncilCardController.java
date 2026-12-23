package ru.mirea.dissertation.councilcards.api.http;
import java.util.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import ru.mirea.dissertation.councilcards.application.api.CouncilCards;
@RestController @RequestMapping("/api/v1/council-cards")
final class CouncilCardController {
    private final CouncilCards cards;CouncilCardController(CouncilCards cards){this.cards=cards;}
    record Generate(UUID snapshotId,int expectedVersion,String actor){}
    record Change(String key,String value,boolean confirmed,String applicability,List<CouncilCards.Source> sources){}
    record Edit(int expectedVersion,String actor,boolean reviewListComplete,boolean publicationListComplete,List<Change> changes){}
    record Add(int expectedVersion,String group,String actor){}
    record Remove(int expectedVersion,String group,String instance,String actor){}
    @GetMapping("/profile") CouncilCards.Profile profile(){return cards.profile();}
    @GetMapping("/samples") List<CouncilCards.Sample> samples(){return cards.samples();}
    @GetMapping("/{id}") CouncilCards.Card current(@PathVariable UUID id){return cards.current(id);}
    @GetMapping("/{id}/history") List<CouncilCards.Card> history(@PathVariable UUID id){return cards.history(id);}
    @GetMapping("/{id}/checks") List<CouncilCards.Finding> checks(@PathVariable UUID id){return cards.checks(id);}
    @PostMapping("/{id}/generate") CouncilCards.Card generate(@PathVariable UUID id,@RequestBody Generate g){return cards.generate(id,g.snapshotId(),g.expectedVersion(),g.actor());}
    @PutMapping("/{id}") CouncilCards.Card save(@PathVariable UUID id,@RequestBody Edit e){return cards.save(id,new CouncilCards.Edit(e.expectedVersion(),e.actor(),e.reviewListComplete(),e.publicationListComplete(),e.changes()==null?null:e.changes().stream().map(c->new CouncilCards.Change(c.key(),c.value(),c.confirmed(),c.applicability(),c.sources())).toList()));}
    @PostMapping("/{id}/records") CouncilCards.Card add(@PathVariable UUID id,@RequestBody Add a){return cards.addRecord(id,a.expectedVersion(),a.group(),a.actor());}
    @PostMapping("/{id}/scientific-sections") CouncilCards.Card sections(@PathVariable UUID id,@RequestBody Add a){return cards.importSections(id,a.expectedVersion(),a.actor());}
    @PostMapping("/{id}/exclude-record") CouncilCards.Card exclude(@PathVariable UUID id,@RequestBody Remove a){return cards.removeRecord(id,a.expectedVersion(),a.group(),a.instance(),a.actor());}
    @GetMapping("/{id}/versions/{version}/document") ResponseEntity<byte[]> docx(@PathVariable UUID id,@PathVariable int version){return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=DS-24.2.326.02-v"+version+".docx").contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.wordprocessingml.document")).body(cards.docx(id,version));}
    @ExceptionHandler(NoSuchElementException.class) ResponseEntity<Map<String,String>> missing(NoSuchElementException e){return ResponseEntity.status(404).body(Map.of("message",e.getMessage()));}
    @ExceptionHandler(IllegalArgumentException.class) ResponseEntity<Map<String,String>> invalid(IllegalArgumentException e){return ResponseEntity.badRequest().body(Map.of("message",e.getMessage()));}
    @ExceptionHandler(IllegalStateException.class) ResponseEntity<Map<String,String>> conflict(IllegalStateException e){return ResponseEntity.status(409).body(Map.of("message",e.getMessage()));}
}
