package ru.mirea.dissertation.conclusion.application.usecase;

import java.time.Instant;
import java.util.*;
import org.springframework.stereotype.Service;
import ru.mirea.dissertation.conclusion.application.api.ConclusionProjects;
import ru.mirea.dissertation.conclusion.application.api.ProjectConflict;
import ru.mirea.dissertation.conclusion.application.port.ProjectDocument;
import ru.mirea.dissertation.conclusion.application.port.ProjectRepository;
import ru.mirea.dissertation.conclusion.application.port.TranscriptRepository;
import ru.mirea.dissertation.conclusion.domain.ProjectRules;
import ru.mirea.dissertation.conclusion.domain.PublicationRules;
import ru.mirea.dissertation.defense.application.api.GetDefenseUseCase;
import ru.mirea.dissertation.documents.application.api.CardCorrections;
import ru.mirea.dissertation.documents.application.api.DefenseExtractions;
import ru.mirea.dissertation.meeting.application.api.MeetingArithmetic;
import ru.mirea.dissertation.templates.application.api.TemplateCatalog;

@Service
final class ConclusionProjectsService implements ConclusionProjects {
    private final ProjectRepository projects;
    private final DefenseExtractions extractions;
    private final CardCorrections corrections;
    private final GetDefenseUseCase defenses;
    private final MeetingArithmetic arithmetic;
    private final ProjectDocument documents;
    private final TranscriptRepository transcripts;
    private final TemplateCatalog templates;
    private final ru.mirea.dissertation.documents.application.api.ReadUploadedText uploadedText;
    private final ru.mirea.dissertation.checks.application.api.CheckRegistry registry;
    ConclusionProjectsService(ProjectRepository projects, DefenseExtractions extractions, CardCorrections corrections,
                              GetDefenseUseCase defenses, MeetingArithmetic arithmetic, ProjectDocument documents, TranscriptRepository transcripts, TemplateCatalog templates,
                              ru.mirea.dissertation.documents.application.api.ReadUploadedText uploadedText,
                              ru.mirea.dissertation.checks.application.api.CheckRegistry registry) {
        this.projects = projects; this.extractions = extractions; this.corrections = corrections;
        this.defenses = defenses; this.arithmetic = arithmetic; this.documents = documents;
        this.transcripts = transcripts;
        this.templates = templates;
        this.uploadedText = uploadedText;
        this.registry = registry;
    }
    public List<RegistryEntry> list(String query, int offset, int limit) {
        return defenses.list(query, offset, limit).stream().map(d -> {
            var p = projects.current(d.id()).orElse(null);
            return new RegistryEntry(d, p == null ? "NO_PROJECT" : p.status(), p == null ? null : p.version());
        }).toList();
    }
    public Project current(UUID id) { return projects.current(id).orElseThrow(() -> new NoSuchElementException("Проект ещё не создан")); }
    public Project version(UUID id, int version) { return projects.version(id, version).orElseThrow(() -> new NoSuchElementException("Редакция проекта не найдена")); }
    public List<Revision> history(UUID id) {
        return projects.history(id).stream().map(p -> new Revision(p.version(), p.status(), p.savedAt(), p.actor(), p.reason(), p.snapshotId())).toList();
    }
    public Project generate(UUID id, UUID snapshotId, int expected, String actor, String reason) {
        ProjectRules.actor(actor); ProjectRules.text(reason == null ? "" : reason, 2000, "комментарий");
        var old = projects.current(id).orElse(null);
        if ((old == null ? 0 : old.version()) != expected) throw conflict();
        if (old != null) ProjectRules.writable(old.status());
        requireLatestSnapshot(id, snapshotId);
        var snapshot = snapshot(id, snapshotId);
        var review = corrections.find(id, snapshotId);
        var defense = defenses.findById(id).orElseThrow(() -> new NoSuchElementException("Защита не найдена"));
        var fresh = ProjectInputs.collect(snapshot, review, defense);
        var previous = old == null ? List.<Fact>of() : old.facts();
        boolean sameSnapshot = old != null && old.snapshotId().equals(snapshotId);
        var carried = new ArrayList<Fact>();
        var remap = new HashMap<String, String>();
        for (var input : fresh) {
            // Raw document/participant IDs are positional. Match cross-snapshot values only by unique provenance.
            var matches = previous.stream().filter(f -> sameSnapshot ? f.key().equals(input.key())
                    : input.key().startsWith("identity.") || !input.key().contains(".") ? f.key().equals(input.key())
                    : !input.sources().isEmpty() && f.fingerprint().equals(input.fingerprint())).toList();
            var prior = matches.size() == 1 ? matches.getFirst() : null;
            if (prior != null) remap.put(prior.key(), input.key());
            boolean unchanged = prior != null && prior.fingerprint().equals(input.fingerprint());
            boolean keepManual = prior != null && prior.manual();
            carried.add(prior == null ? input : new Fact(input.key(), input.label(), keepManual ? prior.value() : input.value(), input.inputValue(),
                    keepManual || input.manual(), unchanged && prior.confirmed(), input.fingerprint(), input.sources(), unchanged ? prior.confirmedBy() : "", unchanged ? prior.confirmedAt() : null));
        }
        // Unmatched manual facts are retained as detached entries; never attached to a different participant/document.
        if (old != null) for (var prior : previous) if ((prior.manual() || old.publications().stream().anyMatch(p -> p.sourceKey().equals(prior.key()))
                || old.sections().stream().anyMatch(s -> (s.manual() || !s.claims().isEmpty()) && s.bases().contains(prior.key()))) && !remap.containsKey(prior.key())) {
            String key = "retained." + old.version() + "." + prior.key();
            remap.put(prior.key(), key);
            carried.add(new Fact(key, "Правка из редакции " + old.version() + ": " + prior.label(), prior.value(), "", true, false,
                    prior.fingerprint(), prior.sources(), "", null));
        }
        var generated = ProjectInputs.initialSections(carried, snapshot.card().documents());
        var sections = new ArrayList<Section>();
        for (var section : generated) {
            var prior = old == null ? null : old.sections().stream().filter(s -> s.id().equals(section.id())).findFirst().orElse(null);
            if (prior == null) sections.add(section);
            else {
                var bases = prior.bases().stream().map(k -> remap.getOrDefault(k, k)).toList();
                boolean unchanged = prior.bases().stream().allMatch(k -> remap.containsKey(k) && previous.stream().anyMatch(f -> f.key().equals(k)
                        && carried.stream().anyMatch(n -> n.key().equals(remap.get(k)) && n.fingerprint().equals(f.fingerprint()))));
                boolean keepText = prior.manual() || !prior.claims().isEmpty();
                var claims = ProjectStatements.invalidate(prior.claims().stream().map(c -> new Claim(c.id(), c.text(), c.origin(), c.confirmed(),
                        c.bases().stream().map(b -> new ClaimBasis(remap.getOrDefault(b.factKey(), b.factKey()), b.fingerprint(), b.value(), b.sources())).toList(), c.actor(), c.savedAt(), c.generatorVersion())).toList(), carried);
                sections.add(new Section(section.id(), section.title(), keepText ? prior.text() : section.text(), prior.manual(),
                        prior.confirmed() && sameSnapshot && unchanged && (keepText || prior.text().equals(section.text())) && claims.stream().allMatch(Claim::confirmed),
                        keepText ? bases : section.bases(), keepText ? claims : List.of()));
            }
        }
        // Build identity paragraph from values; missing data remains explicit and prevents CHECKED status.
        var identity = sections.getFirst();
        if (!identity.manual()) sections.set(0, new Section("identity", identity.title(), String.join("\n", carried.stream()
                .filter(f -> ProjectRules.REQUIRED_FACTS.contains(f.key())).map(f -> f.label() + ": " + (f.value().isBlank() ? "[не найдено]" : f.value())).toList()),
                false, false, ProjectRules.REQUIRED_FACTS));
        var policy = old == null ? new Policy("working-rules-1", null, 2, 3, 2, 3, false, "") : old.policy();
        var oldMeeting = old == null ? emptyMeeting() : old.meeting();
        var meeting = new Meeting(oldMeeting.members(), oldMeeting.forVotes(), oldMeeting.againstVotes(), oldMeeting.invalidVotes(), oldMeeting.rosterConfirmed(), false, oldMeeting.remarks(), oldMeeting.responses());
        return projects.append(new Project(id, snapshotId, review.revision(), expected + 1, "DRAFT", actor.trim(), Instant.now(),
                reason == null ? "Обновление оснований" : reason, old == null ? "working-template-1-" + defense.degree() : old.templateVersion(), carried, sections,
                sameSnapshot && old != null ? old.publications() : ProjectInputs.extractedPublications(carried,old == null ? List.of() : old.publications().stream().map(p -> new Publication(p.id(), p.citation(), p.category(), remap.getOrDefault(p.sourceKey(), p.sourceKey()), false)).toList()),
                old == null ? List.of() : SpecialtyMappings.invalidate(old.specialtyMappings().stream().map(m -> new Mapping(m.statement(), remap.getOrDefault(m.sourceKey(), m.sourceKey()), m.passportPoint(),
                        remap.getOrDefault(m.passportSourceKey(), m.passportSourceKey()), m.sourceValue(), m.sourceFingerprint(), m.passportFingerprint(), sameSnapshot && m.confirmed())).toList(), carried), policy, meeting), expected);
    }
    public Project save(UUID id, Edit edit) {
        Objects.requireNonNull(edit, "Укажите изменения"); ProjectRules.actor(edit.actor());
        ProjectRules.text(edit.reason() == null ? "" : edit.reason(), 2000, "комментарий");
        var old = current(id); expected(old, edit.expectedVersion()); ProjectRules.writable(old.status());
        if (edit.facts() == null || edit.sections() == null || edit.publications() == null || edit.specialtyMappings() == null || edit.policy() == null || edit.meeting() == null)
            throw new IllegalArgumentException("Нужны поля, разделы, публикации, таблица соответствий, правила и заседание");
        if(!Objects.equals(old.policy().registryVersion(),edit.policy().registryVersion())
                ||old.policy().registryVersion()!=null&&!RegistryBindings.sameRules(old.policy(),edit.policy()))
            throw new IllegalArgumentException("Правила закреплены реестром. Выберите другую версию или явно снимите привязку с причиной; поля реестра вручную не меняются.");
        if (edit.facts().size() > 2000 || edit.sections().size() > 50 || edit.publications().size() > 1000 || edit.specialtyMappings().size() > 500)
            throw new IllegalArgumentException("Превышен размер проекта");
        var fresh = ProjectInputs.collect(snapshot(id, old.snapshotId()), corrections.find(id, old.snapshotId()),
                defenses.findById(id).orElseThrow());
        var currentInputs = new HashMap<String, String>(); fresh.forEach(f -> currentInputs.put(f.key(), f.fingerprint()));
        var factChanges = new HashMap<String, FactEdit>();
        for (var f : edit.facts()) {
            if (f == null || factChanges.put(f.key(), f) != null || old.facts().stream().noneMatch(o -> o.key().equals(f.key())))
                throw new IllegalArgumentException("Неизвестное или повторяющееся поле");
            ProjectRules.text(f.value(), 100000, f.key());
        }
        var changedFacts = new HashSet<String>(); var facts = new ArrayList<Fact>();
        for (var f : old.facts()) {
            var change = factChanges.get(f.key());
            boolean stale = !Objects.equals(currentInputs.get(f.key()), f.fingerprint());
            boolean valueChanged = change != null && !f.value().equals(change.value());
            boolean confirmed = change == null ? f.confirmed() && !stale : change.confirmed() && !stale && !change.value().isBlank();
            if (valueChanged) changedFacts.add(f.key());
            facts.add(new Fact(f.key(), f.label(), change == null ? f.value() : change.value(), f.inputValue(), f.manual() || valueChanged,
                    confirmed, f.fingerprint(), f.sources(), confirmed ? (f.confirmed() && !valueChanged ? f.confirmedBy() : edit.actor().trim()) : "",
                    confirmed ? (f.confirmed() && !valueChanged ? f.confirmedAt() : Instant.now()) : null));
        }
        var sectionChanges = new HashMap<String, SectionEdit>();
        for (var s : edit.sections()) {
            if (s == null || s.bases() == null || sectionChanges.put(s.id(), s) != null || old.sections().stream().noneMatch(o -> o.id().equals(s.id())))
                throw new IllegalArgumentException("Неизвестный или повторяющийся раздел");
            ProjectRules.text(s.text(), 200000, s.id());
            if (s.bases().size() > 500 || s.bases().stream().distinct().count() != s.bases().size() || s.bases().stream().anyMatch(k -> facts.stream().noneMatch(f -> f.key().equals(k))))
                throw new IllegalArgumentException("Неизвестное или повторяющееся основание раздела");
        }
        Instant savedAt = Instant.now();
        var sections = old.sections().stream().map(s -> {
            var c = sectionChanges.get(s.id());
            boolean basisChanged = s.bases().stream().anyMatch(changedFacts::contains);
            var claims = c == null ? ProjectStatements.invalidate(s.claims(), facts) : ProjectStatements.save(s, c, facts, edit.actor().trim(), savedAt);
            boolean claimsReady = claims.stream().allMatch(claim -> claim.confirmed() && ProjectStatements.current(claim, facts));
            boolean confirmed = c == null ? s.confirmed() && !basisChanged && claimsReady
                    : c.confirmed() && (!basisChanged || !s.confirmed() || !s.text().equals(c.text()) || !s.bases().equals(c.bases())) && !c.text().isBlank()
                            && claimsReady && c.bases().stream().allMatch(k -> facts.stream().anyMatch(f -> f.key().equals(k) && f.confirmed()));
            var result = new Section(s.id(), s.title(), c == null ? s.text() : c.text(),
                    s.manual() || c != null && (!s.text().equals(c.text()) || !s.bases().equals(c.bases()) || !s.claims().equals(claims)),
                    confirmed, c == null ? s.bases() : c.bases(), claims);
            if (!result.id().equals("evaluation") && (!ProjectStatements.covers(result) || claims.isEmpty()))
                result = new Section(result.id(), result.title(), result.text(), result.manual(), false, result.bases(), claims);
            return result;
        }).toList();
        validate(edit);
        var p = edit.policy();
        String policyVersion = PublicationChecks.version(p);
        var policy = new Policy(policyVersion, p.minimumPublications(), p.quorumNumerator(), p.quorumDenominator(), p.voteNumerator(), p.voteDenominator(), p.confirmed(), p.basis(), p.publicationRules(), p.publicationListComplete(),p.registryVersion());
        var mappings = SpecialtyMappings.invalidate(edit.specialtyMappings(), facts);
        boolean contentUnchanged = old.facts().equals(facts) && old.sections().equals(sections) && old.policy().equals(policy)
                && old.publications().equals(edit.publications()) && old.specialtyMappings().equals(mappings);
        // Any change to the accepted text invalidates the recorded open vote.
        var m = edit.meeting();
        if (!contentUnchanged || !old.meeting().members().equals(m.members()) || !Objects.equals(old.meeting().forVotes(), m.forVotes())
                || !Objects.equals(old.meeting().againstVotes(), m.againstVotes()) || !Objects.equals(old.meeting().invalidVotes(), m.invalidVotes())
                || !old.meeting().remarks().equals(m.remarks()) || !old.meeting().responses().equals(m.responses()))
            m = new Meeting(m.members(), m.forVotes(), m.againstVotes(), m.invalidVotes(), m.rosterConfirmed(), false, m.remarks(), m.responses());
        return projects.append(new Project(id, old.snapshotId(), old.cardRevision(), old.version() + 1,
                contentUnchanged ? old.status() : "DRAFT", edit.actor().trim(), Instant.now(), edit.reason() == null ? "Правки проекта" : edit.reason(),
                old.templateVersion(), facts, sections, edit.publications(), mappings, policy, m), old.version());
    }
    private void validate(Edit edit) {
        var p = edit.policy();
        if (p.minimumPublications() != null && (p.minimumPublications() < 0 || p.minimumPublications() > 1000)) throw new IllegalArgumentException("Некорректный минимум публикаций");
        ProjectRules.text(p.basis(), 4000, "основание правил");
        PublicationChecks.validate(p);
        var keys = new HashSet<String>();
        for (var pub : edit.publications()) {
            if (pub == null || pub.id() == null || pub.id().isBlank() || !keys.add(pub.id()) || pub.category() == null || !pub.category().matches("[A-Z][A-Z0-9_]{0,39}")) throw new IllegalArgumentException("Проверьте публикации и коды категорий");
            ProjectRules.text(pub.citation(), 10000, "публикация"); ProjectRules.text(pub.sourceKey(), 500, "источник публикации");
            if (PublicationRules.normalized(pub.citation()).isEmpty()) throw new IllegalArgumentException("Пустая публикация");
        }
        for (var map : edit.specialtyMappings()) {
            if (map == null) throw new IllegalArgumentException("Пустая строка соответствия");
            ProjectRules.text(map.statement(), 10000, "положение"); ProjectRules.text(map.passportPoint(), 100000, "пункт паспорта");
            ProjectRules.text(map.sourceKey(), 500, "источник положения");
            ProjectRules.text(map.passportSourceKey(), 500, "источник пункта паспорта");
            ProjectRules.text(map.sourceValue(), 100000, "исходное положение");
            ProjectRules.text(map.sourceFingerprint(), 500, "версия положения");
            ProjectRules.text(map.passportFingerprint(), 500, "версия пункта паспорта");
        }
        var m = edit.meeting();
        if (m.members().size() > 1000) throw new IllegalArgumentException("Слишком большой состав совета");
        var names = new HashSet<String>();
        for (var member : m.members()) {
            if (member == null) throw new IllegalArgumentException("Пустой участник заседания");
            ProjectRules.text(member.name(), 300, "участник заседания");
            if (member.name().isBlank() || !names.add(member.name().strip().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ")))
                throw new IllegalArgumentException("В составе совета есть пустое или повторяющееся ФИО");
        }
        ProjectRules.text(m.remarks(), 100000, "замечания заседания"); ProjectRules.text(m.responses(), 100000, "ответы соискателя");
        arithmetic.evaluate(m.members().size(), (int)m.members().stream().filter(Member::present).count(), m.forVotes(), m.againstVotes(), m.invalidVotes(), p.quorumNumerator(), p.quorumDenominator(), p.voteNumerator(), p.voteDenominator());
    }
    private boolean hasNewerSnapshot(Project p) {
        return extractions.latest(p.defenseId()).map(s -> !s.id().equals(p.snapshotId())).orElse(false);
    }
    private void requireLatestSnapshot(UUID id, UUID snapshotId) {
        if (extractions.latest(id).map(s -> !s.id().equals(snapshotId)).orElse(false))
            throw new ProjectConflict("Комплект документов заменён. Обновите основания проекта по последней карточке.");
    }
    public List<Finding> checks(UUID id) {
        return checks(current(id));
    }
    public CheckReport checkReport(UUID id, int expectedVersion) {
        var p = current(id); expected(p, expectedVersion);
        var findings = checks(p);
        var keys = new HashSet<String>(); findings.forEach(f -> keys.addAll(f.fields()));
        return new CheckReport(id, p.version(), p.snapshotId(), p.cardRevision(), p.policy(), findings,
                p.facts().stream().filter(f -> keys.contains(f.key())).toList(), p.specialtyMappings(),registryResults(p),templateChain(p));
    }
    public MappingSuggestions mappingSuggestions(UUID id, int expectedVersion, String passportDocumentId) {
        var p = current(id); expected(p, expectedVersion); ProjectRules.writable(p.status());
        var snapshot = snapshot(id, p.snapshotId()); var review = corrections.find(id, p.snapshotId());
        var fresh = ProjectInputs.collect(snapshot, review, defenses.findById(id).orElseThrow());
        if (p.cardRevision() != review.revision() || fresh.stream().anyMatch(f -> p.facts().stream().noneMatch(n -> n.key().equals(f.key()) && n.fingerprint().equals(f.fingerprint()))))
            throw new ProjectConflict("Карточка изменилась. Сначала обновите основания проекта.");
        requireLatestSnapshot(id, p.snapshotId());
        return SpecialtyMappings.suggest(p, snapshot, passportDocumentId);
    }
    private List<Finding> checks(Project p) {
        var id = p.defenseId(); var snapshot = snapshot(id, p.snapshotId()); var review = corrections.find(id, p.snapshotId());
        var results = new ArrayList<>(ProjectChecks.inspect(p, ProjectInputs.collect(snapshot, review, defenses.findById(id).orElseThrow()), snapshot, review.revision()));
        if (List.of("DRAFT", "PROJECT_CHECKED").contains(p.status()) && hasNewerSnapshot(p))
            results.add(new Finding("STALE_INPUTS", "BLOCK", "Комплект документов заменён. Обновите основания проекта по последней карточке; ручной текст сохранится.", List.of(), "working-field-map-1"));
        for(var r:registryResults(p))results.add(new Finding("REGISTRY_"+r.code(),r.blocking()?r.status():r.status().equals("FAIL")||r.status().equals("INSUFFICIENT_DATA")?"REQUIRES_REVIEW":r.status(),
                r.label()+": "+r.message(),r.fields(),r.registryVersion()));
        if (p.templateVersion().startsWith("uploaded:")) {
            var template = templates.find(UUID.fromString(p.templateVersion().substring(9)));
            if(!template.level().equals("LEGACY")){
                var defense=defenses.findById(id).orElseThrow();
                for(var issue:templates.eligibility(template.id(),defense.degree().name(),defense.councilCode(),defense.scheduledDate()))
                    results.add(new Finding("TEMPLATE_"+issue.code(),"BLOCK",issue.message(),List.of(),p.templateVersion()));
            }
            if (template.approvalBasis().isBlank()) results.add(new Finding("TEMPLATE_WORKING", "REQUIRES_REVIEW", "У загруженного шаблона не указано основание утверждения", List.of(), p.templateVersion()));
            for (String placeholder : template.placeholders()) if (placeholder.startsWith("fact.")) {
                String key = placeholder.substring(5);
                if (p.facts().stream().noneMatch(f -> f.key().equals(key) && !f.value().isBlank() && f.confirmed()))
                    results.add(new Finding("TEMPLATE_FIELD", "BLOCK", "Шаблон использует неподтверждённое или отсутствующее поле: " + key, List.of(key), p.templateVersion()));
            }
        } else results.add(new Finding("TEMPLATE_WORKING", "REQUIRES_REVIEW", "Используется рабочая форма прототипа. Официальный шаблон заказчика ещё не выбран.", List.of(), p.templateVersion()));
        var m = p.meeting(); var policy = p.policy();
        var ballot = arithmetic.evaluate(m.members().size(), (int)m.members().stream().filter(Member::present).count(), m.forVotes(), m.againstVotes(), m.invalidVotes(), policy.quorumNumerator(), policy.quorumDenominator(), policy.voteNumerator(), policy.voteDenominator());
        results.add(new Finding("BALLOT_" + ballot.status(), ballot.status(), ballot.message() + ". Для кворума нужно " + ballot.requiredPresent() + ", голосов за — " + ballot.requiredFor(), List.of(), policy.version()));
        return List.copyOf(results);
    }
    private List<ru.mirea.dissertation.checks.application.api.CheckRegistry.Result> registryResults(Project p){
        var bound=p.policy().registryVersion();if(bound==null)return List.of();
        if(!registry.find(bound.id()).equals(bound))throw new IllegalStateException("Закреплённая версия реестра не совпадает с каталогом");
        return registry.evaluate(bound,RegistryBindings.context(p,snapshot(p.defenseId(),p.snapshotId()),defenses.findById(p.defenseId()).orElseThrow()));
    }
    private List<TemplateCatalog.Entry> templateChain(Project p){return p.templateVersion().startsWith("uploaded:")?templates.chain(UUID.fromString(p.templateVersion().substring(9))):List.of();}
    public Project selectRegistry(UUID id,UUID registryId,int expected,String actor,String reason){
        ProjectRules.actor(actor);ProjectRules.reason(reason);var p=current(id);expected(p,expected);ProjectRules.writable(p.status());
        var v=registry.find(registryId);var scope=registry.applicability(v,RegistryBindings.context(p,snapshot(id,p.snapshotId()),defenses.findById(id).orElseThrow()));
        if(!scope.isEmpty())throw new IllegalArgumentException(String.join("; ",scope));
        return appendPolicy(p,RegistryBindings.policy(v,p.policy().publicationListComplete()),actor,reason);
    }
    public Project detachRegistry(UUID id,int expected,String actor,String reason){
        ProjectRules.actor(actor);ProjectRules.reason(reason);var p=current(id);expected(p,expected);ProjectRules.writable(p.status());
        if(p.policy().registryVersion()==null)throw new IllegalStateException("Проект не привязан к общему реестру");
        var old=p.policy();return appendPolicy(p,new Policy("",old.minimumPublications(),old.quorumNumerator(),old.quorumDenominator(),old.voteNumerator(),old.voteDenominator(),false,old.basis(),old.publicationRules(),old.publicationListComplete()),actor,reason);
    }
    private Project appendPolicy(Project p,Policy policy,String actor,String reason){
        policy=new Policy(PublicationChecks.version(policy),policy.minimumPublications(),policy.quorumNumerator(),policy.quorumDenominator(),policy.voteNumerator(),policy.voteDenominator(),false,policy.basis(),policy.publicationRules(),policy.publicationListComplete(),policy.registryVersion());
        var m=p.meeting();
        return projects.append(new Project(p.defenseId(),p.snapshotId(),p.cardRevision(),p.version()+1,"DRAFT",actor.strip(),Instant.now(),reason,p.templateVersion(),p.facts(),p.sections(),p.publications(),p.specialtyMappings(),policy,
                new Meeting(m.members(),m.forVotes(),m.againstVotes(),m.invalidVotes(),m.rosterConfirmed(),false,m.remarks(),m.responses())),p.version());
    }
    public Project transition(UUID id, int expected, String action, String actor, String reason) {
        ProjectRules.actor(actor); var p = current(id); expected(p, expected);
        String status;
        if ("REOPEN".equals(action)) {
            ProjectRules.reason(reason);
            if (!List.of("ACCEPTED", "FORMALIZED", "NEGATIVE_VOTE").contains(p.status())) throw new IllegalStateException("Новая редакция нужна после фиксации решения");
            status = "DRAFT";
        } else if ("FORMALIZE".equals(action)) {
            if (!p.status().equals("ACCEPTED")) throw new IllegalStateException("Оформить можно только принятую редакцию");
            ProjectRules.reason(reason); status = "FORMALIZED";
        } else {
            ProjectRules.writable(p.status());
            var findings = checks(id);
            if ("CHECK".equals(action)) {
                if (ProjectChecks.blocked(findings.stream().filter(f -> !f.code().startsWith("BALLOT_")).toList())) throw new IllegalStateException("Сначала устраните замечания рабочих проверок");
                status = "PROJECT_CHECKED";
            } else if ("RECORD_BALLOT".equals(action)) {
                if (!p.policy().confirmed() || !p.meeting().rosterConfirmed() || findings.stream().noneMatch(f -> f.code().equals("BALLOT_NEGATIVE")))
                    throw new IllegalStateException("Для фиксации отрицательного результата нужны подтверждённые правила, состав и корректные итоги голосования");
                ProjectRules.reason(reason); status = "NEGATIVE_VOTE";
            } else if ("ACCEPT".equals(action)) {
                if (!p.status().equals("PROJECT_CHECKED") || !p.meeting().rosterConfirmed() || !p.meeting().openVoteConfirmed()
                        || findings.stream().noneMatch(f -> f.code().equals("BALLOT_POSITIVE"))
                        || ProjectChecks.blocked(findings.stream().filter(f -> !f.code().startsWith("BALLOT_")).toList()))
                    throw new IllegalStateException("Нужны проверенный проект, подтверждённый состав, положительное тайное и подтверждённое открытое голосование");
                ProjectRules.reason(reason); status = "ACCEPTED";
            } else throw new IllegalArgumentException("Неизвестное действие");
        }
        var meeting = "REOPEN".equals(action) ? emptyMeeting() : p.meeting();
        return projects.append(new Project(id, p.snapshotId(), p.cardRevision(), p.version() + 1, status, actor.trim(), Instant.now(), reason == null ? action : reason,
                p.templateVersion(), p.facts(), p.sections(), p.publications(), p.specialtyMappings(), p.policy(), meeting), expected);
    }
    public Project selectTemplate(UUID id, UUID templateId, int expected, String actor, String reason) {
        ProjectRules.actor(actor); ProjectRules.reason(reason); var p = current(id); expected(p, expected); ProjectRules.writable(p.status());
        var template = templates.find(templateId); var defense = defenses.findById(id).orElseThrow();
        var scope=templates.eligibility(templateId,defense.degree().name(),defense.councilCode(),defense.scheduledDate()).stream().filter(i->!i.code().equals("APPROVAL")).toList();
        if(!scope.isEmpty())throw new IllegalArgumentException(scope.getFirst().message());
        if (!template.degree().equals(defense.degree().name()) || !template.council().isBlank() && !template.council().equals(defense.councilCode()))
            throw new IllegalArgumentException("Шаблон относится к другой степени или другому совету");
        var m = p.meeting();
        return projects.append(new Project(id, p.snapshotId(), p.cardRevision(), p.version() + 1, "DRAFT", actor.trim(), Instant.now(), reason,
                "uploaded:" + templateId, p.facts(), p.sections().stream().map(s -> new Section(s.id(), s.title(), s.text(), s.manual(), false, s.bases(), s.claims())).toList(),
                p.publications(), p.specialtyMappings(), p.policy(), new Meeting(m.members(), m.forVotes(), m.againstVotes(), m.invalidVotes(), m.rosterConfirmed(), false, m.remarks(), m.responses())), expected);
    }
    public Project acceptOffline(UUID id, int expected, String actor, String reason, String filename, byte[] content, boolean confirmed) {
        ProjectRules.actor(actor); ProjectRules.reason(reason);
        var old = current(id); expected(old, expected); ProjectRules.writable(old.status());
        if (!confirmed) throw new IllegalArgumentException("Подтвердите, что загружен именно принятый советом текст");
        var m = old.meeting(); var policy = old.policy();
        var ballot = arithmetic.evaluate(m.members().size(), (int)m.members().stream().filter(Member::present).count(),
                m.forVotes(), m.againstVotes(), m.invalidVotes(), policy.quorumNumerator(), policy.quorumDenominator(), policy.voteNumerator(), policy.voteDenominator());
        if (!policy.confirmed() || policy.basis().isBlank() || !m.rosterConfirmed() || !ballot.status().equals("POSITIVE"))
            throw new IllegalStateException("Для аварийного восстановления внесите и подтвердите состав, правила и положительное тайное голосование");
        String text = uploadedText.docx(filename, content);
        String sha = java.util.HexFormat.of().formatHex(digest(content));
        String safeName = filename.replace('\\', '/'); safeName = safeName.substring(safeName.lastIndexOf('/') + 1);
        var accepted = new Project(id, old.snapshotId(), old.cardRevision(), expected + 1, "ACCEPTED", actor.strip(), Instant.now(),
                "Принятый вне приложения DOCX: " + safeName + "; SHA-256 " + sha + ". " + reason,
                old.templateVersion(), old.facts(), List.of(new Section("offlineAcceptedText", "Текст, принятый советом вне приложения", text, true, true, List.of())),
                old.publications(), old.specialtyMappings(), policy,
                new Meeting(m.members(), m.forVotes(), m.againstVotes(), m.invalidVotes(), true, true, m.remarks(), m.responses()));
        return projects.appendOffline(accepted, expected, new ProjectRepository.OfflineDocument(safeName, sha, content));
    }
    private static byte[] digest(byte[] content) {
        try { return java.security.MessageDigest.getInstance("SHA-256").digest(content); }
        catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
    public Project prepareSection(UUID id, String sectionId, int expected, String actor, String reason, boolean replaceManual) {
        ProjectRules.actor(actor); ProjectRules.reason(reason);
        var p = current(id); expected(p, expected); ProjectRules.writable(p.status());
        var snapshot = snapshot(id, p.snapshotId()); var review = corrections.find(id, p.snapshotId());
        var inputs = ProjectInputs.collect(snapshot, review, defenses.findById(id).orElseThrow());
        if (p.cardRevision() != review.revision() || inputs.stream().anyMatch(f -> p.facts().stream().noneMatch(old -> old.key().equals(f.key()) && old.fingerprint().equals(f.fingerprint()))))
            throw new IllegalStateException("Карточка изменилась. Сначала обновите основания проекта.");
        var section = p.sections().stream().filter(s -> s.id().equals(sectionId)).findFirst().orElseThrow(() -> new IllegalArgumentException("Неизвестный раздел"));
        if (section.manual() && !replaceManual) throw new IllegalStateException("Раздел содержит ручные правки. Их замена требует явного подтверждения; прежняя редакция останется в истории.");
        requireLatestSnapshot(id, p.snapshotId());
        var prepared = ProjectStatements.prepare(section, p.facts(), actor.trim(), Instant.now());
        if (prepared.claims().stream().flatMap(c -> c.bases().stream()).flatMap(b -> b.sources().stream()).anyMatch(s -> !ProjectChecks.sourceExists(snapshot, s)))
            throw new IllegalStateException("Цитата не найдена на сохранённой странице. Проверьте источник перед автоматической сборкой раздела.");
        var sections = p.sections().stream().map(s -> s.id().equals(sectionId) ? prepared : s).toList();
        var m = p.meeting();
        return projects.append(new Project(id, p.snapshotId(), p.cardRevision(), p.version() + 1, "DRAFT", actor.trim(), Instant.now(), reason,
                p.templateVersion(), p.facts(), sections, p.publications(), p.specialtyMappings(), p.policy(),
                new Meeting(m.members(), m.forVotes(), m.againstVotes(), m.invalidVotes(), m.rosterConfirmed(), false, m.remarks(), m.responses())), expected);
    }
    public List<String> segmentText(String text) {
        ProjectRules.text(text, 200000, "текст раздела");
        var statements = ru.mirea.dissertation.conclusion.domain.StatementText.split(text);
        if (statements.size() > 500) throw new IllegalArgumentException("В разделе допускается до 500 утверждений");
        return statements;
    }
    public SynthesisInput synthesisInput(UUID id, String sectionId, int expected) {
        var p = current(id); expected(p, expected); ProjectRules.writable(p.status());
        if (List.of("identity", "evaluation").contains(sectionId)) throw new IllegalArgumentException("Реквизиты и вывод совета не передаются на смысловую генерацию");
        var section = p.sections().stream().filter(s -> s.id().equals(sectionId)).findFirst().orElseThrow(() -> new IllegalArgumentException("Неизвестный раздел"));
        var snapshot = snapshot(id, p.snapshotId()); var review = corrections.find(id, p.snapshotId());
        var inputs = ProjectInputs.collect(snapshot, review, defenses.findById(id).orElseThrow());
        if (p.cardRevision() != review.revision() || inputs.stream().anyMatch(f -> p.facts().stream().noneMatch(old -> old.key().equals(f.key()) && old.fingerprint().equals(f.fingerprint()))))
            throw new ProjectConflict("Карточка изменилась. Обновите основания перед генерацией.");
        requireLatestSnapshot(id, p.snapshotId());
        if (section.bases().isEmpty()) throw new IllegalStateException("Выберите поля-основания раздела и подтвердите их в карточке проекта.");
        var sources = new ArrayList<SynthesisSource>(); var seen = new HashSet<String>(); int length = 0;
        for (String key : section.bases()) {
            var fact = p.facts().stream().filter(f -> f.key().equals(key)).findFirst().orElseThrow(() -> new IllegalStateException("Основание раздела не найдено"));
            if (fact.value().isBlank() || key.startsWith("retained.")) throw new IllegalStateException("Заполните актуальное поле-основание: " + fact.label());
            if (fact.sources().isEmpty()) throw new IllegalStateException("У поля нет цитаты для генерации: " + fact.label());
            for (var source : fact.sources()) {
                if (!ProjectChecks.sourceExists(snapshot, source)) throw new IllegalStateException("Цитата не найдена на сохранённой странице: " + fact.label());
                if (!seen.add(key + "\n" + source)) continue;
                length += source.quote().length();
                sources.add(new SynthesisSource("e" + (sources.size() + 1), key, fact.label(), fact.confirmed(), source));
            }
        }
        if (sources.size() > 48 || length > 32000) throw new IllegalArgumentException("Слишком много оснований для одного раздела: выберите до 48 фрагментов суммарно до 32 000 символов. Фрагменты не обрезаются автоматически.");
        return new SynthesisInput(id, p.version(), p.snapshotId(), p.cardRevision(), section.id(), section.title(), section.manual(), sources,
                ProjectInputs.hash(p.version() + ":" + p.snapshotId() + ":" + p.cardRevision() + ":" + section.id() + ":" + sources));
    }
    public Project applySynthesis(UUID id, String sectionId, int expected, UUID runId, List<SynthesizedClaim> candidates,
                                  String generatorVersion, String actor, String reason, boolean replaceManual) {
        ProjectRules.actor(actor); ProjectRules.reason(reason); Objects.requireNonNull(runId);
        String marker = "/run:" + runId;
        // If the process stopped after append but before marking the job, a retry returns the same immutable revision.
        var applied = projects.version(id, expected + 1).filter(p -> p.sections().stream().anyMatch(s -> s.id().equals(sectionId) && !s.claims().isEmpty()
                && s.claims().stream().allMatch(c -> c.generatorVersion().endsWith(marker))));
        if (applied.isPresent()) return applied.get();
        var input = synthesisInput(id, sectionId, expected); var issues = SynthesisGrounding.inspect(input, candidates);
        if (!issues.isEmpty()) throw new IllegalArgumentException("Результат генерации не прошёл проверку оснований: " + issues.getFirst().code());
        if (candidates.stream().flatMap(c -> c.citations().stream()).anyMatch(c -> input.sources().stream().anyMatch(s -> s.id().equals(c.sourceId()) && !s.confirmed())))
            throw new IllegalStateException("Сначала подтвердите поля-источники и выполните генерацию по проверенной редакции. Предварительный результат не включается в проект.");
        ProjectRules.text(generatorVersion, 500, "версия генератора");
        var p = current(id); expected(p, expected);
        var prior = p.sections().stream().filter(s -> s.id().equals(sectionId)).findFirst().orElseThrow();
        if (prior.manual() && !replaceManual) throw new IllegalStateException("Подтвердите замену ручной редакции раздела. Прежний текст останется в истории.");
        var claims = new ArrayList<Claim>(); Instant now = Instant.now();
        for (var candidate : candidates) {
            var grouped = new LinkedHashMap<String, List<Source>>();
            for (var citation : candidate.citations()) {
                var packet = input.sources().stream().filter(s -> s.id().equals(citation.sourceId())).findFirst().orElseThrow();
                var src = packet.source();
                grouped.computeIfAbsent(packet.factKey(), k -> new ArrayList<>()).add(new Source(src.snapshotId(), src.documentId(), src.sha256(), src.filename(), src.page(), citation.quote(), src.method()));
            }
            var bases = grouped.entrySet().stream().map(entry -> {
                var fact = p.facts().stream().filter(f -> f.key().equals(entry.getKey())).findFirst().orElseThrow();
                return new ClaimBasis(fact.key(), fact.fingerprint(), fact.value(), entry.getValue().stream().distinct().toList());
            }).toList();
            claims.add(new Claim(UUID.randomUUID().toString(), candidate.text(), "MODEL_SYNTHESIS", false, bases, actor.trim(), now, generatorVersion + marker));
        }
        var keys = claims.stream().flatMap(c -> c.bases().stream()).map(ClaimBasis::factKey).distinct().toList();
        var section = new Section(prior.id(), prior.title(), ProjectStatements.join(claims), false, false, keys, claims); var m = p.meeting();
        return projects.append(new Project(id, p.snapshotId(), p.cardRevision(), expected + 1, "DRAFT", actor.trim(), now, reason,
                p.templateVersion(), p.facts(), p.sections().stream().map(s -> s.id().equals(sectionId) ? section : s).toList(), p.publications(), p.specialtyMappings(), p.policy(),
                new Meeting(m.members(), m.forVotes(), m.againstVotes(), m.invalidVotes(), m.rosterConfirmed(), false, m.remarks(), m.responses())), expected);
    }
    public TranscriptReport compareTranscript(UUID id, String text) {
        ProjectRules.text(text, 2000000, "стенограмма");
        var p = current(id);
        if (p.status().equals("FORMALIZED")) p = projects.history(id).stream().filter(v -> v.status().equals("ACCEPTED"))
                .max(Comparator.comparingInt(Project::version)).orElseThrow();
        if (!p.status().equals("ACCEPTED")) throw new IllegalStateException("Сверка выполняется с зафиксированной принятой редакцией");
        if (text.isBlank()) throw new IllegalArgumentException("Добавьте текст стенограммы");
        String normalized = text.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
        var acceptedProject = p;
        var findings = p.facts().stream().filter(f -> ProjectRules.REQUIRED_FACTS.contains(f.key())).map(f -> new Finding("TRANSCRIPT_EXACT_MATCH",
                f.value().isBlank() ? "INSUFFICIENT_DATA" : normalized.contains(f.value().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ")) ? "FOUND" : "REQUIRES_REVIEW",
                "Буквальная сверка: " + f.label() + " — " + f.value() + ". Отсутствие совпадения не доказывает расхождение по смыслу.", List.of(f.key()), "transcript-meeting-2/project-" + acceptedProject.version())).toList();
        var m = p.meeting();
        var comparisons = ru.mirea.dissertation.conclusion.domain.TranscriptChecks.compare(text, m.remarks(), m.responses(),
                m.members().isEmpty() ? null : (int)m.members().stream().filter(Member::present).count(), m.forVotes(), m.againstVotes(), m.invalidVotes())
                .stream().map(c -> new TranscriptComparison(c.key(), c.label(), c.recordedValue(), c.status(), c.message(),
                        c.fragments().stream().map(f -> new TranscriptFragment(f.start(), f.end(), f.quote())).toList())).toList();
        var report = new TranscriptReport(UUID.randomUUID(), id, p.version(), Instant.now(), ProjectInputs.hash(text), findings, comparisons);
        transcripts.save(report, text); return report;
    }
    public List<TranscriptReport> transcriptReports(UUID id) { return transcripts.list(id); }
    public String transcriptSource(UUID id, UUID reportId) {
        return transcripts.find(id, reportId).orElseThrow(() -> new NoSuchElementException("Стенограмма не найдена в этой защите")).text();
    }
    public DefenseCard exportCard(UUID id, int version) {
        var p = version(id, version);
        return new DefenseCard(id, version, Instant.now(), defenses.findById(id).orElseThrow(), p, snapshot(id, p.snapshotId()),
                corrections.find(id, p.snapshotId()), history(id).stream().filter(r -> r.version() <= version).toList(),templateChain(p));
    }
    public byte[] docx(UUID id, int version) {
        var p = version(id, version); var original = projects.offlineDocument(id, version);
        if (original.isEmpty() && p.status().equals("FORMALIZED")) original = projects.history(id).stream()
                .filter(v -> v.version() < version && v.status().equals("ACCEPTED")).max(Comparator.comparingInt(Project::version))
                .flatMap(v -> projects.offlineDocument(id, v.version()));
        return original.map(ProjectRepository.OfflineDocument::content).orElseGet(() -> documents.render(p));
    }
    private DefenseExtractions.Snapshot snapshot(UUID id, UUID snapshot) { return extractions.find(id, snapshot).orElseThrow(() -> new NoSuchElementException("Версия карточки не найдена")); }
    private static Meeting emptyMeeting() { return new Meeting(List.of(), null, null, null, false, false, "", ""); }
    private static void expected(Project p, int expected) { if (p.version() != expected) throw conflict(); }
    private static ProjectConflict conflict() { return new ProjectConflict("Проект изменился. Обновите сохранённую версию; несохранённый текст остаётся в браузере."); }
}
