package ru.mirea.dissertation.documents;
import static org.assertj.core.api.Assertions.*;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import ru.mirea.dissertation.documents.domain.ExtractionMap;
class CoverIdentityTest {
    @Test void uppercaseApplicantIsNotMistakenForTitleOrOrganization(){
        String text="ФЕДЕРАЛЬНОЕ ГОСУДАРСТВЕННОЕ УЧРЕЖДЕНИЕ\nНа правах рукописи\nНОЕВ АЛЕКСЕЙ НИКОЛАЕВИЧ\nУПРАВЛЯЕМЫЕ СВЕТОМ БЛОКАТОРЫ НАТРИЕВЫХ КАНАЛОВ:\nСИНТЕЗ И ФОТОИЗОМЕРИЗАЦИЯ\n1.4.9. Биоорганическая химия";
        var applicant=Pattern.compile(ExtractionMap.fields("ABSTRACT").get("applicant")).matcher(text);assertThat(applicant.find()).isTrue();assertThat(applicant.group().strip()).isEqualTo("НОЕВ АЛЕКСЕЙ НИКОЛАЕВИЧ");
        var title=Pattern.compile(ExtractionMap.fields("ABSTRACT").get("title")).matcher(text).region(ExtractionMap.titleRegionStart(text),text.length());var values=new java.util.ArrayList<String>();while(title.find())values.add(title.group());
        assertThat(values).singleElement().asString().contains("БЛОКАТОРЫ").doesNotContain("НОЕВ","УЧРЕЖДЕНИЕ");
    }
    @Test void normalAndWrappedNamesRemainRecognized(){for(String name:new String[]{"Иванов Иван Иванович","Иванов\nИван Иванович"}){var matcher=Pattern.compile(ExtractionMap.fields("DISSERTATION").get("applicant")).matcher("На правах рукописи\n"+name+"\nТЕМА ДИССЕРТАЦИИ");assertThat(matcher.find()).isTrue();assertThat(matcher.group()).isEqualTo(name);}}
}
