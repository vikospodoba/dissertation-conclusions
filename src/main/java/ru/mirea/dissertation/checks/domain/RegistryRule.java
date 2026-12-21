package ru.mirea.dissertation.checks.domain;

import java.util.*;
import java.util.regex.Pattern;

/** Executable data rules; no scripts, arbitrary expressions or decision on scientific merit. */
public record RegistryRule(String type,String factKey,String rightFactKey,String sourceField,List<String> kinds,String normalization,Long minimum,Long maximum,boolean optional) {
    public RegistryRule { kinds=List.copyOf(kinds); }
    public record Value(String key,String value,boolean confirmed) {}
    public record Original(String documentId,String kind,String value) {}
    public record Outcome(String status,String message) {}
    public void validate() {
        if(type==null||!Set.of("REQUIRED","FIELD_EQUAL","INTEGER_RANGE","SOURCE_AGREEMENT").contains(type))throw new IllegalArgumentException("Неизвестный вид проверки");
        if(normalization==null||!Set.of("EXACT","TEXT","SPECIALTY_CODE").contains(normalization))throw new IllegalArgumentException("Неизвестное правило сравнения");
        if(!type.equals("SOURCE_AGREEMENT")&&(factKey==null||!factKey.matches("[A-Za-z0-9_.*-]{1,200}")))throw new IllegalArgumentException("Укажите ключ поля; допустима звёздочка для повторяющихся записей");
        if(type.equals("FIELD_EQUAL")&&(rightFactKey==null||!rightFactKey.matches("[A-Za-z0-9_.-]{1,200}")||factKey.contains("*")))throw new IllegalArgumentException("Для равенства нужны два точных ключа");
        if(type.equals("SOURCE_AGREEMENT")&&(sourceField==null||!sourceField.matches("[A-Za-z0-9_.-]{1,150}")))throw new IllegalArgumentException("Укажите извлекаемое поле источника");
        if(type.equals("INTEGER_RANGE")&&(minimum==null&&maximum==null||minimum!=null&&maximum!=null&&minimum>maximum))throw new IllegalArgumentException("Проверьте границы числового диапазона");
        if(kinds.size()>40||kinds.stream().anyMatch(k->k==null||!k.matches("[A-Z_]{1,80}"))||new HashSet<>(kinds).size()!=kinds.size())throw new IllegalArgumentException("Проверьте виды документов");
    }
    public boolean matches(String key) {
        int input=0,pattern=0,star=-1,matched=0;
        while(input<key.length()){
            if(pattern<factKey.length()&&factKey.charAt(pattern)!='*'&&factKey.charAt(pattern)==key.charAt(input)){input++;pattern++;}
            else if(pattern<factKey.length()&&factKey.charAt(pattern)=='*'){star=pattern++;matched=input;}
            else if(star>=0){pattern=star+1;input=++matched;}
            else return false;
        }
        while(pattern<factKey.length()&&factKey.charAt(pattern)=='*')pattern++;
        return pattern==factKey.length();
    }
    public Outcome evaluate(List<Value> facts,List<Original> originals,Set<String> presentKinds) {
        if(type.equals("SOURCE_AGREEMENT")) {
            if(!kinds.isEmpty()&&kinds.stream().noneMatch(presentKinds::contains)&&optional)return new Outcome("NOT_APPLICABLE","Условные документы отсутствуют");
            if(!presentKinds.containsAll(kinds)||originals.stream().map(Original::documentId).distinct().count()<2)
                return new Outcome("INSUFFICIENT_DATA","Для сравнения нужны значения как минимум из двух документов и все заданные виды");
            var values=originals.stream().map(o->normalize(o.value(),normalization)).toList();
            if(values.stream().anyMatch(v->v==null||v.isBlank()))return new Outcome("INSUFFICIENT_DATA","Значение не прочитано или не удаётся однозначно нормализовать");
            return values.stream().distinct().count()==1?new Outcome("PASS","Значения источников согласованы"):new Outcome("FAIL","В источниках разные значения; все варианты сохранены");
        }
        var selected=facts.stream().filter(f->matches(f.key())).toList();
        if(selected.isEmpty())return new Outcome(optional?"NOT_APPLICABLE":"INSUFFICIENT_DATA","Поля по заданному ключу отсутствуют");
        if(selected.stream().anyMatch(f->f.value()==null||f.value().isBlank()||!f.confirmed()))return new Outcome("INSUFFICIENT_DATA","Заполните и подтвердите сравниваемые поля");
        if(type.equals("REQUIRED"))return new Outcome("PASS","Обязательные значения заполнены и подтверждены");
        if(type.equals("FIELD_EQUAL")) {
            var right=facts.stream().filter(f->f.key().equals(rightFactKey)).findFirst().orElse(null);
            if(right==null||!right.confirmed()||right.value()==null||right.value().isBlank())return new Outcome("INSUFFICIENT_DATA","Второе поле не заполнено или не подтверждено");
            String left=normalize(selected.getFirst().value(),normalization),r=normalize(right.value(),normalization);
            if(left==null||r==null)return new Outcome("INSUFFICIENT_DATA","Не удалось однозначно нормализовать значение");
            return left.equals(r)?new Outcome("PASS","Поля совпадают"):new Outcome("FAIL","Значения полей различаются");
        }
        for(var value:selected) {
            long number;try{if(!value.value().strip().matches("-?[0-9]{1,18}"))throw new NumberFormatException();number=Long.parseLong(value.value().strip());}
            catch(NumberFormatException e){return new Outcome("INSUFFICIENT_DATA","Нужно однозначное целое число; проверьте исходную запись");}
            if(minimum!=null&&number<minimum||maximum!=null&&number>maximum)return new Outcome("FAIL","Значение вне заданного диапазона");
        }
        return new Outcome("PASS","Числа находятся в заданном диапазоне");
    }
    public static String normalize(String value,String mode) {
        if(value==null)return null;
        if(mode.equals("SPECIALTY_CODE")){
            var matcher=Pattern.compile("(?<![0-9.])([0-9]{1,2}\\.[0-9]{1,2}\\.[0-9]{1,2})(?![0-9]|\\.[0-9])").matcher(value);var codes=new HashSet<String>();
            while(matcher.find())codes.add(matcher.group(1));return codes.size()==1?codes.iterator().next():null;
        }
        return mode.equals("TEXT")?value.strip().toLowerCase(Locale.ROOT).replace('ё','е').replaceAll("[\\s\\p{Z}]+"," "):value.strip();
    }
}
