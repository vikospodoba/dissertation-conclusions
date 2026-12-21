package ru.mirea.dissertation.templates.infrastructure;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Pattern;
import java.util.zip.*;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.*;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import org.w3c.dom.*;
import org.springframework.stereotype.Component;
import ru.mirea.dissertation.templates.application.port.TemplateFile;
/** Replaces marked runs only, preserving template paragraphs, margins, styles and all other parts. */
@Component
final class NativeDocxTemplate implements TemplateFile {
    private static final String W="http://schemas.openxmlformats.org/wordprocessingml/2006/main";
    private static final Pattern TOKEN=Pattern.compile("\\{\\{((?:fact|section)\\.[A-Za-z0-9_.-]+|publications|meeting\\.(?:total|present|for|against|invalid|remarks|responses))}}" );
    private static final Set<String> SECTIONS=Set.of("identity","novelty","theoreticalSignificance","practicalSignificance","reliability","personalContribution","opponents","reviews","evaluation");
    public List<String> inspect(byte[] content){
        var parts=read(content);var xml=parse(parts.get("word/document.xml"));var tokens=new LinkedHashSet<String>();
        var paragraphs=xml.getElementsByTagNameNS(W,"p");
        for(int p=0;p<paragraphs.getLength();p++){
            var paragraph=(Element)paragraphs.item(p);var runs=paragraph.getElementsByTagNameNS(W,"t");var combined=new StringBuilder();int count=0;
            for(int t=0;t<runs.getLength();t++){
                String text=runs.item(t).getTextContent();combined.append(text);var matcher=TOKEN.matcher(text);
                while(matcher.find()){
                    String key=matcher.group(1);
                    if(key.startsWith("section.")&&!SECTIONS.contains(key.substring(8)))throw new IllegalArgumentException("Неизвестный раздел шаблона: "+key);
                    tokens.add(key);count++;
                }
                String leftover=TOKEN.matcher(text).replaceAll("");
                if(leftover.contains("{{")||leftover.contains("}}"))throw new IllegalArgumentException("Метка шаблона разделена форматированием или неизвестна. Введите {{fact.identity.applicant}} или {{section.novelty}} одним фрагментом текста.");
            }
            if(combined.toString().contains("{{section.")&&(!combined.toString().matches("\\s*\\{\\{section\\.[A-Za-z]+}}\\s*")||count!=1))
                throw new IllegalArgumentException("Метка раздела должна занимать отдельный абзац");
        }
        if(tokens.isEmpty())throw new IllegalArgumentException("В шаблоне нет меток. Добавьте {{fact.identity.applicant}}, {{section.novelty}} и другие поля.");
        return List.copyOf(tokens);
    }
    public byte[] fill(byte[] content,Map<String,String> values,List<String> annotations,String versionLabel){
        inspect(content);var parts=read(content);var xml=parse(parts.get("word/document.xml"));
        var textNodes=xml.getElementsByTagNameNS(W,"t");var copy=new ArrayList<Element>();for(int i=0;i<textNodes.getLength();i++)copy.add((Element)textNodes.item(i));
        for(var text:copy){
            if (text.getTextContent().equals("{{publications}}") && text.getParentNode().getParentNode() instanceof Element paragraph
                    && paragraph.getLocalName().equals("p") && paragraph.getTextContent().equals("{{publications}}")) {
                // Native paragraphs let Word keep a bibliography entry's last lines together.
                // A single paragraph with line breaks cannot apply widow control per entry.
                for (String line : values.getOrDefault("publications", "[не найдено]").split("\\R", -1)) {
                    var item=(Element)paragraph.cloneNode(true);var nodes=item.getElementsByTagNameNS(W,"t");
                    for(int i=0;i<nodes.getLength();i++)if(nodes.item(i).getTextContent().equals("{{publications}}"))nodes.item(i).setTextContent(line);
                    var properties=item.getElementsByTagNameNS(W,"pPr");
                    Element pp;
                    if(properties.getLength()==0){pp=xml.createElementNS(W,"w:pPr");item.insertBefore(pp,item.getFirstChild());}else pp=(Element)properties.item(0);
                    var widow=pp.getElementsByTagNameNS(W,"widowControl");
                    Element control=widow.getLength()==0?xml.createElementNS(W,"w:widowControl"):(Element)widow.item(0);
                    control.setAttributeNS(W,"w:val","1");if(widow.getLength()==0)pp.appendChild(control);
                    paragraph.getParentNode().insertBefore(item,paragraph);
                }
                paragraph.getParentNode().removeChild(paragraph);continue;
            }
            var matcher=TOKEN.matcher(text.getTextContent());var replaced=new StringBuilder();while(matcher.find())matcher.appendReplacement(replaced,java.util.regex.Matcher.quoteReplacement(values.getOrDefault(matcher.group(1),"[не найдено]")));matcher.appendTail(replaced);
            if(replaced.toString().equals(text.getTextContent()))continue;
            String[] lines=replaced.toString().split("\\R",-1);text.setTextContent(lines[0]);text.setAttributeNS(XMLConstants.XML_NS_URI,"xml:space","preserve");
            var run=text.getParentNode();Node cursor=text;
            for(int line=1;line<lines.length;line++){
                var br=xml.createElementNS(W,"w:br");run.insertBefore(br,cursor.getNextSibling());cursor=br;
                var next=xml.createElementNS(W,"w:t");next.setAttributeNS(XMLConstants.XML_NS_URI,"xml:space","preserve");next.setTextContent(lines[line]);run.insertBefore(next,cursor.getNextSibling());cursor=next;
            }
        }
        var body=(Element)xml.getElementsByTagNameNS(W,"body").item(0);Node section=null;
        for(Node n=body.getFirstChild();n!=null;n=n.getNextSibling())if(n.getNodeType()==Node.ELEMENT_NODE&&n.getLocalName().equals("sectPr"))section=n;
        if(!annotations.isEmpty()){
            var title = append(xml,body,section,"Рабочие пометки и основания (удаляются в принятой редакции)");
            var properties=xml.createElementNS(W,"w:pPr");properties.appendChild(xml.createElementNS(W,"w:pageBreakBefore"));title.insertBefore(properties,title.getFirstChild());
            var notes=new ArrayList<String>();notes.add(versionLabel);notes.addAll(annotations);
            for(String annotation:notes){
                var paragraph=append(xml,body,section,annotation);var pp=xml.createElementNS(W,"w:pPr");
                var spacing=xml.createElementNS(W,"w:spacing");spacing.setAttributeNS(W,"w:line","240");spacing.setAttributeNS(W,"w:after","80");pp.appendChild(spacing);paragraph.insertBefore(pp,paragraph.getFirstChild());
                var run=(Element)paragraph.getElementsByTagNameNS(W,"r").item(0);var rp=xml.createElementNS(W,"w:rPr");var size=xml.createElementNS(W,"w:sz");size.setAttributeNS(W,"w:val","20");rp.appendChild(size);run.insertBefore(rp,run.getFirstChild());
            }
        } else append(xml,body,section,versionLabel);
        parts.put("word/document.xml",serialize(xml));
        try{var bytes=new ByteArrayOutputStream();try(var zip=new ZipOutputStream(bytes,StandardCharsets.UTF_8)){for(var part:parts.entrySet()){zip.putNextEntry(new ZipEntry(part.getKey()));zip.write(part.getValue());zip.closeEntry();}}return bytes.toByteArray();}
        catch(IOException e){throw new IllegalStateException("DOCX не сформирован",e);}
    }
    private static Element append(Document xml,Element body,Node before,String text){var p=xml.createElementNS(W,"w:p");var r=xml.createElementNS(W,"w:r");var t=xml.createElementNS(W,"w:t");t.setAttributeNS(XMLConstants.XML_NS_URI,"xml:space","preserve");t.setTextContent(text);r.appendChild(t);p.appendChild(r);body.insertBefore(p,before);return p;}
    private static Map<String,byte[]> read(byte[] bytes){
        var parts=new LinkedHashMap<String,byte[]>();int total=0;
        try(var zip=new ZipInputStream(new ByteArrayInputStream(bytes))){for(var e=zip.getNextEntry();e!=null;e=zip.getNextEntry()){
            if(parts.size()>=1000)throw new IOException("Слишком много частей");byte[] data=zip.readNBytes(16*1024*1024+1);total+=data.length;
            if(data.length>16*1024*1024||total>32*1024*1024||parts.put(e.getName(),data)!=null)throw new IOException("Превышен размер или повторяется часть DOCX");
        }}catch(IOException e){throw new IllegalArgumentException("Не удалось прочитать DOCX-шаблон",e);}
        if(!parts.containsKey("word/document.xml"))throw new IllegalArgumentException("Нет word/document.xml");return parts;
    }
    private static Document parse(byte[] bytes){try{var f=DocumentBuilderFactory.newInstance();f.setNamespaceAware(true);f.setFeature("http://apache.org/xml/features/disallow-doctype-decl",true);f.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD,"");f.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA,"");return f.newDocumentBuilder().parse(new ByteArrayInputStream(bytes));}catch(Exception e){throw new IllegalArgumentException("Некорректный XML шаблона",e);}}
    private static byte[] serialize(Document xml){try{var factory=TransformerFactory.newInstance();factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD,"");factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_STYLESHEET,"");var transform=factory.newTransformer();var bytes=new ByteArrayOutputStream();transform.transform(new DOMSource(xml),new StreamResult(bytes));return bytes.toByteArray();}catch(TransformerException e){throw new IllegalStateException("Не удалось сохранить шаблон",e);}}
}
