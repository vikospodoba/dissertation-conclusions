package ru.mirea.dissertation.templates.application.usecase;
import java.security.*;
import java.time.Instant;
import java.util.*;
import org.springframework.stereotype.Service;
import ru.mirea.dissertation.templates.application.api.TemplateCatalog;
import ru.mirea.dissertation.templates.application.port.*;
@Service
final class TemplateCatalogService implements TemplateCatalog {
    private final TemplateRepository repository;private final TemplateFile files;
    TemplateCatalogService(TemplateRepository repository,TemplateFile files){this.repository=repository;this.files=files;}
    public Entry upload(String filename,byte[] content,String degree,String council,String actor,String approval){
        var entry=entry(filename,content,degree,council,actor,approval);repository.save(entry,content);return entry;
    }
    private Entry entry(String filename,byte[] content,String degree,String council,String actor,String approval){
        if(filename==null||!filename.toLowerCase(Locale.ROOT).endsWith(".docx")||filename.length()>300||content==null||content.length>5*1024*1024)throw new IllegalArgumentException("Нужен DOCX-шаблон до 5 МБ");
        if(degree==null||!List.of("CANDIDATE","DOCTOR").contains(degree))throw new IllegalArgumentException("Укажите степень шаблона");
        if(actor==null||actor.isBlank()||actor.length()>200||council==null||council.length()>100||approval==null||approval.length()>2000)throw new IllegalArgumentException("Проверьте автора, совет и основание утверждения шаблона");
        try{
            var entry=new Entry(UUID.randomUUID(),filename,HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content)),degree,council.trim(),actor.trim(),Instant.now(),approval,files.inspect(content));
            return entry;
        }catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
    public Entry publish(Definition d,String filename,byte[] bytes){
        Objects.requireNonNull(d,"Укажите описание шаблона");
        if(d.code()==null||!d.code().matches("[A-Za-z0-9_-]{1,80}")||d.expectedVersion()<0||d.expectedVersion()==Integer.MAX_VALUE)
            throw new IllegalArgumentException("Укажите код серии и ожидаемую версию");
        if(d.level()==null||!List.of("NORMATIVE","UNIVERSITY","COUNCIL").contains(d.level())||d.validFrom()==null||d.validTo()!=null&&d.validTo().isBefore(d.validFrom()))
            throw new IllegalArgumentException("Проверьте уровень и период действия шаблона");
        var previous=list().stream().filter(e->e.code().equals(d.code())).max(Comparator.comparingInt(Entry::version)).orElse(null);
        if((previous==null?0:previous.version())!=d.expectedVersion())throw new IllegalStateException("Серия шаблонов изменилась. Обновите каталог.");
        if(previous!=null&&(!previous.level().equals(d.level())||!previous.degree().equals(d.degree())||!previous.council().equals(d.council()==null?"":d.council().trim())))
            throw new IllegalArgumentException("Степень, совет и уровень серии неизменны; создайте другую серию");
        Entry parent=d.parentId()==null?null:find(d.parentId());
        if(d.level().equals("NORMATIVE")?parent!=null:parent==null||!parent.level().equals(d.level().equals("UNIVERSITY")?"NORMATIVE":"UNIVERSITY"))
            throw new IllegalArgumentException("Иерархия: нормативный образец → университет → совет. Укажите точную редакцию родителя");
        boolean councilLevel=d.level().equals("COUNCIL");
        if(d.council()==null||councilLevel&&d.council().isBlank()||!councilLevel&&!d.council().isBlank())throw new IllegalArgumentException("Шифр совета задаётся только для уровня совета");
        java.time.LocalDate end=d.validTo();
        var required=new LinkedHashSet<String>();
        if(parent!=null){
            if(!parent.degree().equals(d.degree())||d.validFrom().isBefore(parent.validFrom())||parent.validTo()!=null&&d.validFrom().isAfter(parent.validTo()))
                throw new IllegalArgumentException("Степень и начало действия должны соответствовать родителю");
            if(parent.validTo()!=null){if(end==null)end=parent.validTo();else if(end.isAfter(parent.validTo()))throw new IllegalArgumentException("Дочерняя версия не может действовать дольше родителя");}
            required.addAll(parent.requiredPlaceholders());
            if(bytes==null||bytes.length==0){bytes=original(parent.id());filename=parent.filename();}
        }
        var basic=entry(filename,bytes,d.degree(),d.council(),d.actor(),d.approvalBasis());
        if(d.requiredPlaceholders()!=null&&d.requiredPlaceholders().size()>200)throw new IllegalArgumentException("До 200 обязательных меток");
        if(d.requiredPlaceholders()==null)required.addAll(basic.placeholders());else required.addAll(d.requiredPlaceholders());
        if(required.size()>200||required.contains(null)||!basic.placeholders().containsAll(required))throw new IllegalArgumentException("В DOCX отсутствуют обязательные метки родителя или текущего уровня");
        var result=new Entry(basic.id(),basic.filename(),basic.sha256(),basic.degree(),basic.council(),basic.actor(),basic.createdAt(),basic.approvalBasis(),basic.placeholders(),
                d.code(),d.expectedVersion()+1,d.level(),d.parentId(),d.validFrom(),end,List.copyOf(required));
        repository.append(result,bytes,d.expectedVersion());return result;
    }
    public List<Entry> chain(UUID id){
        var result=new ArrayList<Entry>();var seen=new HashSet<UUID>();
        for(Entry entry=find(id);entry!=null;entry=entry.parentId()==null?null:find(entry.parentId())){
            if(result.size()>=3||!seen.add(entry.id()))throw new IllegalStateException("Нарушена иерархия шаблонов");result.add(entry);
        }
        return List.copyOf(result.reversed());
    }
    public List<Issue> eligibility(UUID id,String degree,String council,java.time.LocalDate date){
        var issues=new ArrayList<Issue>();
        for(var e:chain(id)){
            if(!e.degree().equals(degree))issues.add(new Issue("DEGREE","Шаблон "+e.code()+" относится к другой степени"));
            if(!e.council().isBlank()&&!e.council().equals(council))issues.add(new Issue("COUNCIL","Шаблон относится к другому совету"));
            if(date==null||e.validFrom()!=null&&date.isBefore(e.validFrom())||e.validTo()!=null&&date.isAfter(e.validTo()))issues.add(new Issue("PERIOD","Шаблон "+e.code()+" не действует на дату защиты"));
            if(e.approvalBasis().isBlank())issues.add(new Issue("APPROVAL","Не указано основание утверждения: "+(e.code().isBlank()?e.filename():e.code()+" / "+e.version())));
        }
        return List.copyOf(issues);
    }
    public List<Entry> list(){return repository.list();}
    public Entry find(UUID id){return repository.find(id).orElseThrow(()->new NoSuchElementException("Шаблон не найден"));}
    public byte[] original(UUID id){find(id);return repository.original(id);}
    public byte[] fill(UUID id,Map<String,String> values,List<String> annotations,String versionLabel){return files.fill(original(id),values,annotations,versionLabel);}
}
