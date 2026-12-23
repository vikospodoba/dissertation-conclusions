package ru.mirea.dissertation.councilcards.infrastructure.persistence;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.json.JsonMapper;
import ru.mirea.dissertation.councilcards.application.api.CouncilCards.Card;
import ru.mirea.dissertation.councilcards.application.port.CouncilCardRepository;
@Repository @Profile("postgres & !dev")
class PostgresCouncilCardRepository implements CouncilCardRepository {
    private final JdbcClient jdbc;private final JsonMapper json;
    PostgresCouncilCardRepository(JdbcClient jdbc,JsonMapper json){this.jdbc=jdbc;this.json=json;}
    public Optional<Card> current(UUID id){return jdbc.sql("SELECT card_json FROM council_field_cards WHERE defense_id=:id ORDER BY version DESC LIMIT 1")
            .param("id",id).query((r,n)->json.readValue(r.getString(1),Card.class)).optional();}
    public List<Card> history(UUID id){return jdbc.sql("SELECT card_json FROM council_field_cards WHERE defense_id=:id ORDER BY version")
            .param("id",id).query((r,n)->json.readValue(r.getString(1),Card.class)).list();}
    @Transactional public Card append(Card card,int expected) {
        if(jdbc.sql("SELECT id FROM defenses WHERE id=:id FOR UPDATE").param("id",card.defenseId()).query(UUID.class).optional().isEmpty())throw new NoSuchElementException("Защита не найдена");
        if(current(card.defenseId()).map(Card::version).orElse(0)!=expected||card.version()!=expected+1)throw new IllegalStateException("Карточка изменилась. Обновите страницу.");
        var latest=jdbc.sql("SELECT id FROM defense_extractions WHERE defense_id=:id ORDER BY version DESC LIMIT 1").param("id",card.defenseId()).query(UUID.class).optional();
        if(latest.isEmpty()||!latest.get().equals(card.snapshotId()))throw new IllegalStateException("Комплект документов изменился. Обновите основания карточки.");
        jdbc.sql("INSERT INTO council_field_cards(defense_id,version,snapshot_id,card_json) VALUES (:id,:v,:s,CAST(:j AS jsonb))")
                .param("id",card.defenseId()).param("v",card.version()).param("s",card.snapshotId()).param("j",json.writeValueAsString(card)).update();
        return card;
    }
}
