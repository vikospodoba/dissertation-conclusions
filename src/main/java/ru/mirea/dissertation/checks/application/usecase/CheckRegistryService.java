package ru.mirea.dissertation.checks.application.usecase;

import java.time.*;
import java.util.*;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;
import ru.mirea.dissertation.checks.application.api.CheckRegistry;
import ru.mirea.dissertation.checks.application.port.RegistryRepository;
import ru.mirea.dissertation.checks.domain.RegistryRule;

@Service
final class CheckRegistryService implements CheckRegistry {
    private final RegistryRepository repository;private final JsonMapper json;
    CheckRegistryService(RegistryRepository repository,JsonMapper json){this.repository=repository;this.json=json;}
    public Version publish(Publish c){
        Objects.requireNonNull(c,"Укажите реестр");
        if(c.code()==null||!c.code().matches("[A-Za-z0-9_-]{1,80}")||c.expectedVersion()<0||c.expectedVersion()==Integer.MAX_VALUE)throw new IllegalArgumentException("Проверьте код и ожидаемую версию реестра");
        text(c.title(),300,true);text(c.actor(),200,true);text(c.approvalBasis(),4000,false);text(c.council(),100,false);text(c.specialty(),100,false);
        if(c.degree()==null||!Set.of("ANY","CANDIDATE","DOCTOR").contains(c.degree())||c.validFrom()==null||c.validTo()!=null&&c.validTo().isBefore(c.validFrom()))throw new IllegalArgumentException("Проверьте степень и период действия");
        if(!c.specialty().isBlank()&&!c.specialty().matches("[0-9]{1,2}\\.[0-9]{1,2}\\.[0-9]{1,2}"))throw new IllegalArgumentException("Специальность: только шифр, например 2.2.6");
        if(c.rules()==null||c.rules().size()>100||c.publications()==null||c.voting()==null)throw new IllegalArgumentException("Нужны правила проверок, публикаций и голосования; до 100 проверок");
        var ids=new HashSet<String>();
        for(var r:c.rules()){
            if(r==null||r.code()==null||!r.code().matches("[A-Za-z0-9_-]{1,80}")||!ids.add(r.code()))throw new IllegalArgumentException("Коды проверок должны быть уникальными");
            text(r.label(),300,true);text(r.basis(),4000,true);domain(r).validate();
        }
        var p=c.publications();
        if(p.minimumPublications()!=null&&(p.minimumPublications()<0||p.minimumPublications()>1000)||p.rules().size()>50)throw new IllegalArgumentException("Проверьте минимум и число правил публикаций");
        ids.clear();
        for(var r:p.rules()){
            if(r==null||r.id()==null||!r.id().matches("[A-Za-z0-9_-]{1,80}")||!ids.add(r.id())||r.minimum()!=null&&(r.minimum()<0||r.minimum()>1000))throw new IllegalArgumentException("Проверьте коды и минимумы публикаций");
            text(r.label(),300,true);text(r.basis(),4000,true);text(r.applicabilityReason(),4000,true);
            if(r.applicability()==null||!Set.of("APPLIES","NOT_APPLICABLE","UNKNOWN").contains(r.applicability())||r.categories().size()>50||new HashSet<>(r.categories()).size()!=r.categories().size()
                    ||r.categories().stream().anyMatch(v->!v.matches("[A-Z][A-Z0-9_]{0,39}")))throw new IllegalArgumentException("Проверьте категории и применимость публикаций");
        }
        var v=c.voting();fraction(v.quorumNumerator(),v.quorumDenominator());fraction(v.voteNumerator(),v.voteDenominator());
        var draft=new Version(UUID.randomUUID(),c.code(),c.expectedVersion()+1,c.title().strip(),c.actor().strip(),Instant.now(),c.approvalBasis().strip(),c.validFrom(),c.validTo(),c.degree(),c.council().strip(),c.specialty().strip(),c.rules(),p,v,"");
        String hash;
        try{hash=HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(draft)));}
        catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}
        var result=new Version(draft.id(),draft.code(),draft.version(),draft.title(),draft.actor(),draft.createdAt(),draft.approvalBasis(),draft.validFrom(),draft.validTo(),draft.degree(),draft.council(),draft.specialty(),draft.rules(),p,v,hash);
        repository.append(result,c.expectedVersion());return result;
    }
    public List<Version> list(){return repository.list();}
    public Version find(UUID id){return repository.find(id).orElseThrow(()->new NoSuchElementException("Версия реестра не найдена"));}
    public List<String> applicability(Version v,Context c){
        var issues=new ArrayList<String>();
        if(!v.degree().equals("ANY")&&!v.degree().equals(c.degree()))issues.add("Реестр предназначен для другой степени");
        if(!v.council().isBlank()&&!v.council().equals(c.council()))issues.add("Реестр предназначен для другого совета");
        if(!v.specialty().isBlank()&&!v.specialty().equals(RegistryRule.normalize(c.specialty(),"SPECIALTY_CODE")))issues.add("Шифр специальности отсутствует или не соответствует реестру");
        if(c.date()==null||c.date().isBefore(v.validFrom())||v.validTo()!=null&&c.date().isAfter(v.validTo()))issues.add("Реестр не действует на дату защиты");
        return List.copyOf(issues);
    }
    public List<Result> evaluate(Version v,Context c){
        var result=new ArrayList<Result>();String ref=v.code()+"/v"+v.version()+"/"+v.sha256();
        var scope=applicability(v,c);
        if(!scope.isEmpty())return List.of(new Result("REGISTRY_SCOPE",v.title(),"INSUFFICIENT_DATA",String.join("; ",scope),true,List.of(),List.of(),ref,v.approvalBasis()));
        if(v.approvalBasis().isBlank())result.add(new Result("REGISTRY_APPROVAL",v.title(),"INSUFFICIENT_DATA","Укажите основание утверждения новой редакцией реестра",true,List.of(),List.of(),ref,""));
        var values=c.facts().stream().map(f->new RegistryRule.Value(f.key(),f.value(),f.confirmed())).toList();
        var kinds=new HashSet<String>();c.documents().forEach(d->kinds.add(d.kind()));
        for(var r:v.rules()){
            var rule=domain(r);var fields=new LinkedHashSet<String>();var inputs=new ArrayList<Observation>();
            RegistryRule.Outcome outcome;
            if(r.type().equals("SOURCE_AGREEMENT")){
                var docs=c.documents().stream().filter(d->r.documentKinds().isEmpty()||r.documentKinds().contains(d.kind())).toList();
                inputs.addAll(c.originalValues().stream().filter(o->o.field().equals(r.sourceField())&&(r.documentKinds().isEmpty()||r.documentKinds().contains(o.kind()))).toList());
                outcome=rule.evaluate(values,inputs.stream().map(o->new RegistryRule.Original(o.documentId(),o.kind(),o.value())).toList(),kinds);
                if(docs.stream().anyMatch(d->inputs.stream().noneMatch(o->o.documentId().equals(d.id()))))outcome=new RegistryRule.Outcome("INSUFFICIENT_DATA","В одном из сравниваемых документов поле не найдено");
                c.facts().stream().filter(f->f.sources().stream().anyMatch(s->inputs.stream().anyMatch(o->o.documentId().equals(s.documentId())&&o.quote().equals(s.quote())))).forEach(f->fields.add(f.key()));
                if(outcome.status().equals("FAIL")){
                    var choices=c.facts().stream().filter(f->fields.contains(f.key())&&f.manual()&&f.confirmed()&&f.confirmedAt()!=null&&!f.confirmedBy().isBlank())
                            .filter(f->inputs.stream().anyMatch(o->Objects.equals(RegistryRule.normalize(o.value(),r.normalization()),RegistryRule.normalize(f.value(),r.normalization())))).toList();
                    if(!choices.isEmpty()&&choices.stream().map(f->RegistryRule.normalize(f.value(),r.normalization())).distinct().count()==1)
                        outcome=new RegistryRule.Outcome("PASS","Исходные различия сохранены. Выбрано вручную: «"+choices.getFirst().value()+"», "+choices.getFirst().confirmedBy()+", "+choices.getFirst().confirmedAt());
                }
            }else{
                c.facts().stream().filter(f->rule.matches(f.key())||r.type().equals("FIELD_EQUAL")&&f.key().equals(r.rightFactKey())).forEach(f->{fields.add(f.key());inputs.addAll(f.sources());});
                outcome=rule.evaluate(values,List.of(),kinds);
            }
            result.add(new Result(r.code(),r.label(),outcome.status(),outcome.message(),r.blocking(),List.copyOf(fields),inputs.stream().distinct().toList(),ref,r.basis()));
        }
        return List.copyOf(result);
    }
    private static RegistryRule domain(Rule r){return new RegistryRule(r.type(),r.factKey(),r.rightFactKey(),r.sourceField(),r.documentKinds(),r.normalization(),r.minimum(),r.maximum(),r.optional());}
    private static void text(String v,int max,boolean required){if(v==null||v.length()>max||required&&v.isBlank()||v.codePoints().anyMatch(c->c<32&&c!=9&&c!=10&&c!=13))throw new IllegalArgumentException("Проверьте названия, основания и область действия реестра");}
    private static void fraction(int n,int d){if(n<1||d<1||n>d||d>1000)throw new IllegalArgumentException("Порог голосования — дробь от 0 до 1");}
}
