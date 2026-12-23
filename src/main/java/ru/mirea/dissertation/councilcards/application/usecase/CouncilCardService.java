package ru.mirea.dissertation.councilcards.application.usecase;

import java.time.Instant;
import java.util.*;
import org.springframework.stereotype.Service;
import ru.mirea.dissertation.councilcards.application.api.CouncilCards;
import ru.mirea.dissertation.councilcards.application.port.*;
import ru.mirea.dissertation.defense.application.api.GetDefenseUseCase;
import ru.mirea.dissertation.documents.application.api.DefenseExtractions;
import ru.mirea.dissertation.templates.application.api.TemplateCatalog;
import ru.mirea.dissertation.conclusion.application.api.ConclusionProjects;

@Service
final class CouncilCardService implements CouncilCards {
    private final CouncilBundle bundle;private final CouncilCardRepository repository;private final DefenseExtractions documents;
    private final GetDefenseUseCase defenses;private final TemplateCatalog templates;private final CouncilCardAssembler assembler;
    private final ConclusionProjects projects;
    CouncilCardService(CouncilBundle bundle,CouncilCardRepository repository,DefenseExtractions documents,GetDefenseUseCase defenses,TemplateCatalog templates,ConclusionProjects projects){
        this.bundle=bundle;this.repository=repository;this.documents=documents;this.defenses=defenses;this.templates=templates;this.projects=projects;this.assembler=new CouncilCardAssembler(bundle.profile());
    }
    public Profile profile(){return bundle.profile();}
    public List<Sample> samples(){return bundle.samples();}
    public Card current(UUID id){validateDefense(id);return repository.current(id).orElseThrow(()->new NoSuchElementException("Карточка по карте полей ещё не создана"));}
    public List<Card> history(UUID id){validateDefense(id);return repository.history(id);}
    public Card generate(UUID id,UUID snapshotId,int expected,String actor){
        validateDefense(id);actor=actor(actor);var snapshot=documents.latest(id).orElseThrow(()->new IllegalArgumentException("Сначала загрузите документы защиты"));
        if(!snapshot.id().equals(snapshotId))throw new IllegalStateException("Выбрана устаревшая версия документов");
        var old=repository.current(id).orElse(null);if((old==null?0:old.version())!=expected)throw new IllegalStateException("Карточка изменилась. Обновите страницу.");
        UUID templateId=installTemplate(actor);boolean same=old!=null&&old.snapshotId().equals(snapshotId)&&old.mapVersion().equals(profile().version());
        if(same&&templateId.equals(old.templateId()))return old;
        return repository.append(new Card(id,snapshotId,expected+1,profile().version(),actor,Instant.now(),templateId,same&&old.reviewListComplete(),same&&old.publicationListComplete(),same?old.cells():assembler.assemble(snapshot,old,actor)),expected);
    }
    private UUID installTemplate(String actor){
        String hash=hashBytes(bundle.template());
        return templates.list().stream().filter(t->profile().councilCode().equals(t.council())&&hash.equals(t.sha256())).map(TemplateCatalog.Entry::id).findFirst()
                .orElseGet(()->templates.upload("Shablon_DS_24.2.326.02-working.docx",bundle.template(),profile().degree(),profile().councilCode(),actor,"").id());
    }
    private static String hashBytes(byte[] content){try{return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(content));}catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}}
    public Card save(UUID id,Edit edit){
        Objects.requireNonNull(edit,"Нужны изменения");var before=current(id);requireCurrent(before,edit.expectedVersion());String actor=actor(edit.actor());
        var changes=new HashMap<String,Change>();for(var change:Objects.requireNonNull(edit.changes(),"Нужен список полей")){
            if(change==null||change.key()==null||changes.put(change.key(),change)!=null)throw new IllegalArgumentException("Повторяется ключ поля");
            if(!Set.of("YES","NO","UNKNOWN").contains(change.applicability()))throw new IllegalArgumentException("Неизвестная применимость");
            if(change.value()==null||change.value().length()>50000)throw new IllegalArgumentException("Слишком длинное значение поля");
        }
        var snapshot=documents.find(id,before.snapshotId()).orElseThrow();var cells=new ArrayList<Cell>();
        for(var c:before.cells()){
            var change=changes.remove(c.key());if(change==null){cells.add(c);continue;}
            if(Set.of("F001","F051","F063","F064","F077","F078","F079").contains(c.code())&&!change.value().strip().equals(c.value()))throw new IllegalArgumentException("Системное или расчётное поле нельзя менять вручную");
            if(c.detached()&&change.confirmed())throw new IllegalArgumentException("Старое значение нельзя подтверждать для нового комплекта");
            if(!assembler.field(c.code()).requirement().equals("У")&&!change.applicability().equals("YES"))throw new IllegalArgumentException("Применимость задаётся только для условных полей");
            var candidates=new ArrayList<>(c.candidates());
            if(change.sources()!=null&&!change.sources().isEmpty()){
                var sources=new ArrayList<Source>();
                for(var s:change.sources()){
                    var doc=snapshot.card().documents().stream().filter(d->d.id().equals(s.documentId())).findFirst().orElseThrow(()->new IllegalArgumentException("Источник не из текущего комплекта"));
                    var page=doc.pages().stream().filter(p->p.number()==s.page()).findFirst().orElseThrow(()->new IllegalArgumentException("Страница не найдена"));
                    if(s.quote()==null||s.quote().isBlank()||!page.text().contains(s.quote()))throw new IllegalArgumentException("Точная цитата отсутствует на выбранной странице");
                    sources.add(new Source(snapshot.id(),doc.id(),doc.sha256(),doc.filename(),page.number(),s.quote(),page.method(),page.issue()));
                }
                candidates.add(new Candidate(change.value().strip(),sources));
            }
            String value=change.value().strip();boolean changed=!value.equals(c.value())||c.confirmed()!=change.confirmed()||!c.applicability().equals(change.applicability())||candidates.size()!=c.candidates().size();
            cells.add(changed?new Cell(c.key(),c.code(),c.instance(),c.instanceLabel(),value,c.inputValue(),CouncilCardAssembler.merge(candidates),!value.equals(c.inputValue()),change.confirmed(),change.applicability(),c.fingerprint(),actor,Instant.now(),c.detached()):c);
        }
        if(!changes.isEmpty())throw new IllegalArgumentException("Неизвестные ключи полей");
        // Counts remain unknown until the operator explicitly declares each list complete.
        calculate(cells,edit.reviewListComplete(),edit.publicationListComplete(),actor);
        return repository.append(new Card(id,before.snapshotId(),before.version()+1,before.mapVersion(),actor,Instant.now(),before.templateId(),edit.reviewListComplete(),edit.publicationListComplete(),cells),before.version());
    }
    public Card addRecord(UUID id,int expected,String group,String actor){
        var before=current(id);requireCurrent(before,expected);actor=actor(actor);List<String> codes=switch(group){case "Участники"->CouncilCardAssembler.range(38,46);case "Ведущая организация"->CouncilCardAssembler.range(47,50);case "Отзывы"->CouncilCardAssembler.range(51,62);case "Публикации"->CouncilCardAssembler.range(66,75);default->throw new IllegalArgumentException("Неизвестная группа записей");};
        var cells=new ArrayList<>(before.cells());String instance="manual-"+UUID.randomUUID();
        for(String code:codes){var f=assembler.field(code);String v=code.equals("F051")?instance:"";cells.add(new Cell(code+":"+instance,code,instance,"Добавлено вручную",v,v,List.of(),true,false,f.requirement().equals("У")?"UNKNOWN":"YES","",actor,Instant.now(),false));}
        boolean reviews=group.equals("Отзывы")?false:before.reviewListComplete(),publications=group.equals("Публикации")?false:before.publicationListComplete();
        calculate(cells,reviews,publications,actor);
        return repository.append(new Card(id,before.snapshotId(),expected+1,before.mapVersion(),actor,Instant.now(),before.templateId(),reviews,publications,cells),expected);
    }
    public Card importSections(UUID id,int expected,String actor){
        var card=current(id);requireCurrent(card,expected);var project=projects.current(id);
        if(!project.snapshotId().equals(card.snapshotId()))throw new IllegalStateException("Научные разделы подготовлены по другому комплекту документов");
        Map<String,String> codes=Map.of("novelty","F088","theoreticalSignificance","F089","practicalSignificance","F090","reliability","F092","personalContribution","F093");
        var changes=new ArrayList<Change>();
        for(var section:project.sections()){
            if(!codes.containsKey(section.id())||section.claims().isEmpty())continue;
            var cell=card.cells().stream().filter(c->!c.detached()&&c.code().equals(codes.get(section.id()))).findFirst().orElseThrow();
            if(cell.manual()||!cell.value().isBlank())continue;
            if(section.claims().stream().anyMatch(c->c.bases().stream().flatMap(b->b.sources().stream()).findAny().isEmpty()))continue;
            var sources=section.claims().stream().flatMap(c->c.bases().stream()).flatMap(b->b.sources().stream())
                    .map(s->new Source(s.snapshotId(),s.documentId(),s.sha256(),s.filename(),s.page(),s.quote(),s.method(),"")).distinct().toList();
            String text=section.claims().stream().map(ConclusionProjects.Claim::text).reduce((a,b)->a+"\n"+b).orElse("");
            changes.add(new Change(cell.key(),text,false,cell.applicability(),sources));
        }
        if(changes.isEmpty())throw new IllegalArgumentException("Нет новых научных утверждений с источниками. Подготовьте разделы в проекте заключения; заполненные поля карты сохраняются.");
        return save(id,new Edit(expected,actor,card.reviewListComplete(),card.publicationListComplete(),changes));
    }
    private void requireCurrent(Card c,int expected){if(c.version()!=expected)throw new IllegalStateException("Карточка изменилась. Обновите страницу.");if(!documents.latest(c.defenseId()).orElseThrow().id().equals(c.snapshotId()))throw new IllegalStateException("Документы заменены. Сначала обновите основания карточки.");}
    public Card removeRecord(UUID id,int expected,String group,String instance,String actor){
        var card=current(id);requireCurrent(card,expected);actor=actor(actor);
        if(instance==null||instance.equals("default"))throw new IllegalArgumentException("Можно исключить только повторяющуюся запись или сверенное старое исправление");
        boolean old=instance.startsWith("old-");
        if(!old&&!Set.of("Участники","Ведущая организация","Отзывы","Публикации").contains(group))throw new IllegalArgumentException("Неизвестная группа записей");
        var cells=new ArrayList<>(card.cells().stream().filter(c->old?!(c.detached()&&c.key().equals(instance)):!(c.instance().equals(instance)&&assembler.field(c.code()).group().equals(group)&&CouncilCardAssembler.repeated(c.code()))).toList());
        if(cells.size()==card.cells().size())throw new NoSuchElementException("Запись не найдена");
        calculate(cells,false,false,actor);
        return repository.append(new Card(id,card.snapshotId(),expected+1,card.mapVersion(),actor,Instant.now(),card.templateId(),false,false,cells),expected);
    }
    private void validateDefense(UUID id){var d=defenses.findById(id).orElseThrow(()->new NoSuchElementException("Защита не найдена"));if(!profile().councilCode().equals(d.councilCode())||!profile().degree().equals(d.degree().name()))throw new IllegalArgumentException("Эта карта предназначена для кандидатской защиты ДС 24.2.326.02");}
    private static String actor(String actor){if(actor==null||actor.isBlank()||actor.length()>200)throw new IllegalArgumentException("Укажите имя проверяющего (до 200 символов)");return actor.strip();}
    public List<Finding> checks(UUID id){var c=current(id);var result=new ArrayList<Finding>();
        if(!documents.latest(id).orElseThrow().id().equals(c.snapshotId()))result.add(new Finding("","STALE","ERROR","Документы заменены: обновите основания"));
        for(var doc:documents.find(id,c.snapshotId()).orElseThrow().card().documents())if(!doc.status().equals("READ"))result.add(new Finding(doc.id(),"DOCUMENT","REVIEW",doc.filename()+": "+String.join("; ",doc.reasons())));
        for(var cell:c.cells()){
            var f=assembler.field(cell.code());String code="",message="",status="REVIEW";
            if(cell.detached()){code="DETACHED";message="Сохранено старое значение: перенесите вручную после проверки нового источника";}
            else if(Set.of("F045","F046").contains(cell.code())&&c.cells().stream().anyMatch(x->x.code().equals("F038")&&x.instance().equals(cell.instance())&&Set.of("SUPERVISOR","CONSULTANT").contains(x.value())))continue;
            else if(f.requirement().equals("У")&&cell.applicability().equals("UNKNOWN")){code="APPLICABILITY";message="Уточните применимость";}
            else if(cell.applicability().equals("NO"))continue;
            else if(cell.value().isBlank()){code=cell.candidates().size()>1?"CONFLICT":"MISSING";message=code.equals("CONFLICT")?"Несколько исходных формулировок: выберите значение":f.missing();if(f.requirement().equals("Д"))status="INFO";}
            else if(!cell.confirmed()&&!Set.of("F001","F051","F063","F064","F077","F078","F079").contains(cell.code())){code="UNCONFIRMED";message="Значение ещё не подтверждено";}
            else if(cell.candidates().stream().noneMatch(v->!v.sources().isEmpty())&&!Set.of("Авто","Выбор","Рассчитать","Вручную").contains(f.method())){code="NO_SOURCE";message="Добавьте точную цитату и страницу источника";}
            if(!code.isBlank())result.add(new Finding(cell.key(),code,status,f.code()+" · "+f.label()+": "+message));
        }
        for(var cell:c.cells())if(!cell.detached()&&!cell.value().isBlank()){
            String value=cell.value();String invalid=switch(cell.code()){
                case "F002"->value.equals(profile().councilCode())?"":"Шифр совета отличается от карты";
                case "F012"->value.matches("[1-5]\\.\\d{1,2}\\.\\d{1,2}")?"":"Неверный формат шифра специальности";
                case "F068"->Set.of("ARTICLE","ABSTRACT","OTHER").contains(value)?"":"Уточните вид публикации: ARTICLE / ABSTRACT / OTHER";
                case "F075"->Set.of("YES","NO").contains(value)?"":"Уточните связь с темой: YES / NO";
                case "F038"->Set.of("SUPERVISOR","CONSULTANT","OPPONENT").contains(value)?"":"Уточните роль: SUPERVISOR / CONSULTANT / OPPONENT";
                case "F052"->Set.of("SUPERVISOR_REVIEW","OPPONENT_REVIEW","LEADING_ORGANIZATION_REVIEW","ABSTRACT_REVIEW","DISSERTATION_REVIEW").contains(value)?"":"Неизвестный вид отзыва";
                default->"";
            };if(!invalid.isBlank())result.add(new Finding(cell.key(),"FORMAT","REVIEW",cell.code()+": "+invalid));
        }
        if(!c.reviewListComplete())result.add(new Finding("","REVIEW_LIST","REVIEW","Полнота списка отзывов не подтверждена; количества не вычислены"));
        if(!c.publicationListComplete())result.add(new Finding("","PUBLICATION_LIST","REVIEW","Полнота списка публикаций не подтверждена; количества не вычислены"));
        return result;
    }
    private static void calculate(List<Cell> cells,boolean reviews,boolean publications,String actor){
        var map=new HashMap<String,Map<String,String>>();for(var c:cells)if(!c.detached())map.computeIfAbsent(c.instance(),k->new HashMap<>()).put(c.code(),c.value());
        boolean reviewKindsKnown=map.values().stream().filter(m->m.containsKey("F051")&&!m.get("F051").isBlank()).allMatch(m->Set.of("SUPERVISOR_REVIEW","OPPONENT_REVIEW","LEADING_ORGANIZATION_REVIEW","ABSTRACT_REVIEW","DISSERTATION_REVIEW").contains(m.getOrDefault("F052","")));
        String abstracts=reviews&&reviewKindsKnown?Long.toString(map.values().stream().filter(m->"ABSTRACT_REVIEW".equals(m.get("F052"))).count()):"";
        String dissertations=reviews&&reviewKindsKnown?Long.toString(map.values().stream().filter(m->"DISSERTATION_REVIEW".equals(m.get("F052"))).count()):"";
        var pubs=map.values().stream().filter(m->m.containsKey("F066")&&!m.get("F066").isBlank()).toList();
        boolean typesKnown=publications&&pubs.stream().allMatch(m->Set.of("YES","NO").contains(m.get("F075"))&&Set.of("ARTICLE","ABSTRACT","OTHER").contains(m.get("F068")));
        var unique=new LinkedHashMap<String,Map<String,String>>();for(var p:pubs){String key=p.getOrDefault("F072","").isBlank()?p.get("F066").toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]",""):p.get("F072").toLowerCase(Locale.ROOT).replaceFirst("^https?://(?:dx\\.)?doi.org/","");unique.putIfAbsent(key,p);}
        boolean duplicateConflict=unique.size()!=pubs.size();
        Map<String,String> calculated=Map.of("F063",abstracts,"F064",dissertations,
                "F077",typesKnown&&!duplicateConflict?Long.toString(unique.values().stream().filter(m->"YES".equals(m.get("F075"))).count()):"",
                "F078",typesKnown&&!duplicateConflict?Long.toString(unique.values().stream().filter(m->"YES".equals(m.get("F075"))&&"ARTICLE".equals(m.get("F068"))).count()):"",
                "F079",typesKnown&&!duplicateConflict?Long.toString(unique.values().stream().filter(m->"YES".equals(m.get("F075"))&&"ABSTRACT".equals(m.get("F068"))).count()):"");
        for(int i=0;i<cells.size();i++){var c=cells.get(i);if(!c.detached()&&calculated.containsKey(c.code())){String v=calculated.get(c.code());cells.set(i,new Cell(c.key(),c.code(),c.instance(),c.instanceLabel(),v,v,c.candidates(),false,!v.isBlank(),c.applicability(),c.fingerprint(),actor,Instant.now(),false));}}
    }
    public byte[] docx(UUID id,int version){validateDefense(id);var card=repository.history(id).stream().filter(c->c.version()==version).findFirst().orElseThrow(()->new NoSuchElementException("Версия карточки не найдена"));
        var values=new LinkedHashMap<String,String>();var notes=new ArrayList<String>();var sourceIndex=new LinkedHashMap<Source,String>();notes.add("Рабочий проект до заседания. Карта полей и обязательность требуют согласования с учёным секретарём. Решение совета, голосование и подписи не заполнены. Полная карта и полные исходные цитаты доступны в JSON; здесь приведены короткие точные фрагменты и адреса источников.");
        for(var f:profile().fields()){
            var cells=card.cells().stream().filter(c->c.code().equals(f.code())&&!c.detached()).toList();
            String value=cells.stream().filter(c->!c.applicability().equals("NO")&&!c.value().isBlank()).map(Cell::value).distinct().reduce((a,b)->a+"; "+b).orElse(!cells.isEmpty()&&cells.stream().allMatch(c->c.applicability().equals("NO"))?"[не применяется]":"[не найдено]");values.put("fact."+f.code(),value);
            var meaningful=cells.stream().filter(c->!c.value().isBlank()||!c.candidates().isEmpty()).toList();
            if(meaningful.isEmpty())notes.add(f.code()+" · "+f.label()+": [не найдено / применимость уточняется]");
            for(var c:meaningful){
                var addresses=new LinkedHashSet<String>();for(var candidate:c.candidates())for(var source:candidate.sources())addresses.add(sourceIndex.computeIfAbsent(source,s->"S"+(sourceIndex.size()+1)));
                notes.add(f.code()+" · "+f.label()+(c.instanceLabel().isBlank()?"":" · "+c.instanceLabel())+": "+(c.value().isBlank()?"[не выбрано: несколько вариантов или требуется составить формулировку]":c.value())+"; "+(c.confirmed()?"подтверждено":"не подтверждено")+(addresses.isEmpty()?"":"; основания: "+String.join(", ",addresses))+(c.manual()?"; исправлено "+c.actor()+" "+c.savedAt():""));
            }
        }
        sourceIndex.forEach((s,key)->notes.add(key+". "+s.filename()+", стр. "+s.page()+", SHA-256 "+s.sha256()+". Точный фрагмент: «"+s.quote().substring(0,Math.min(200,s.quote().length()))+"»"+(s.quote().length()>200?" (начало цитаты; полностью — в JSON)":"")));
        values.put("fact.people",records(card,38,46));values.put("fact.leading",records(card,47,48));values.put("fact.reviews",reviewSummary(card));
        values.put("publications",card.cells().stream().filter(c->c.code().equals("F083")&&!c.detached()&&!c.value().isBlank()).map(Cell::value).findFirst().orElse("[наиболее значимые работы не выбраны; заполните поле F083 в карте]"));
        values.computeIfPresent("fact.F017",(k,v)->v.replaceFirst("(?iu)^(?:протокол\\s*)?№\\s*", ""));
        values.put("fact.specialty",join(values,"F012","F013"));values.put("fact.baseOrganization",join(values,"F003","F004","F005","F006","F007"));
        String applicant=java.util.stream.Stream.of("F022","F023","F024").map(c->values.get("fact."+c)).filter(v->!v.equals("[не применяется]")).collect(java.util.stream.Collectors.joining(" "));
        values.put("fact.applicant",applicant);values.put("fact.biography",applicant+", "+join(values,"F027","F028","F029","F030","F031","F032","F033","F034","F035"));values.put("fact.workplace",join(values,"F036","F037"));
        values.put("fact.publicationCounts","Статьи по теме: "+values.get("fact.F078")+"; тезисы: "+values.get("fact.F079")+"; патенты и свидетельства: "+values.get("fact.F080"));
        var people=instances(card,"F038");var opponents=people.stream().filter(p->"OPPONENT".equals(cellValue(card,p,"F038"))).toList();
        values.put("fact.supervisor",people.stream().filter(p->Set.of("SUPERVISOR","CONSULTANT").contains(cellValue(card,p,"F038"))).map(p->record(card,p,39,44)).reduce((a,b)->a+"; "+b).orElse("[не найдено]"));
        for(int i=0;i<2;i++)values.put("fact.opponent"+(i+1),opponents.size()>i?record(card,opponents.get(i),39,44):"[не найдено]");
        values.put("fact.opponentAssessments",reviewParts(card,"OPPONENT_REVIEW",54,59));values.put("fact.leadingReviewAuthors",reviewParts(card,"LEADING_ORGANIZATION_REVIEW",54,58));values.put("fact.reviewAssessments",reviewParts(card,"ABSTRACT_REVIEW",54,59));
        return templates.fill(card.templateId(),values,notes,"Карта ДС 24.2.326.02 · версия "+version+" · "+card.savedAt());
    }
    private String records(Card card,int first,int last){var records=new LinkedHashMap<String,List<String>>();for(var c:card.cells())if(!c.detached()&&CouncilCardAssembler.range(first,last).contains(c.code()))records.computeIfAbsent(c.instance(),k->new ArrayList<>()).add(assembler.field(c.code()).label()+": "+(c.value().isBlank()?"[не найдено]":c.value()));return records.values().stream().map(v->String.join("; ",v)).reduce((a,b)->a+"\n"+b).orElse("[не найдено]");}
    private static String join(Map<String,String> values,String... codes){return Arrays.stream(codes).map(c->values.getOrDefault("fact."+c,"[не найдено]")).reduce((a,b)->a+", "+b).orElse("[не найдено]");}
    private static List<String> instances(Card card,String code){return card.cells().stream().filter(c->!c.detached()&&c.code().equals(code)).map(Cell::instance).distinct().toList();}
    private static String cellValue(Card card,String instance,String code){return card.cells().stream().filter(c->!c.detached()&&c.instance().equals(instance)&&c.code().equals(code)).map(Cell::value).findFirst().orElse("");}
    private String record(Card card,String instance,int first,int last){return card.cells().stream().filter(c->!c.detached()&&c.instance().equals(instance)&&CouncilCardAssembler.range(first,last).contains(c.code())&&!c.value().isBlank()).map(Cell::value).reduce((a,b)->a+", "+b).orElse("[не найдено]");}
    private String reviewParts(Card card,String kind,int first,int last){return instances(card,"F052").stream().filter(p->kind.equals(cellValue(card,p,"F052"))).map(p->record(card,p,first,last)).reduce((a,b)->a+"\n"+b).orElse("[не найдено]");}
    private String reviewSummary(Card card){return instances(card,"F052").stream().filter(p->!cellValue(card,p,"F052").isBlank()).map(p->record(card,p,54,58)+". Оценка: "+display(cellValue(card,p,"F059"))+". Замечания: "+display(cellValue(card,p,"F062"))).reduce((a,b)->a+"\n"+b).orElse("[не найдено]");}
    private static String display(String value){return value.isBlank()?"[не найдено]":value;}
}
