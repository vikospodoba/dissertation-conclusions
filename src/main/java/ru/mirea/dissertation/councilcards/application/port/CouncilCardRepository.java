package ru.mirea.dissertation.councilcards.application.port;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import ru.mirea.dissertation.councilcards.application.api.CouncilCards.Card;
public interface CouncilCardRepository {
    Optional<Card> current(UUID defenseId);
    List<Card> history(UUID defenseId);
    Card append(Card card,int expectedVersion);
}
