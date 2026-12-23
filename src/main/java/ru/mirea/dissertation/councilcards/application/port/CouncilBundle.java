package ru.mirea.dissertation.councilcards.application.port;
import java.util.List;
import ru.mirea.dissertation.councilcards.application.api.CouncilCards.*;
public interface CouncilBundle {
    Profile profile();
    List<Sample> samples();
    byte[] template();
}
