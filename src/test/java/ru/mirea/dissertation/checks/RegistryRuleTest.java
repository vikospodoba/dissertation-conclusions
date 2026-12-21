package ru.mirea.dissertation.checks;

import static org.assertj.core.api.Assertions.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import ru.mirea.dissertation.checks.domain.RegistryRule;
import ru.mirea.dissertation.checks.domain.RegistryRule.*;

class RegistryRuleTest {
    RegistryRule rule(String type,String key,Long minimum,Long maximum,boolean optional){return new RegistryRule(type,key,"right","title",List.of("ABSTRACT","DISSERTATION"),"TEXT",minimum,maximum,optional);}
    @Test void wildcardRequiresEveryFoundValueToBeConfirmed(){
        var r=rule("REQUIRED","document.*.author",null,null,false);r.validate();
        assertThat(r.evaluate(List.of(new Value("document.a.author","Иванов",true),new Value("document.b.author","Петров",false)),List.of(),Set.of()).status()).isEqualTo("INSUFFICIENT_DATA");
        assertThat(r.evaluate(List.of(new Value("document.a.author","Иванов",true)),List.of(),Set.of()).status()).isEqualTo("PASS");
    }
    @Test void conditionalAbsenceIsNotASuccess(){
        assertThat(rule("REQUIRED","missing",null,null,true).evaluate(List.of(),List.of(),Set.of()).status()).isEqualTo("NOT_APPLICABLE");
        assertThat(rule("REQUIRED","missing",null,null,false).evaluate(List.of(),List.of(),Set.of()).status()).isEqualTo("INSUFFICIENT_DATA");
    }
    @Test void repeatedWildcardsRemainLiteralGlobPatterns(){
        assertThat(rule("REQUIRED","document.**.author",null,null,false).matches("document.one.author")).isTrue();
        assertThat(rule("REQUIRED","document.*.author",null,null,false).matches("documentXoneXauthor")).isFalse();
        assertThat(rule("REQUIRED","*a".repeat(80)+"b",null,null,false).matches("a".repeat(500))).isFalse();
    }
    @Test void integerRangeRefusesOcrCharactersAndUnitsAndChecksBothBounds(){
        var r=rule("INTEGER_RANGE","count",10L,20L,false);r.validate();
        for(String text:List.of("I5","15 публикаций","1.5","9999999999999999999"))assertThat(r.evaluate(List.of(new Value("count",text,true)),List.of(),Set.of()).status()).isEqualTo("INSUFFICIENT_DATA");
        assertThat(r.evaluate(List.of(new Value("count","9",true)),List.of(),Set.of()).status()).isEqualTo("FAIL");
        assertThat(r.evaluate(List.of(new Value("count","21",true)),List.of(),Set.of()).status()).isEqualTo("FAIL");
        assertThat(r.evaluate(List.of(new Value("count","15",true)),List.of(),Set.of()).status()).isEqualTo("PASS");
    }
    @Test void fieldEqualityUsesConfiguredNormalization(){
        var r=rule("FIELD_EQUAL","left",null,null,false);r.validate();
        assertThat(r.evaluate(List.of(new Value("left","  Орёл  Иванов ",true),new Value("right","орел Иванов",true)),List.of(),Set.of()).status()).isEqualTo("PASS");
        assertThat(r.evaluate(List.of(new Value("left","А",true),new Value("right","Б",true)),List.of(),Set.of()).status()).isEqualTo("FAIL");
    }
    @Test void sourceComparisonRequiresDistinctDocumentsAndAllKinds(){
        var r=rule("SOURCE_AGREEMENT","",null,null,true);r.validate();
        assertThat(r.evaluate(List.of(),List.of(),Set.of()).status()).isEqualTo("NOT_APPLICABLE");
        var a=new Original("one","ABSTRACT","Тема");
        assertThat(r.evaluate(List.of(),List.of(a,a),Set.of("ABSTRACT","DISSERTATION")).status()).isEqualTo("INSUFFICIENT_DATA");
        assertThat(r.evaluate(List.of(),List.of(a,new Original("two","DISSERTATION","Другая тема")),Set.of("ABSTRACT","DISSERTATION")).status()).isEqualTo("FAIL");
        assertThat(r.evaluate(List.of(),List.of(a,new Original("two","DISSERTATION","тема")),Set.of("ABSTRACT","DISSERTATION")).status()).isEqualTo("PASS");
    }
    @Test void ambiguousSpecialtiesAndExecutableExpressionsAreRejected(){
        assertThat(RegistryRule.normalize("2.2.6 и 2.2.7","SPECIALTY_CODE")).isNull();
        assertThat(RegistryRule.normalize("24.2.326.01","SPECIALTY_CODE")).isNull();
        assertThat(RegistryRule.normalize("2.2.666","SPECIALTY_CODE")).isNull();
        assertThat(RegistryRule.normalize("Специальность 2.2.6.","SPECIALTY_CODE")).isEqualTo("2.2.6");
        assertThatThrownBy(()->rule("REQUIRED","${script()}",null,null,false).validate()).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->rule("INTEGER_RANGE","count",20L,10L,false).validate()).isInstanceOf(IllegalArgumentException.class);
    }
}
