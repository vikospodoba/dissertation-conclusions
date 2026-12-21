package ru.mirea.dissertation.conclusion.infrastructure;

import java.util.*;
import java.util.regex.Pattern;
import ru.mirea.dissertation.conclusion.application.api.ConclusionProjects.SynthesisSource;
import ru.mirea.dissertation.conclusion.application.api.SynthesisFailure;

/** Model-selectable addresses over exact, contiguous source substrings. */
final class SourceQuoteCatalog {
    record Fragment(String quoteId, String quote) {}
    private static final Pattern END=Pattern.compile("(?<=[.!?])\\s+(?=[А-ЯЁA-Z0-9])");
    private final Map<String,List<Fragment>> sources=new LinkedHashMap<>();
    SourceQuoteCatalog(List<SynthesisSource> input) {
        for(var source:input) {
            var fragments=new ArrayList<Fragment>();int index=1;
            for(var quote:split(source.source().quote()))fragments.add(new Fragment(source.id()+".q"+index++,quote));
            sources.put(source.id(),List.copyOf(fragments));
        }
    }
    List<Fragment> fragments(String source){return sources.getOrDefault(source,List.of());}
    List<String> quoteIds(){return sources.values().stream().flatMap(Collection::stream).map(Fragment::quoteId).toList();}
    String resolve(String source,String id){return fragments(source).stream().filter(f->f.quoteId().equals(id)).map(Fragment::quote).findFirst()
            .orElseThrow(()->new SynthesisFailure("UNKNOWN_QUOTE","Модель выбрала неизвестный фрагмент источника. Проект не изменён."));}
    private static List<String> split(String text) {
        var result=new ArrayList<String>();int from=0;
        while(from<text.length()) {
            int limit=Math.min(from+1600,text.length()),end=limit;
            var boundaries=END.matcher(text);boundaries.region(from,text.length());
            while(boundaries.find()&&boundaries.start()<=limit)if(boundaries.start()-from>=100&&!abbreviation(text,boundaries.start())){end=boundaries.start();break;}
            if(end==limit&&limit<text.length()) {
                for(int i=limit-1;i>from+100;i--)if(Character.isWhitespace(text.charAt(i))){end=i;break;}
                if(Character.isHighSurrogate(text.charAt(end-1)))end--;
            }
            String quote=text.substring(from,end);
            if(quote.strip().length()<12&&!result.isEmpty())result.set(result.size()-1,result.getLast()+quote);
            else result.add(quote);
            from=end;
        }
        return List.copyOf(result);
    }
    private static boolean abbreviation(String text,int end) {
        if(text.charAt(end-1)!='.')return false;
        int start=end-1;while(start>0&&Character.isLetter(text.charAt(start-1)))start--;
        String word=text.substring(start,end-1).toLowerCase(Locale.ROOT);
        // An OCR full stop after «имени» must not detach the institution's namesake.
        return !word.isEmpty()&&(word.length()<3||Set.of("проф","акад","доц","канд","рис","табл","стр","имени").contains(word));
    }
}
