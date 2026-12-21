package ru.mirea.dissertation.templates.application.port;
import java.util.*;
import ru.mirea.dissertation.templates.application.api.TemplateCatalog.Entry;
public interface TemplateRepository { void save(Entry entry,byte[] content); void append(Entry entry,byte[] content,int expectedVersion); List<Entry> list(); Optional<Entry> find(UUID id); byte[] original(UUID id); }
