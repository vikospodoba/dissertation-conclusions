package ru.mirea.dissertation.councilcards.infrastructure.persistence;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;
import ru.mirea.dissertation.councilcards.application.api.CouncilCards.Card;
import ru.mirea.dissertation.councilcards.application.port.CouncilCardRepository;
@Repository @Profile("dev")
class InMemoryCouncilCardRepository implements CouncilCardRepository {
    private final Map<UUID,List<Card>> cards=new HashMap<>();
    public synchronized Optional<Card> current(UUID id){var versions=cards.get(id);return versions==null?Optional.empty():Optional.of(versions.getLast());}
    public synchronized List<Card> history(UUID id){return List.copyOf(cards.getOrDefault(id,List.of()));}
    public synchronized Card append(Card card,int expected) {
        if(current(card.defenseId()).map(Card::version).orElse(0)!=expected||card.version()!=expected+1)
            throw new IllegalStateException("Карточка изменилась. Обновите страницу.");
        cards.computeIfAbsent(card.defenseId(),id->new ArrayList<>()).add(card);return card;
    }
}
