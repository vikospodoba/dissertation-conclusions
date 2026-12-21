package ru.mirea.dissertation.audit.application.port;
import java.util.*;
import ru.mirea.dissertation.audit.application.api.AuditTrail.Entry;
public interface AuditRepository { void append(Entry entry); List<Entry> list(UUID defenseId); }
