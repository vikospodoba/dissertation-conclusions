package ru.mirea.dissertation.conclusion.application.usecase;

import java.util.*;
import ru.mirea.dissertation.checks.application.api.CheckRegistry;
import ru.mirea.dissertation.conclusion.application.api.ConclusionProjects.*;
import ru.mirea.dissertation.defense.application.api.DefenseResult;
import ru.mirea.dissertation.documents.application.api.DefenseExtractions;

final class RegistryBindings {
    private RegistryBindings(){}
    static Policy policy(CheckRegistry.Version v,boolean complete){
        var m=v.voting();
        return new Policy("",v.publications().minimumPublications(),m.quorumNumerator(),m.quorumDenominator(),m.voteNumerator(),m.voteDenominator(),false,v.approvalBasis(),
                v.publications().rules().stream().map(r->new PublicationRule(r.id(),r.label(),r.categories(),r.minimum(),r.applicability(),r.applicabilityReason(),r.basis())).toList(),complete,v);
    }
    static boolean sameRules(Policy a,Policy b){
        return Objects.equals(a.minimumPublications(),b.minimumPublications())&&a.quorumNumerator()==b.quorumNumerator()&&a.quorumDenominator()==b.quorumDenominator()
                &&a.voteNumerator()==b.voteNumerator()&&a.voteDenominator()==b.voteDenominator()&&a.basis().equals(b.basis())&&a.publicationRules().equals(b.publicationRules());
    }
    static CheckRegistry.Context context(Project p,DefenseExtractions.Snapshot s,DefenseResult d){
        var raw=new ArrayList<CheckRegistry.Observation>();
        for(var doc:s.card().documents()){
            doc.fields().forEach((key,field)->field.values().forEach(e->raw.add(new CheckRegistry.Observation(key,doc.id(),doc.kind(),doc.filename(),e.value(),e.quote(),e.page(),doc.sha256(),s.id(),e.method()))));
            for(var person:doc.participants())person.fields().forEach((key,field)->field.values().forEach(e->raw.add(new CheckRegistry.Observation("participant."+person.role()+"."+key,doc.id(),doc.kind(),doc.filename(),e.value(),e.quote(),e.page(),doc.sha256(),s.id(),e.method()))));
        }
        var facts=p.facts().stream().map(f->new CheckRegistry.Value(f.key(),f.value(),f.confirmed(),f.sources().stream().map(src->new CheckRegistry.Observation(f.key(),src.documentId(),
                s.card().documents().stream().filter(doc->doc.id().equals(src.documentId())).map(doc->doc.kind()).findFirst().orElse("UNKNOWN"),src.filename(),f.value(),src.quote(),src.page(),src.sha256(),src.snapshotId(),src.method())).toList(),f.manual(),f.confirmedBy(),f.confirmedAt())).toList();
        String specialty=p.facts().stream().filter(f->f.key().equals("identity.specialty")).map(Fact::value).findFirst().orElse("");
        return new CheckRegistry.Context(d.degree().name(),d.councilCode(),specialty,d.scheduledDate(),facts,raw,
                s.card().documents().stream().map(doc->new CheckRegistry.Document(doc.id(),doc.kind())).toList());
    }
}
