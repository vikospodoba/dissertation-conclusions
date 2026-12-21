package ru.mirea.dissertation.audit.application.api;
import java.time.Instant;
import java.util.*;
public interface AuditTrail {
    void record(UUID defenseId, String action, String actor, String resource);
    List<Entry> list(UUID defenseId);
    record Entry(UUID id,UUID defenseId,Instant createdAt,String action,String actor,String resource) {}
}
