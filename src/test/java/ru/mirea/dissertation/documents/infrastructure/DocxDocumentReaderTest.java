package ru.mirea.dissertation.documents.infrastructure;
import static org.assertj.core.api.Assertions.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.zip.*;
import org.junit.jupiter.api.Test;
class DocxDocumentReaderTest {
    @Test void readsRunsAndTableCellsInOrderWithoutClaimingPhysicalPagination() throws Exception {
        var r=DocxDocumentReader.read(docx("<w:p><w:r><w:t>Тюренков Алексей Алексеевич</w:t></w:r></w:p><w:tbl><w:tr><w:tc><w:p><w:r><w:t>Должность: профессор кафедры</w:t></w:r></w:p></w:tc></w:tr></w:tbl>"));
        assertThat(r.error()).isEmpty();assertThat(r.pages()).hasSize(1);assertThat(r.pages().getFirst().method()).isEqualTo("DOCX_XML_BLOCKS");
        assertThat(r.pages().getFirst().text()).isEqualTo("Тюренков Алексей Алексеевич\nДолжность: профессор кафедры\n");
    }
    @Test void failsClosedForMissingMainPartAndExternalEntities() throws Exception {
        assertThat(DocxDocumentReader.read(new byte[]{'P','K',1,2}).error()).startsWith("DOCX не прочитан");
        var r=DocxDocumentReader.read(zip("<!DOCTYPE x [<!ENTITY ext SYSTEM 'file:///C:/Windows/win.ini'>]><w:document xmlns:w='http://schemas.openxmlformats.org/wordprocessingml/2006/main'><w:body><w:p><w:r><w:t>&ext;</w:t></w:r></w:p></w:body></w:document>"));
        assertThat(r.pages()).isEmpty();assertThat(r.error()).startsWith("DOCX не прочитан");
    }
    private byte[] docx(String content) throws Exception { return zip("<w:document xmlns:w='http://schemas.openxmlformats.org/wordprocessingml/2006/main'><w:body>"+content+"</w:body></w:document>"); }
    private byte[] zip(String xml) throws Exception {var bytes=new ByteArrayOutputStream();try(var zip=new ZipOutputStream(bytes)){zip.putNextEntry(new ZipEntry("word/document.xml"));zip.write(xml.getBytes(StandardCharsets.UTF_8));zip.closeEntry();}return bytes.toByteArray();}
}
