package ru.mirea.dissertation.documents.domain;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** Explicit review attribution only: applicant mentions and certification are not authorship. */
public final class ReviewDetails {
    private ReviewDetails() {}
    public record Value(String field, int start, int end) {}
    private static final String FULL_NAME = "[А-ЯЁ][а-яё-]+\\h+[А-ЯЁ][а-яё-]+\\h+[А-ЯЁ][а-яё-]+";
    private static final Pattern SIGNATURE = Pattern.compile(
            "(?m)^\\h*(?:Официальный оппонент|Научный руководитель|Научный консультант)[,:]?\\h*\\r?$"
            + "|Отзыв (?:составил[а]?|подготовил[а]?)(?=\\s|:)|Сведения об авторе отзыва\\h*[:—-]?"
            + "|(?<position>(?iu:^\\h*(?:Доцент\\h+кафедры|Профессор\\h+кафедры|Ведущий\\h+инженер|Начальник\\h+отдела|Заместитель\\h+генерального\\h+директора)))");
    private static final Pattern END = Pattern.compile(
            "(?imu)^\\h*(?:Я,|Подпись|Подписи|Адрес|Почтовый адрес|ДЕЛОПРОИЗВОДИТЕЛЬ|Телефон|e-mail|Email|Диссертация|Ученый секретарь|Учёный секретарь)(?=\\s|:)|\\bПодпись\\b");
    private static final Pattern NAME = Pattern.compile(FULL_NAME + "|[А-ЯЁA-Z]\\.\\h*[А-ЯЁA-Z]\\.\\h*[А-ЯЁ][а-яё-]+|[А-ЯЁ][а-яё-]+\\h+[А-ЯЁA-Z]\\.\\h*[А-ЯЁA-Z]\\.");
    private static final Pattern DATE = Pattern.compile(
            "(?imu)^\\h*Дата\\h+(?:составления\\h+)?отзыва\\h*[:—-]?\\h*(?<date>\\d{1,2}\\.\\d{1,2}\\.\\d{4}|[«\"]?\\d{1,2}[»\"]?\\h+[а-яё]+\\h+20\\d{2})(?!\\d)");
    private static final Pattern ORGANIZATION = Pattern.compile("(?imuU)(?:ФГАОУ|ФГБОУ|ФГБУН|ФГБУ|РТУ|МГТУ|НЦВО|ООО|АО|ПАО|Акционерн[а-яё]+\\s+общест[а-яё]+|Федеральн[а-яё]+\\s+(?:государственн[а-яё]+|автономн[а-яё]+)|^\\h*(?-i:[А-ЯЁ])[а-яё-]+\\h+[‘«\"]?[а-яё-]+\\h+университет[а-яё]*)\\b[^\\r\\n]*(?:\\R\\h*[^\\r\\n]+){0,3}");
    private static final Pattern ORGANIZATION_END = Pattern.compile("(?m)(?:[А-ЯЁ]\\.\\h*[А-ЯЁ]\\.\\h*[А-ЯЁ][а-яё-]+|[А-ЯЁ][а-яё-]+\\h+[А-ЯЁ]\\.\\h*[А-ЯЁ]\\.|(?iu:[;,]\\h*(?:доктор|кандидат)|^\\h*(?:доктор|кандидат|д\\.т\\.н|к\\.т\\.н|профессор|доцент|начальник|заведующ)|\\b(?:Подпись|Адрес|Телефон|e-mail)\\b))");

