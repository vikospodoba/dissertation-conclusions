package ru.mirea.dissertation.templates.application.api;
import java.time.Instant;
import java.util.*;
public interface TemplateCatalog {
    Entry upload(String filename,byte[] content,String degree,String council,String actor,String approvalBasis);
    List<Entry> list();
    Entry find(UUID id);
    byte[] original(UUID id);
    byte[] fill(UUID id,Map<String,String> values,List<String> annotations,String versionLabel);
    Entry publish(Definition definition, String filename, byte[] content);
    List<Entry> chain(UUID id);
    List<Issue> eligibility(UUID id, String degree, String council, java.time.LocalDate date);
    record Issue(String code,String message) {}
    record Definition(String code,int expectedVersion,String level,UUID parentId,String degree,String council,
                      java.time.LocalDate validFrom,java.time.LocalDate validTo,String actor,String approvalBasis,List<String> requiredPlaceholders) {}
    record Entry(UUID id,String filename,String sha256,String degree,String council,String actor,Instant createdAt,
                 String approvalBasis,List<String> placeholders,String code,Integer version,String level,UUID parentId,
                 java.time.LocalDate validFrom,java.time.LocalDate validTo,List<String> requiredPlaceholders) {
        public Entry { version=version==null?0:version; placeholders=List.copyOf(placeholders); level=level==null?"LEGACY":level; code=code==null?"":code;
            requiredPlaceholders=requiredPlaceholders==null?List.of():List.copyOf(requiredPlaceholders); }
        public Entry(UUID id,String filename,String sha256,String degree,String council,String actor,Instant createdAt,String approvalBasis,List<String> placeholders) {
            this(id,filename,sha256,degree,council,actor,createdAt,approvalBasis,placeholders,"",0,"LEGACY",null,null,null,List.of());
        }
    }
}
