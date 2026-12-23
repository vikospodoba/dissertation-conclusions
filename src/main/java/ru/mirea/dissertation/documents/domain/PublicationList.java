package ru.mirea.dissertation.documents.domain;

import java.util.*;
import java.util.regex.Pattern;

/** Numbered author-publication lists only; bibliographies elsewhere are not applicant publications. */
public final class PublicationList {
    private PublicationList() {}
    public record Page(int number,String text,boolean readable) {}
    public record Span(int page,int start,int end) {}
    public record Item(int number,List<Span> sources,List<Span> category,boolean partial) {}
    private static final Pattern EVENTS=Pattern.compile("(?imu)^\\h*(?:(?<heading>ПУБЛИКАЦИИ\\h*[:：]?\\h*(?=\\r?$)|ПУБЛИКАЦИИ\\h+АВТОРА[^\\r\\n]*|СПИСОК\\h+(?:ОПУБЛИКОВАННЫХ\\h+)?РАБОТ[^\\r\\n]*|ОСНОВНЫЕ\\h+ПУБЛИКАЦИИ[^\\r\\n]*)|(?<category>(?:Статьи\\h+)?В\\h+(?:журналах|сборниках|прочих\\h+изданиях)[^\\r\\n]*)|(?<end>ПРИЛОЖЕНИ[ЕЯ][^\\r\\n]*|СПИСОК\\h+ЛИТЕРАТУРЫ[^\\r\\n]*|Подписано\\h+в\\h+печать[^\\r\\n]*|Структура\\h+и\\h+об[ъь][её]м[^\\r\\n]*|ОСНОВНОЕ\\h+СОДЕРЖАНИЕ[^\\r\\n]*|ЗАКЛЮЧЕНИЕ\\h*(?=\\r?$)|(?:Автор\\h+)?(?:выражает[^\\r\\n]{0,80}благодарность|БЛАГОДАРНОСТИ)[^\\r\\n]*)|(?<number>\\d{1,3})[.)]\\h+(?=[А-ЯЁA-Z]))");
    private static final Pattern AUTHOR = Pattern.compile("(?iuU)^\\s*\\d{1,3}[.)]\\s+(?:[а-яёa-z][а-яёa-z’'-]+,?\\s+[а-яёa-z]\\.|[а-яёa-z]\\.\\s*[а-яёa-z]\\.\\s*[а-яёa-z][а-яёa-z’'-]+)");
    public static List<Item> extract(List<Page> pages) {
        var result=new ArrayList<Item>();var group=new ArrayList<Page>();int previous=0;
        for(var page:pages) {
            if(!page.readable()||(previous!=0&&page.number()!=previous+1)){parse(group,result,true);group.clear();}
            if(page.readable())group.add(page);previous=page.number();
        }
        parse(group,result,false);return List.copyOf(result);
    }
    private static void parse(List<Page> pages,List<Item> output,boolean gap) {
        var text=new StringBuilder();var offsets=new ArrayList<Integer>();
        for(var p:pages){offsets.add(text.length());text.append(p.text()).append('\n');}
        var events=EVENTS.matcher(text);boolean active=false;int start=-1,number=0,categoryStart=-1,categoryEnd=-1;
        while(events.find()) {
            if(!active&&events.group("heading")==null)continue;
            if(start>=0){add(output,pages,offsets,text.toString(),start,events.start(),number,categoryStart,categoryEnd,false);start=-1;}
            if(events.group("heading")!=null){active=true;categoryStart=-1;}
            else if(events.group("category")!=null){categoryStart=events.start();categoryEnd=events.end();}
            else if(events.group("end")!=null){active=false;categoryStart=-1;}
            else {start=events.start();number=Integer.parseInt(events.group("number"));}
        }
        if(start>=0)add(output,pages,offsets,text.toString(),start,text.length(),number,categoryStart,categoryEnd,gap);
    }
    private static void add(List<Item> output,List<Page> pages,List<Integer> offsets,String text,int start,int end,int number,int categoryStart,int categoryEnd,boolean partial) {
        String citation=text.substring(start,end);
        if(!AUTHOR.matcher(citation).find() || citation.codePoints().filter(Character::isLetter).count()<20)return;
        var sources=spans(pages,offsets,start,end);
        if(!sources.isEmpty())output.add(new Item(number,sources,categoryStart<0?List.of():spans(pages,offsets,categoryStart,categoryEnd),partial));
    }
    private static List<Span> spans(List<Page> pages,List<Integer> offsets,int from,int to) {
        var spans=new ArrayList<Span>();
        for(int i=0;i<pages.size();i++) {
            var p=pages.get(i);int start=Math.max(0,from-offsets.get(i)),end=Math.min(p.text().length(),to-offsets.get(i));
            if(start>=end)continue;
            String slice=p.text().substring(start,end);
            var leading=Pattern.compile("^\\s*"+p.number()+"\\h*\\R").matcher(slice);
            if(leading.find())start+=leading.end();
            var trailing=Pattern.compile("(?:\\R\\h*"+p.number()+"\\h*)+\\s*$").matcher(p.text().substring(start,end));
            if(trailing.find())end=start+trailing.start();
            while(start<end&&Character.isWhitespace(p.text().charAt(start)))start++;
            while(end>start&&Character.isWhitespace(p.text().charAt(end-1)))end--;
            if(end>start)spans.add(new Span(p.number(),start,end));
        }
        return List.copyOf(spans);
    }
}
