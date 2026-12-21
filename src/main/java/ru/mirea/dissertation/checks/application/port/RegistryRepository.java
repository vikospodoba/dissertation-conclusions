package ru.mirea.dissertation.checks.application.port;
import java.util.*;
import ru.mirea.dissertation.checks.application.api.CheckRegistry.Version;
public interface RegistryRepository {
    void append(Version version,int expectedVersion);
    List<Version> list();
    Optional<Version> find(UUID id);
}
