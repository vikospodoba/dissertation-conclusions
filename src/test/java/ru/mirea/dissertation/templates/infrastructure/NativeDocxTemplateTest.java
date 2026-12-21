package ru.mirea.dissertation.templates.infrastructure;
import static org.assertj.core.api.Assertions.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.*;
import org.junit.jupiter.api.Test;
class NativeDocxTemplateTest {
    private final NativeDocxTemplate files=new NativeDocxTemplate();
    @Test void preservesStylesAndRunFormattingAndEscapesReplacedValues()throws Exception{
        var input=docx("<w:p><w:pPr><w:jc w:val='center'/></w:pPr><w:r><w:rPr><w:b/></w:rPr><w:t>{{fact.identity.applicant}}</w:t></w:r></w:p><w:p><w:r><w:t>{{section.novelty}}</w:t></w:r></w:p>");
        assertThat(files.inspect(input)).containsExactly("fact.identity.applicant","section.novelty");
        var output=files.fill(input,Map.of("fact.identity.applicant","Иванов & Петров","section.novelty","Первая строка\nВторая строка"),List.of(),"Защита 123, версия 2");
        var parts=unzip(output);assertThat(parts.get("word/styles.xml")).isEqualTo("<styles>preserve bytes</styles>");
        assertThat(parts.get("word/document.xml")).contains("Иванов &amp; Петров","<w:b/>","<w:br/>","Вторая строка","Защита 123, версия 2").doesNotContain("{{");
    }
    @Test void rejectsSplitUnknownAndInlineSectionMarkers()throws Exception{
        assertThatThrownBy(()->files.inspect(docx("<w:p><w:r><w:t>{{fact.identity.</w:t></w:r><w:r><w:t>applicant}}</w:t></w:r></w:p>"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->files.inspect(docx("<w:p><w:r><w:t>Начало {{section.novelty}}</w:t></w:r></w:p>"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->files.inspect(docx("<w:p><w:r><w:t>{{section.unknown}}</w:t></w:r></w:p>"))).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void fillsPublicationAndMeetingBlocksAndSeparatesWorkingAnnotations()throws Exception{
        var input=docx("<w:p><w:r><w:t>{{publications}}</w:t></w:r></w:p><w:p><w:r><w:t>{{meeting.remarks}}</w:t></w:r></w:p>");
        assertThat(files.inspect(input)).containsExactly("publications","meeting.remarks");
        var xml=unzip(files.fill(input,Map.of("publications","1. Статья А\n2. Статья Б","meeting.remarks","Вопрос участника"),List.of("Источник и точная цитата"),"Редакция 2")).get("word/document.xml");
        assertThat(xml).contains("1. Статья А","2. Статья Б","Вопрос участника","pageBreakBefore","Источник и точная цитата").doesNotContain("{{");
        var factory=javax.xml.parsers.DocumentBuilderFactory.newInstance();factory.setNamespaceAware(true);
        var document=factory.newDocumentBuilder().parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
        var paragraphs=document.getElementsByTagNameNS("http://schemas.openxmlformats.org/wordprocessingml/2006/main","p");
        var contents=new ArrayList<String>();for(int i=0;i<paragraphs.getLength();i++)contents.add(paragraphs.item(i).getTextContent());
        assertThat(contents).contains("1. Статья А","2. Статья Б");
        assertThat(unzip(files.fill(input,Map.of(),List.of(),"Принятая редакция")).get("word/document.xml")).doesNotContain("Рабочие пометки");
    }
    private static byte[] docx(String text)throws Exception{var bytes=new ByteArrayOutputStream();try(var zip=new ZipOutputStream(bytes)){zip.putNextEntry(new ZipEntry("word/document.xml"));zip.write(("<w:document xmlns:w='http://schemas.openxmlformats.org/wordprocessingml/2006/main'><w:body>"+text+"<w:sectPr/></w:body></w:document>").getBytes(StandardCharsets.UTF_8));zip.closeEntry();zip.putNextEntry(new ZipEntry("word/styles.xml"));zip.write("<styles>preserve bytes</styles>".getBytes(StandardCharsets.UTF_8));zip.closeEntry();}return bytes.toByteArray();}
    private static Map<String,String> unzip(byte[] bytes)throws Exception{var parts=new HashMap<String,String>();try(var zip=new ZipInputStream(new ByteArrayInputStream(bytes))){for(var e=zip.getNextEntry();e!=null;e=zip.getNextEntry())parts.put(e.getName(),new String(zip.readAllBytes(),StandardCharsets.UTF_8));}return parts;}
}
