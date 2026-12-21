package ru.mirea.dissertation.conclusion.infrastructure;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.springframework.stereotype.Component;
import ru.mirea.dissertation.conclusion.application.api.ConclusionProjects.*;
import ru.mirea.dissertation.conclusion.application.port.ProjectDocument;
import ru.mirea.dissertation.templates.application.api.TemplateCatalog;

/** Small native OOXML writer; no external document service or document text in technical logs. */
@Component
final class DocxProjectDocument implements ProjectDocument {
    private static final String W = "http://schemas.openxmlformats.org/wordprocessingml/2006/main";
    private final TemplateCatalog templates;
    DocxProjectDocument(TemplateCatalog templates) { this.templates = templates; }
    @Override public byte[] render(Project project) {
        boolean accepted = List.of("ACCEPTED", "FORMALIZED").contains(project.status());
        if (project.templateVersion().startsWith("uploaded:")) return fromTemplate(project, accepted);
        var body = new StringBuilder(); var notes = new StringBuilder(); int note = 1;
        body.append(paragraph(accepted ? "Заключение диссертационного совета" : "Рабочий проект заключения", "Title"));
        if (project.status().equals("SYNTHESIS_PREVIEW")) body.append(paragraph("Предварительный текст с результатами генерации. Источники и смысл требуют проверки. Эта выгрузка не изменяет сохранённый проект и не является принятой редакцией. " + project.reason(), "Annotation"));
        body.append(paragraph("Защита " + project.defenseId() + ", редакция " + project.version(), "Metadata"));
        body.append(paragraph("Карточка " + project.snapshotId() + ", правки " + project.cardRevision() + ", шаблон " + project.templateVersion() + ", правила " + project.policy().version(), "Metadata"));
        if(project.policy().registryVersion()!=null)body.append(paragraph(registryReference(project.policy()),"Metadata"));
        if (!accepted) body.append(paragraph("Рабочая форма прототипа. Требует сверки с утверждённым шаблоном и подтверждения разделов.", "Normal"));
        for (var section : project.sections()) {
            body.append(paragraph(section.title(), "Heading1"));
            String text = section.text().isBlank() ? "[не найдено — заполнить вручную]" : section.text();
            boolean claimTextMatches = !section.claims().isEmpty() && ru.mirea.dissertation.conclusion.domain.StatementText.normalize(section.text()).equals(
                    ru.mirea.dissertation.conclusion.domain.StatementText.normalize(String.join("\n\n", section.claims().stream().map(Claim::text).toList())));
            if (!accepted && claimTextMatches) {
                for (var claim : section.claims()) {
                    body.append("<w:p><w:pPr><w:pStyle w:val=\"Normal\"/></w:pPr><w:r><w:t xml:space=\"preserve\">").append(xml(claim.text())).append("</w:t></w:r>")
                            .append("<w:r><w:footnoteReference w:id=\"").append(note).append("\"/></w:r></w:p>");
                    notes.append("<w:footnote w:id=\"").append(note++).append("\"><w:p><w:pPr><w:pStyle w:val=\"FootnoteText\"/></w:pPr><w:r><w:footnoteRef/></w:r><w:r><w:t xml:space=\"preserve\"> ")
                            .append(xml(claimReference(claim))).append("</w:t></w:r></w:p></w:footnote>");
                }
            } else for (String line : text.split("\\R", -1)) body.append(paragraph(line, "Normal"));
            if (!accepted) {
                if (!section.confirmed()) body.append(paragraph("Требует проверки", "Annotation"));
                var references = new LinkedHashSet<String>();
                for (String key : section.bases()) for (var fact : project.facts()) if (fact.key().equals(key)) {
                    if (!claimTextMatches) for (var source : fact.sources()) references.add(source.filename() + (source.method().equals("DOCX_XML_BLOCKS") ? ", фрагмент DOCX " : ", стр. ") + source.page() + ", версия " + source.snapshotId()
                            + ", SHA-256 " + source.sha256() + ". Цитата: «" + source.quote() + "»");
                    if (fact.manual()) references.add("Ручное значение «" + fact.value() + "». Проверяющий: " + (fact.confirmedBy().isBlank() ? project.actor() : fact.confirmedBy())
                            + ". Время: " + (fact.confirmedAt() == null ? project.savedAt() : fact.confirmedAt()));
                }
                if (section.manual()) references.add("Текст раздела отредактирован человеком. Проверяющий текущей редакции: " + project.actor() + ", " + project.savedAt() + ". Предыдущие авторы и значения сохранены в истории проекта.");
                if (!references.isEmpty()) {
                    body.append("<w:p><w:pPr><w:pStyle w:val=\"Annotation\"/></w:pPr><w:r><w:t>Основания</w:t></w:r>");
                    for (String reference : references) {
                        body.append("<w:r><w:rPr><w:vertAlign w:val=\"superscript\"/></w:rPr><w:footnoteReference w:id=\"").append(note).append("\"/></w:r>");
                        notes.append("<w:footnote w:id=\"").append(note++).append("\"><w:p><w:pPr><w:pStyle w:val=\"FootnoteText\"/></w:pPr><w:r><w:footnoteRef/></w:r><w:r><w:t xml:space=\"preserve\"> ").append(xml(reference)).append("</w:t></w:r></w:p></w:footnote>");
                    }
                    body.append("</w:p>");
                }
            }
        }
        if (!project.publications().isEmpty()) {
            body.append(paragraph("Публикации", "Heading1"));
            int index = 1;
            for (var publication : project.publications()) {
                body.append(paragraph(index++ + ". " + publication.citation(), "Normal"));
                if (!accepted) body.append(paragraph(publication.verified() ? "Запись сверена; категория: " + publication.category()
                        : "Публикация и категория требуют проверки. Источник: " + publication.sourceKey(), "Annotation"));
            }
        }
        var meeting = project.meeting();
        if (!meeting.members().isEmpty()) {
            body.append(paragraph("Заседание и голосование", "Heading1"));
            body.append(paragraph("Состав совета: " + meeting.members().size() + ". Присутствовали: " + meeting.members().stream().filter(Member::present).count() + ".", "Normal"));
            body.append(paragraph("Тайное голосование: за — " + vote(meeting.forVotes()) + ", против — " + vote(meeting.againstVotes()) + ", недействительных — " + vote(meeting.invalidVotes()) + ".", "Normal"));
            if (!meeting.remarks().isBlank()) { body.append(paragraph("Замечания на заседании", "Heading1")); body.append(paragraph(meeting.remarks(), "Normal")); }
            if (!meeting.responses().isBlank()) { body.append(paragraph("Ответы соискателя", "Heading1")); body.append(paragraph(meeting.responses(), "Normal")); }
        }
        body.append("<w:sectPr><w:footerReference w:type=\"default\" r:id=\"rFooter\"/><w:pgSz w:w=\"12240\" w:h=\"15840\"/><w:pgMar w:top=\"1440\" w:right=\"1440\" w:bottom=\"1440\" w:left=\"1440\" w:header=\"720\" w:footer=\"720\"/></w:sectPr>");
        try {
            var bytes = new ByteArrayOutputStream();
            try (var zip = new ZipOutputStream(bytes, StandardCharsets.UTF_8)) {
                entry(zip, "[Content_Types].xml", """
                        <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
                        <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
                        <Default Extension="xml" ContentType="application/xml"/>
                        <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
                        <Override PartName="/word/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml"/>
                        <Override PartName="/word/footer1.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.footer+xml"/>
                        <Override PartName="/word/footnotes.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.footnotes+xml"/>
                        </Types>""");
                entry(zip, "_rels/.rels", "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"r1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"word/document.xml\"/></Relationships>");
                entry(zip, "word/document.xml", "<w:document xmlns:w=\"" + W + "\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\"><w:body>" + body + "</w:body></w:document>");
                entry(zip, "word/_rels/document.xml.rels", """
                        <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                        <Relationship Id="rStyles" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
                        <Relationship Id="rNotes" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/footnotes" Target="footnotes.xml"/>
                        <Relationship Id="rFooter" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/footer" Target="footer1.xml"/>
                        </Relationships>""");
                entry(zip, "word/styles.xml", styles());
                entry(zip, "word/footer1.xml", "<w:ftr xmlns:w=\"" + W + "\"><w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:fldChar w:fldCharType=\"begin\"/></w:r><w:r><w:instrText> PAGE </w:instrText></w:r><w:r><w:fldChar w:fldCharType=\"end\"/></w:r></w:p></w:ftr>");
                entry(zip, "word/footnotes.xml", "<w:footnotes xmlns:w=\"" + W + "\"><w:footnote w:type=\"separator\" w:id=\"-1\"><w:p><w:r><w:separator/></w:r></w:p></w:footnote><w:footnote w:type=\"continuationSeparator\" w:id=\"0\"><w:p><w:r><w:continuationSeparator/></w:r></w:p></w:footnote>" + notes + "</w:footnotes>");
            }
            return bytes.toByteArray();
        } catch (java.io.IOException e) { throw new IllegalStateException("Не удалось сформировать DOCX", e); }
    }
    private byte[] fromTemplate(Project p, boolean accepted) {
        var values = new LinkedHashMap<String,String>();
        p.facts().forEach(f -> values.put("fact." + f.key(), f.value().isBlank() ? "[не найдено]" : f.value()));
        p.sections().forEach(s -> values.put("section." + s.id(), s.text().isBlank() ? "[не найдено — заполнить вручную]" : s.text()));
        values.put("publications", String.join("\n", java.util.stream.IntStream.range(0,p.publications().size())
                .mapToObj(i -> (i+1) + ". " + p.publications().get(i).citation()).toList()));
        var m = p.meeting();
        values.put("meeting.total", m.members().isEmpty() ? "[не введено]" : String.valueOf(m.members().size()));
        values.put("meeting.present", m.members().isEmpty() ? "[не введено]" : String.valueOf(m.members().stream().filter(Member::present).count()));
        values.put("meeting.for", vote(m.forVotes())); values.put("meeting.against", vote(m.againstVotes())); values.put("meeting.invalid", vote(m.invalidVotes()));
        values.put("meeting.remarks", m.remarks().isBlank() ? "[вносится на заседании]" : m.remarks());
        values.put("meeting.responses", m.responses().isBlank() ? "[вносится на заседании]" : m.responses());
        var annotations = new ArrayList<String>();
        if (!accepted) {
            if (p.status().equals("SYNTHESIS_PREVIEW")) annotations.add("Предварительный текст с результатами генерации. Источники и смысл требуют проверки; сохранённый проект не изменён. " + p.reason());
            var usedKeys = new LinkedHashSet<String>();
            for (var section : p.sections()) {
                annotations.add(section.title() + ": " + (section.confirmed() ? "подтверждено" : "требует проверки") + ". Основания: " + section.bases());
                for (var claim : section.claims()) annotations.add(section.title() + ". Утверждение «" + claim.text() + "». " + claimReference(claim));
                if (section.claims().isEmpty()) usedKeys.addAll(section.bases());
            }
            var entry = templates.find(UUID.fromString(p.templateVersion().substring(9)));
            entry.placeholders().stream().filter(k -> k.startsWith("fact.")).map(k -> k.substring(5)).forEach(usedKeys::add);
            p.publications().forEach(pub -> { usedKeys.add(pub.sourceKey()); annotations.add("Публикация «" + pub.citation() + "»: "
                    + (pub.verified() ? "запись сверена" : "запись и категория требуют проверки") + "; категория " + pub.category() + "; источник " + pub.sourceKey()); });
            for (var fact : p.facts()) if (usedKeys.contains(fact.key())) {
                if (fact.manual()) annotations.add(fact.label() + ": ручное значение. Проверяющий " + (fact.confirmedBy().isBlank() ? p.actor() : fact.confirmedBy()) + ", редакция " + p.version());
                for (var source : fact.sources()) annotations.add(fact.label() + ": " + source.filename() + ", " + (source.method().equals("DOCX_XML_BLOCKS") ? "фрагмент " : "страница ") + source.page() + ", карточка " + source.snapshotId() + ". Цитата: «" + source.quote() + "»");
            }
        }
        return templates.fill(UUID.fromString(p.templateVersion().substring(9)), values, annotations,
                (p.status().equals("SYNTHESIS_PREVIEW") ? "ПРЕДВАРИТЕЛЬНЫЙ ПРОСМОТР. " + p.reason() + ". " : "") + "Защита " + p.defenseId() + ", редакция " + p.version() + ", карточка " + p.snapshotId() + ", шаблон " + p.templateVersion() + ", правила " + p.policy().version()
                        + ". " + registryReference(p.policy()) + ". Иерархия шаблонов: " + templates.chain(UUID.fromString(p.templateVersion().substring(9))).stream().map(t->t.level()+" "+t.code()+"/v"+t.version()+" SHA-256 "+t.sha256()).collect(java.util.stream.Collectors.joining(" → ")));
    }
    private static String registryReference(Policy p){var v=p.registryVersion();return v==null?"Отдельные правила проекта":"Общий реестр: "+v.code()+"/v"+v.version()+", ID "+v.id()+", SHA-256 "+v.sha256();}
    private static String claimReference(Claim claim) {
        var text = new StringBuilder("Утверждение ").append(claim.id()).append(claim.confirmed() ? ", проверено. " : ", требует проверки. ")
                .append("Происхождение: ").append(claim.origin().equals("SOURCE_EXTRACT") ? "выдержка из источника" : claim.origin().equals("MODEL_SYNTHESIS") ? "смысловая генерация локальной моделью" : "ручной текст")
                .append(". Автор записи: ").append(claim.actor()).append(", ").append(claim.savedAt()).append(". Способ: ").append(claim.generatorVersion()).append(". ");
        for (var basis : claim.bases()) {
            text.append("Поле ").append(basis.factKey()).append(", отпечаток ").append(basis.fingerprint()).append(". ");
            for (var source : basis.sources()) text.append(source.filename()).append(source.method().equals("DOCX_XML_BLOCKS") ? ", фрагмент " : ", страница ")
                    .append(source.page()).append(", карточка ").append(source.snapshotId()).append(", SHA-256 ").append(source.sha256()).append(". Цитата: «").append(source.quote()).append("». ");
        }
        return text.toString();
    }
    private static String styles() {
        var out = new StringBuilder("<w:styles xmlns:w=\"" + W + "\"><w:docDefaults><w:rPrDefault><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\" w:cs=\"Times New Roman\"/><w:sz w:val=\"24\"/><w:lang w:val=\"ru-RU\"/></w:rPr></w:rPrDefault><w:pPrDefault><w:pPr><w:spacing w:after=\"120\" w:line=\"264\" w:lineRule=\"auto\"/></w:pPr></w:pPrDefault></w:docDefaults>");
        for (String id : List.of("Normal", "Title", "Heading1", "Metadata", "Annotation", "FootnoteText")) {
            int size = id.equals("Title") ? 36 : id.equals("Heading1") ? 30 : id.equals("Normal") ? 24 : 20;
            out.append("<w:style w:type=\"paragraph\" w:styleId=\"").append(id).append("\"><w:name w:val=\"").append(id).append("\"/><w:pPr>");
            if (id.equals("Heading1") || id.equals("Title")) out.append("<w:keepNext/><w:spacing w:before=\"240\" w:after=\"120\"/>");
            if (id.equals("Heading1")) out.append("<w:outlineLvl w:val=\"0\"/>");
            out.append("</w:pPr><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:sz w:val=\"").append(size).append("\"/>");
            if (id.equals("Title") || id.equals("Heading1")) out.append("<w:b/>");
            out.append("<w:color w:val=\"000000\"/></w:rPr></w:style>");
        }
        return out.append("</w:styles>").toString();
    }
    private static String vote(Integer value) { return value == null ? "[не введено]" : value.toString(); }
    private static String paragraph(String text, String style) { return "<w:p><w:pPr><w:pStyle w:val=\"" + style + "\"/></w:pPr><w:r><w:t xml:space=\"preserve\">" + xml(text) + "</w:t></w:r></w:p>"; }
    private static String xml(String value) { return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;"); }
    private static void entry(ZipOutputStream zip, String name, String text) throws java.io.IOException {
        var entry = new ZipEntry(name); entry.setTime(0); zip.putNextEntry(entry); zip.write(("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" + text).getBytes(StandardCharsets.UTF_8)); zip.closeEntry();
    }
}
