package ru.mirea.dissertation.checks.application.api;

import java.time.*;
import java.util.*;

/** Shared immutable editions; policy content and its approval are supplied by the local operator. */
public interface CheckRegistry {
    Version publish(Publish command);
    List<Version> list();
    Version find(UUID id);
    List<Result> evaluate(Version version, Context context);
    List<String> applicability(Version version, Context context);
    record Rule(String code,String label,String type,String factKey,String rightFactKey,String sourceField,
                List<String> documentKinds,String normalization,Long minimum,Long maximum,String basis,boolean blocking,boolean optional) {
        public Rule { documentKinds=documentKinds==null?List.of():List.copyOf(documentKinds); }
    }
    record PublicationRule(String id,String label,List<String> categories,Integer minimum,String applicability,String applicabilityReason,String basis) {
        public PublicationRule { categories=categories==null?List.of():List.copyOf(categories); }
    }
    record PublicationPolicy(Integer minimumPublications,List<PublicationRule> rules) {
        public PublicationPolicy { rules=rules==null?List.of():List.copyOf(rules); }
    }
    record Voting(int quorumNumerator,int quorumDenominator,int voteNumerator,int voteDenominator) {}
    record Publish(String code,int expectedVersion,String title,String actor,String approvalBasis,LocalDate validFrom,LocalDate validTo,
                   String degree,String council,String specialty,List<Rule> rules,PublicationPolicy publications,Voting voting) {}
    record Version(UUID id,String code,int version,String title,String actor,Instant createdAt,String approvalBasis,
                   LocalDate validFrom,LocalDate validTo,String degree,String council,String specialty,List<Rule> rules,
                   PublicationPolicy publications,Voting voting,String sha256) {
        public Version { rules=List.copyOf(rules); }
    }
    record Observation(String field,String documentId,String kind,String filename,String value,String quote,int page,String sha256,UUID snapshotId,String method) {}
    record Value(String key,String value,boolean confirmed,List<Observation> sources,boolean manual,String confirmedBy,Instant confirmedAt) {
        public Value { sources=List.copyOf(sources); }
        public Value(String key,String value,boolean confirmed,List<Observation> sources){this(key,value,confirmed,sources,false,"",null);}
    }
    record Document(String id,String kind) {}
    record Context(String degree,String council,String specialty,LocalDate date,List<Value> facts,List<Observation> originalValues,List<Document> documents) {
        public Context { facts=List.copyOf(facts);originalValues=List.copyOf(originalValues);documents=List.copyOf(documents); }
    }
    record Result(String code,String label,String status,String message,boolean blocking,List<String> fields,List<Observation> inputs,String registryVersion,String basis) {
        public Result { fields=List.copyOf(fields);inputs=List.copyOf(inputs); }
    }
}
