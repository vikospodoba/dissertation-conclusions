package ru.mirea.dissertation.templates.infrastructure;
import static org.assertj.core.api.Assertions.*;
import java.io.*;
import java.util.*;
import java.util.zip.*;
import org.junit.jupiter.api.Test;
class Council02TemplateTest {
    @Test void suppliedTemplateHasSupportedSlotsAndLeavesCouncilDecisionsToHuman()throws Exception{
        var files=new NativeDocxTemplate();byte[] template=getClass().getResourceAsStream("/council/24.2.326.02/template.docx").readAllBytes();
        var slots=files.inspect(template);assertThat(slots).contains("fact.F011","fact.F025","fact.F076","fact.F077","publications","fact.F088");assertThat(slots).noneMatch(s->s.startsWith("meeting."));
        var values=new HashMap<String,String>();for(String slot:slots)values.put(slot,"Проверенное значение");values.put("publications","1. Первая работа\n2. Вторая работа");
        var parts=parts(template);var output=parts(files.fill(template,values,List.of("Источник, страница, точная цитата"),"Версия 1"));assertThat(output.keySet()).isEqualTo(parts.keySet());
        for(var p:parts.entrySet())if(!p.getKey().equals("word/document.xml"))assertThat(output.get(p.getKey())).isEqualTo(p.getValue());
        var xml=new String(output.get("word/document.xml"),java.nio.charset.StandardCharsets.UTF_8);assertThat(xml).doesNotContain("{{").contains("вносится после заседания","не предполагается","Источник, страница, точная цитата","Первая работа","Вторая работа");
    }
    private static Map<String,byte[]> parts(byte[] content)throws Exception{var out=new HashMap<String,byte[]>();try(var z=new ZipInputStream(new ByteArrayInputStream(content))){for(var e=z.getNextEntry();e!=null;e=z.getNextEntry())out.put(e.getName(),z.readAllBytes());}return out;}
}
