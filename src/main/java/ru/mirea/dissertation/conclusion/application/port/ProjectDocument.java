package ru.mirea.dissertation.conclusion.application.port;
import ru.mirea.dissertation.conclusion.application.api.ConclusionProjects.Project;
public interface ProjectDocument { byte[] render(Project project); }
