package ru.mirea.dissertation.councilcards.application.usecase;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;
import java.util.function.Function;
import java.util.regex.Pattern;
import ru.mirea.dissertation.councilcards.application.api.CouncilCards.*;
import ru.mirea.dissertation.documents.application.api.DefenseExtractions.Snapshot;
import ru.mirea.dissertation.documents.application.api.ExtractDocuments;

/** Projects source evidence into the supplied field definitions; never invents missing facts. */
final class CouncilCardAssembler {
    private final Profile profile;
    CouncilCardAssembler(Profile profile){this.profile=profile;}
    List<Cell> assemble(Snapshot snapshot,Card previous,String actor){
        var candidates=new LinkedHashMap<String,List<Candidate>>();var names=new LinkedHashMap<String,String>();
        for(var f:profile.fields()) if(!repeated(f.code())) candidates.put(f.code()+":default",new ArrayList<>());
        put(candidates,"F001:default",snapshot.defenseId().toString(),List.of());
        put(candidates,"F002:default",profile.councilCode(),List.of());
        for(var doc:snapshot.card().documents()){
            Function<String,List<Candidate>> values=key->from(snapshot,doc,doc.fields(),key);
            if(Set.of("DISSERTATION","ABSTRACT").contains(doc.kind())){
                map(candidates,values,"F008","degree");map(candidates,values,"F011","title");map(candidates,values,"F036","workplace");
                for(var c:values.apply("applicant")){
                    var m=Pattern.compile("^([А-ЯЁ][а-яё-]+|[А-ЯЁ]{2,})\\s+([А-ЯЁ][а-яё-]+|[А-ЯЁ]{2,})(?:\\s+([А-ЯЁ][а-яё-]+|[А-ЯЁ]{2,}))?$").matcher(c.value().strip().replaceAll("\\s+"," "));
                    if(m.matches())for(int i=1;i<=3;i++)if(m.group(i)!=null)put(candidates,"F0"+(21+i)+":default",m.group(i),c.sources());
                }
                for(var c:values.apply("specialty")){
                    var m=Pattern.compile("^([1-5]\\.\\d{1,2}\\.\\d{1,2})\\.?\\s*[—–-]?\\s*(.*)$",Pattern.DOTALL).matcher(c.value().strip());
                    if(m.matches()){put(candidates,"F012:default",m.group(1),c.sources());if(!m.group(2).isBlank())put(candidates,"F013:default",m.group(2),c.sources());}
                }
                map(candidates,values,"F085","propositions");map(candidates,values,"F086","results");map(candidates,values,"F091","implementation");
                // Grounds for composed paragraphs are retained, but do not become a council statement automatically.
                map(candidates,values,"F088","novelty");map(candidates,values,"F089","theoreticalSignificance");
                map(candidates,values,"F090","practicalSignificance");map(candidates,values,"F092","reliability");map(candidates,values,"F093","personalContribution");
            }
            if(doc.kind().equals("ORGANIZATION_CONCLUSION")){map(candidates,values,"F036","organization");map(candidates,values,"F093","personalContribution");}
            if(doc.kind().equals("COMMISSION_DECISION")){map(candidates,values,"F014","decisionDate");map(candidates,values,"F015","decisionNumber");}
            if(doc.kind().equals("ACCEPTANCE_DECISION")){map(candidates,values,"F016","decisionDate");map(candidates,values,"F017","decisionNumber");map(candidates,values,"F018","defenseDate");map(candidates,values,"F002","council");}
            if(doc.kind().equals("APPLICANT_STATEMENT")||doc.kind().equals("EDUCATION")){
                Map.of("F026","citizenship","F027","birthDate","F028","graduationYear","F029","educationOrganization","F030","educationDirection","F031","qualification","F032","postgraduate","F033","exams","F034","employment","F035","applicantPosition").forEach((code,key)->map(candidates,values,code,key));
            }
            if(doc.kind().equals("IMPLEMENTATION_ACT"))map(candidates,values,"F091","implementation");
            for(var p:doc.participants()){
                String instance="person-"+fingerprint(p.role()+"|"+p.fields().getOrDefault("name",new ExtractDocuments.Field("",List.of())).values().stream().map(ExtractDocuments.Evidence::value).toList());
                boolean leading=p.role().contains("LEADING");
                var ids=leading?List.of("F047","F048","F049","F050"):range(38,46);
                for(String code:ids){candidates.computeIfAbsent(code+":"+instance,x->new ArrayList<>());names.put(instance,p.role()+" · "+p.id());}
                if(!leading)put(candidates,"F038:"+instance,p.role(),List.of());
                var pairs=leading?Map.of("F047","organization"):Map.of("F039","name","F040","degree","F041","academicTitle","F042","organization","F044","position");
                pairs.forEach((code,key)->from(snapshot,doc,p.fields(),key).forEach(c->put(candidates,code+":"+instance,c.value(),c.sources())));
            }
            if(Set.of("SUPERVISOR_REVIEW","OPPONENT_REVIEW","LEADING_ORGANIZATION_REVIEW","ABSTRACT_REVIEW","DISSERTATION_REVIEW").contains(doc.kind())){
                String instance="review-"+fingerprint(doc.sha256()+"|"+doc.kind()+"|"+doc.pages().stream().map(ExtractDocuments.PageText::number).toList());
                for(String code:range(51,62))candidates.computeIfAbsent(code+":"+instance,x->new ArrayList<>());
                names.put(instance,doc.filename());put(candidates,"F051:"+instance,instance,List.of());put(candidates,"F052:"+instance,doc.kind(),List.of());
                Map.of("F053","reviewDate","F054","reviewAuthor","F056","reviewOrganization","F057","reviewPosition","F058","reviewDegree","F059","assessment","F062","remarks").forEach((code,key)->values.apply(key).forEach(c->put(candidates,code+":"+instance,c.value(),c.sources())));
                // Structured remarks keep their distinct source passages in one review record.
                for(var remark:doc.remarks())for(var e:remark.sources())put(candidates,"F062:"+instance,remark.text(),List.of(source(snapshot,doc,e)));
            }
            for(var entry:doc.fields().entrySet())if(entry.getKey().matches("publication\\.\\d+")){
                String instance="publication-"+fingerprint(entry.getValue().values().stream().map(ExtractDocuments.Evidence::value).toList().toString());
                for(String code:range(66,75))candidates.computeIfAbsent(code+":"+instance,x->new ArrayList<>());
                names.put(instance,"Публикация "+entry.getKey().substring(12));
                var fragments=values.apply(entry.getKey());
                put(candidates,"F066:"+instance,fragments.stream().map(Candidate::value).reduce((a,b)->a+"\n"+b).orElse(""),fragments.stream().flatMap(c->c.sources().stream()).distinct().toList());
                values.apply(entry.getKey().replace("publication.","publicationCategory.")).forEach(c->put(candidates,"F068:"+instance,c.value(),c.sources()));
            }
        }
        // Empty record groups are explicit: absence of records is never mistaken for a complete empty list.
        for(var group:List.of(range(38,46),range(47,50),range(51,62),range(66,75)))if(candidates.keySet().stream().noneMatch(k->k.startsWith(group.getFirst()+":")))for(String code:group)candidates.put(code+":empty",new ArrayList<>());
        var old=new HashMap<String,Cell>();if(previous!=null)previous.cells().forEach(c->old.put(c.key(),c));
        var result=new ArrayList<Cell>();
        candidates.forEach((key,found)->{
            String code=key.substring(0,4),instance=key.substring(5);var f=field(code);var distinct=merge(found);
            String fp=fingerprint(distinct.toString()),input=distinct.size()==1&&!f.method().equals("Составить")?distinct.getFirst().value():"";
            var before=old.remove(key);
            boolean retain=before!=null&&before.fingerprint().equals(fp);
            result.add(new Cell(key,code,instance,names.getOrDefault(instance,""),retain?before.value():input,input,retain?before.candidates():distinct,
                    retain&&before.manual(),retain&&before.confirmed(),retain?before.applicability():f.requirement().equals("У")?"UNKNOWN":"YES",fp,retain?before.actor():actor,Instant.now(),false));
            if(before!=null&&!retain&&(before.manual()||before.confirmed()))result.add(detach(before));
        });
        old.values().stream().filter(c->c.manual()||c.confirmed()||c.detached()).map(CouncilCardAssembler::detach).forEach(result::add);
        return result;
    }
    static Cell detach(Cell c){return new Cell(c.key().startsWith("old-")?c.key():"old-"+UUID.randomUUID()+":"+c.key(),c.code(),c.instance(),c.instanceLabel(),c.value(),c.inputValue(),c.candidates(),c.manual(),false,c.applicability(),c.fingerprint(),c.actor(),c.savedAt(),true);}
    Field field(String code){return profile.fields().stream().filter(f->f.code().equals(code)).findFirst().orElseThrow();}
    static List<String> range(int a,int b){var r=new ArrayList<String>();for(int i=a;i<=b;i++)r.add(String.format("F%03d",i));return r;}
    static boolean repeated(String code){int n=Integer.parseInt(code.substring(1));return n>=38&&n<=62||n>=66&&n<=75;}
    static List<Candidate> merge(List<Candidate> found){var grouped=new LinkedHashMap<String,List<Source>>();found.forEach(c->grouped.computeIfAbsent(c.value(),k->new ArrayList<>()).addAll(c.sources()));return grouped.entrySet().stream().map(e->new Candidate(e.getKey(),e.getValue().stream().distinct().toList())).toList();}
    private static void map(Map<String,List<Candidate>> out,Function<String,List<Candidate>> values,String code,String key){values.apply(key).forEach(c->put(out,code+":default",c.value(),c.sources()));}
    private static void put(Map<String,List<Candidate>> out,String key,String value,List<Source> sources){if(value!=null&&!value.isBlank())out.computeIfAbsent(key,k->new ArrayList<>()).add(new Candidate(value,sources));}
    private static List<Candidate> from(Snapshot s,ExtractDocuments.Document d,Map<String,ExtractDocuments.Field> fields,String key){return fields.getOrDefault(key,new ExtractDocuments.Field("",List.of())).values().stream().map(e->new Candidate(e.value(),List.of(source(s,d,e)))).toList();}
    private static Source source(Snapshot s,ExtractDocuments.Document d,ExtractDocuments.Evidence e){return new Source(s.id(),d.id(),d.sha256(),d.filename(),e.page(),e.quote(),e.method(),d.pages().stream().filter(p->p.number()==e.page()).map(p->Objects.toString(p.issue(),"")).findFirst().orElse(""));}
    static String fingerprint(String text){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));}catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}}
}
