package ru.mirea.dissertation.conclusion.application.usecase;
import static org.assertj.core.api.Assertions.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import ru.mirea.dissertation.conclusion.application.api.ConclusionProjects.*;
class ExtractedPublicationsTest {
    @Test void importsUnverifiedEntriesWithoutReplacingHumanEditsOrCountingThemAsQualifying(){
        var old=new Publication("manual","Ручная исправленная запись. 2026.","QUALIFYING","manual-key",true);
        var facts=List.of(ProjectInputs.fact("document.doc-1.publication.1","Публикация 1","1. Новая запись. Журнал. 2026.",false,List.of()),
                ProjectInputs.fact("document.doc-2.publication.1","Публикация 1","1. Новая запись. Журнал. 2026.",false,List.of()),
                ProjectInputs.fact("document.doc-1.publicationCategory.1","Категория","В журналах ВАК",false,List.of()));
        var result=ProjectInputs.extractedPublications(facts,List.of(old));assertThat(result).hasSize(2);assertThat(result.getFirst()).isEqualTo(old);
        assertThat(result.get(1).verified()).isFalse();assertThat(result.get(1).category()).isEqualTo("OTHER");
        assertThat(ProjectInputs.extractedPublications(facts,result)).isEqualTo(result);
        var edited=new Publication(result.get(1).id(),"Исправленная вручную запись вместо исходной", "QUALIFYING",result.get(1).sourceKey(),true);
        assertThat(ProjectInputs.extractedPublications(List.of(facts.getFirst()),List.of(edited))).containsExactly(edited);
    }
}