    public static List<Value> extract(String text) {
        var result = new ArrayList<Value>();
        int assessmentEnd=-1;
        var assessments=Pattern.compile("(?iuU)(?:заслуживает\\s+присуждения|достоин\\s+присуждения)").matcher(text);
        while(assessments.find())assessmentEnd=assessments.end();
        var signatures = SIGNATURE.matcher(text);
        boolean explicitAuthorDetails=text.contains("Сведения об авторе отзыва");
        while (signatures.find()) {
            if(explicitAuthorDetails&&!signatures.group().startsWith("Сведения об авторе отзыва"))continue;
            boolean position=signatures.group("position")!=null;
            if(position&&(assessmentEnd<0||signatures.start()<assessmentEnd))continue;
            int start = position?signatures.start():signatures.end();
            int end = Math.min(text.length(), start + 900);
            var boundary = END.matcher(text).region(start, end);
            if (boundary.find()) end = boundary.start();
            // A second signature is an independent attribution, not part of this block.
            var next = SIGNATURE.matcher(text).region(signatures.end(), end);
            while(next.find()){if(explicitAuthorDetails&&next.group("position")!=null)continue;end=next.start();break;}
            if (end <= start) continue;
            result.add(new Value("reviewSignature", signatures.start(), end));
            var degree=Pattern.compile("(?iuU)(?:доктор|кандидат)[а-яё-]*\\s+[а-яё-]+\\s+наук|[дк]\\.\\h*(?:т|ф-м|ф|х|б)\\.\\h*н\\.").matcher(text).region(start,end);
            if(degree.find())result.add(new Value("reviewDegree",degree.start(),degree.end()));
            var job=Pattern.compile("(?iuU)(?:профессор\\h+кафедры|доцент\\h+кафедры|ведущий\\h+инженер|начальник\\h+отдела|заместитель\\h+генерального\\h+директора|главный\\h+специалист)[^\\r\\n]*(?:\\R\\h*[^\\r\\n]+){0,2}").matcher(text).region(start,end);
            if(job.find()) {
                int stop=job.end();var name=NAME.matcher(text).region(job.start(),stop);if(name.find())stop=name.start();
                var org=ORGANIZATION.matcher(text).region(job.start(),stop);if(org.find())stop=org.start();
                while(stop>job.start()&&Character.isWhitespace(text.charAt(stop-1)))stop--;
                if(stop>job.start())result.add(new Value("reviewPosition",job.start(),stop));
            }
            var names = NAME.matcher(text).region(start, end);
            while (names.find()) {
                String prefix = text.substring(Math.max(start, names.start() - 60), names.start());
                if (Pattern.compile("(?iuU)(?:имени|им)\\.?\\s*(?:академика\\s*)?$").matcher(prefix).find()) continue;
                result.add(new Value("reviewAuthor", names.start(), names.end()));
            }
            var organizations = ORGANIZATION.matcher(text).region(start, end);
            if (organizations.find()) {
                int orgEnd = organizations.end();
                var stop = ORGANIZATION_END.matcher(text).region(organizations.start(), orgEnd);
                while(stop.find()) {
                    String before=text.substring(Math.max(organizations.start(),stop.start()-60),stop.start());
                    if(Pattern.compile("(?iuU)(?:имени|им)\\.?\\s*(?:академика\\s*)?$").matcher(before).find())continue;
                    orgEnd=stop.start();break;
                }
                int depth=0;boolean quoted=false;
                for(int i=organizations.start();i<orgEnd;i++) {
                    if(text.charAt(i)=='«'){depth++;quoted=true;}
                    if(text.charAt(i)=='»'&&quoted&&--depth==0){orgEnd=i+1;break;}
                }
                while (orgEnd > organizations.start() && (Character.isWhitespace(text.charAt(orgEnd - 1))||text.charAt(orgEnd-1)==',')) orgEnd--;
                if (orgEnd > organizations.start()) result.add(new Value("reviewOrganization", organizations.start(), orgEnd));
            }
        }
        if(result.stream().noneMatch(v->v.field().equals("reviewAuthor"))) {
            var heading=Pattern.compile("(?isu)\\A\\s*ОТЗЫВ\\s+(?:НАУЧНОГО\\s+РУКОВОДИТЕЛЯ|ОФИЦИАЛЬНОГО\\s+ОППОНЕНТА)[\\s\\S]{0,800}?(?=\\b(?:на\\s+диссертацию|о\\s+работе|на\\s+автореферат)\\b)").matcher(text);
            if(heading.find()) {var name=NAME.matcher(text).region(heading.start(),heading.end());while(name.find())result.add(new Value("reviewAuthor",name.start(),name.end()));}
        }
        var dates = DATE.matcher(text);
        while (dates.find()) {
            try {
                String date = dates.group("date");
                if (date.contains(".")) {
                    String[] parts = date.split("\\.");
                    LocalDate.of(Integer.parseInt(parts[2]), Integer.parseInt(parts[1]), Integer.parseInt(parts[0]));
                } else {
                    String[] parts = date.replaceAll("[«»\"]", "").split("\\h+");
                    int month = List.of("января","февраля","марта","апреля","мая","июня","июля","августа","сентября","октября","ноября","декабря").indexOf(parts[1].toLowerCase(java.util.Locale.ROOT)) + 1;
                    LocalDate.of(Integer.parseInt(parts[2]), month, Integer.parseInt(parts[0]));
                }
                result.add(new Value("reviewDate", dates.start("date"), dates.end("date")));
            } catch (DateTimeException ignored) {
                // Invalid OCR dates remain visible in the original, never promoted to a date field.
            }
        }
        return List.copyOf(result);
    }
}
