package ru.mirea.dissertation.checks.api.http;
import java.time.LocalDate;
import java.util.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import ru.mirea.dissertation.checks.application.api.CheckRegistry;
@RestController @RequestMapping("/api/v1/check-registry")
final class CheckRegistryController {
    private final CheckRegistry registry;
    CheckRegistryController(CheckRegistry registry){this.registry=registry;}
    @GetMapping ResponseEntity<?> list(){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(registry.list());}
    @GetMapping("/{id}") Object find(@PathVariable UUID id){return registry.find(id);}
    @PostMapping Object publish(@RequestBody PublishRequest c){
        if(c.expectedVersion()==null||c.rules()==null||c.publications()==null||c.publications().rules()==null||c.voting()==null)throw new IllegalArgumentException("Неполное описание реестра");
        var p=c.publications();var v=c.voting();
        return registry.publish(new CheckRegistry.Publish(c.code(),c.expectedVersion(),c.title(),c.actor(),c.approvalBasis(),c.validFrom(),c.validTo(),c.degree(),c.council(),c.specialty(),
                c.rules().stream().map(r->new CheckRegistry.Rule(r.code(),r.label(),r.type(),r.factKey(),r.rightFactKey(),r.sourceField(),r.documentKinds(),r.normalization(),r.minimum(),r.maximum(),r.basis(),r.blocking(),r.optional())).toList(),
                new CheckRegistry.PublicationPolicy(p.minimumPublications(),p.rules().stream().map(r->new CheckRegistry.PublicationRule(r.id(),r.label(),r.categories(),r.minimum(),r.applicability(),r.applicabilityReason(),r.basis())).toList()),
                new CheckRegistry.Voting(v.quorumNumerator(),v.quorumDenominator(),v.voteNumerator(),v.voteDenominator())));
    }
    @ExceptionHandler(IllegalStateException.class) ProblemDetail conflict(IllegalStateException e){return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,e.getMessage());}
    @ExceptionHandler({IllegalArgumentException.class,NullPointerException.class}) ProblemDetail invalid(RuntimeException e){return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,e.getMessage()==null?"Проверьте поля реестра":e.getMessage());}
    @ExceptionHandler(NoSuchElementException.class) ProblemDetail missing(NoSuchElementException e){return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND,e.getMessage());}
    record RuleRequest(String code,String label,String type,String factKey,String rightFactKey,String sourceField,List<String> documentKinds,String normalization,Long minimum,Long maximum,String basis,boolean blocking,boolean optional){}
    record PublicationRequest(String id,String label,List<String> categories,Integer minimum,String applicability,String applicabilityReason,String basis){}
    record PublicationPolicyRequest(Integer minimumPublications,List<PublicationRequest> rules){}
    record VotingRequest(int quorumNumerator,int quorumDenominator,int voteNumerator,int voteDenominator){}
    record PublishRequest(String code,Integer expectedVersion,String title,String actor,String approvalBasis,LocalDate validFrom,LocalDate validTo,String degree,String council,String specialty,
                          List<RuleRequest> rules,PublicationPolicyRequest publications,VotingRequest voting){}
}
