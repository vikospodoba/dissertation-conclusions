package ru.mirea.dissertation.documents.infrastructure;

import java.io.*;
import java.util.*;
import java.util.zip.ZipInputStream;
import javax.xml.stream.*;
import ru.mirea.dissertation.documents.application.port.ReadDocument;

/** DOCX has no stable physical pagination. Numbered blocks are explicit logical locators. */
final class DocxDocumentReader {
    private static final String WORD = "http://schemas.openxmlformats.org/wordprocessingml/2006/main";
    private DocxDocumentReader() {}
    static ReadDocument.Result read(byte[] content) {
        try (var zip = new ZipInputStream(new ByteArrayInputStream(content))) {
            byte[] document = null; int total = 0, entries = 0; boolean pictures = false;
            for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                if (++entries > 2000) throw new IOException("Слишком много частей DOCX");
                if (entry.getName().startsWith("word/media/")) pictures = true;
                var buffer = new ByteArrayOutputStream(); byte[] chunk = new byte[8192]; int n;
                while ((n = zip.read(chunk)) != -1) {
                    total += n;
                    if (total > 64 * 1024 * 1024 || buffer.size() + n > 32 * 1024 * 1024) throw new IOException("Превышен предел распакованного DOCX");
                    if (entry.getName().equals("word/document.xml")) buffer.write(chunk, 0, n);
                }
                if (entry.getName().equals("word/document.xml")) document = buffer.toByteArray();
            }
            if (document == null) throw new IOException("Нет word/document.xml");
            var factory = XMLInputFactory.newFactory();
            factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
            factory.setProperty("javax.xml.stream.isSupportingExternalEntities", false);
            var xml = factory.createXMLStreamReader(new ByteArrayInputStream(document));
            var blocks = new ArrayList<String>(); var current = new StringBuilder();
            try {
                while (xml.hasNext()) {
                    int event = xml.next();
                    if (event == XMLStreamConstants.DTD) throw new XMLStreamException("DTD не разрешён");
                    if (event == XMLStreamConstants.START_ELEMENT && WORD.equals(xml.getNamespaceURI())) {
                        switch (xml.getLocalName()) {
                            case "t" -> current.append(xml.getElementText());
                            case "tab" -> current.append('\t');
                            case "br" -> current.append('\n');
                            default -> { }
                        }
                    }
                    if (event == XMLStreamConstants.END_ELEMENT && WORD.equals(xml.getNamespaceURI()) && xml.getLocalName().equals("p")) {
                        current.append('\n');
                        if (current.length() >= 12000) { blocks.add(current.toString()); current.setLength(0); }
                    }
                }
            } finally { xml.close(); }
            if (!current.toString().isBlank()) blocks.add(current.toString());
            if (blocks.isEmpty() || blocks.stream().mapToLong(b -> b.codePoints().filter(Character::isLetter).count()).sum() < 25)
                return new ReadDocument.Result(List.of(), "DOCX не содержит достаточного текста. Встроенные сканы нужно сохранить в PDF и распознать.");
            var pages = new ArrayList<ReadDocument.Page>();
            String issue = pictures ? "DOCX содержит изображения, текст которых не извлекался. Проверьте оригинал; сканы следует загрузить в PDF." : "";
            for (int i = 0; i < blocks.size(); i++) pages.add(new ReadDocument.Page(i + 1, blocks.get(i), "", "DOCX_XML_BLOCKS"));
            return new ReadDocument.Result(List.copyOf(pages), "", pictures ? List.of(issue) : List.of());
        } catch (IOException | XMLStreamException | IllegalArgumentException e) {
            return new ReadDocument.Result(List.of(), "DOCX не прочитан: " + e.getClass().getSimpleName());
        }
    }
}
