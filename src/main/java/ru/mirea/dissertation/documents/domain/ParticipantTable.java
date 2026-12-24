package ru.mirea.dissertation.documents.domain;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** Conservative extraction from explicitly labelled participant tables, not from review prose. */
public final class ParticipantTable {
    private ParticipantTable() {}
    public record Span(int start, int end) {}
    public record Participant(String role, Map<String, Span> fields) {
        public Participant { fields = java.util.Collections.unmodifiableMap(new LinkedHashMap<>(fields)); }
    }
    public record Result(String endingRole, List<Participant> participants, int unresolvedNames) {}
    private record Marker(int start, int end, String role, boolean person) {}
    private record LabelPart(Pattern pattern, boolean required) {}
    private static final List<LabelPart> ORGANIZATION_LABEL = List.of(
            label("Полное", true), label("и", false), label("сокращ[её]нное", false),
            label("наименование", true), label("организации", false), label("места\\h+работы", false));
    private static final List<LabelPart> POSITION_LABEL = List.of(
            label("Должность", true), label("с", true), label("указанием", true),
            label("структурного", true), label("подразделения", true));
    private static final Pattern HEADINGS = Pattern.compile(
            "(?imu)^\\h*Сведения (об официальных оппонентах|об официальном оппоненте|о научном руководителе|о научном консультанте|о ведущей организации)\\h*$");
    private static final Pattern NAME_LABEL = Pattern.compile(
            "(?imuU)^\\h*(?:Фамили[яи]\\b|Ф\\.?\\h*И\\.?\\h*О\\.?(?=\\s|:|$))");
    private static final String NAME_WORD = "(?:[А-ЯЁ][а-яё]+(?:-[А-ЯЁа-яё][а-яё]+)*|[А-ЯЁ]{2,}(?:-[А-ЯЁ]{2,})*)";
    private static final String INITIALS = "[А-ЯЁ]\\.\\h*[А-ЯЁ]\\.";
    private static final String FULL_NAME = NAME_WORD + "\\s+" + NAME_WORD
            + "\\s+(?:[А-ЯЁ][а-яё]+|[А-ЯЁ]+)(?iu:вич|вна|ич|ична)";
    private static final Pattern NAME = Pattern.compile("(?<![А-ЯЁа-яё])(?:"
            + NAME_WORD + "\\s+" + NAME_WORD + "\\s+(?:[А-ЯЁ][а-яё]+|[А-ЯЁ]+)(?iu:вич|вна|ич|ична)"
            + "|" + NAME_WORD + "\\h+" + INITIALS + "|" + INITIALS + "\\h*" + NAME_WORD + ")(?![А-ЯЁа-яё])");
    private static final Pattern NAME_CELL_END = Pattern.compile(
            "(?iuU)\\b(?:Уч[её]ная\\s+степень|Уч[её]ное\\s+звание|Должность|Место\\s+работы|Полное"
            + "|Отрасль\\s+науки|Ведомственная|Почтовый\\s+адрес|Телефон|Список\\s+публикаций|Подпись)\\b");
    private static final String CELL_END = "(?=Ведомственная|Почтовый\\s+адрес|Телефон|Адрес|(?m:^\\h*Сокращ[её]нное\\s+наименование)|Список\\b|(?m:^\\h*\\d{1,3}[.)]\\h+)|$)";
    private static final String JOB = "(?:ведущий|старший|младший|главный)\\s+научный\\s+сотрудник\\b";
    private static final Pattern COLUMN_NAME = Pattern.compile("(?mU)^\\h*(" + FULL_NAME + ")\\h*(?=\\R|$)");
    private static final Pattern FOLLOWING_DEGREE = Pattern.compile("(?iuU)\\s*(?:доктор|кандидат)[а-яё-]*\\s+[а-яё-]+\\s+наук\\b");
    private static final Pattern BIBLIOGRAPHY_ROW = Pattern.compile("(?m)^\\h*\\d{1,3}[.)]\\h*");

    public static Result parse(String text, String initialRole) {
        var markers = new ArrayList<Marker>();
        var headings = HEADINGS.matcher(text);
        while (headings.find()) {
            String heading = headings.group(1).toLowerCase(java.util.Locale.ROOT);
            String role = heading.contains("оппонент") ? "OPPONENT" : heading.contains("руководител") ? "SUPERVISOR"
                    : heading.contains("консультант") ? "CONSULTANT" : "LEADING_ORGANIZATION";
            markers.add(new Marker(headings.start(), headings.end(), role, false));
        }
        var labels = NAME_LABEL.matcher(text);
        while (labels.find()) markers.add(new Marker(labels.start(), labels.end(), "", true));
        markers.sort(java.util.Comparator.comparingInt(Marker::start));
        String role = initialRole;
        var participants = new ArrayList<Participant>();
        int unresolvedNames = 0;
        for (int i = 0; i < markers.size(); i++) {
            var marker = markers.get(i);
            int stop = i + 1 < markers.size() ? markers.get(i + 1).start() : text.length();
            if (!marker.person()) {
                role = marker.role();
                if (!role.equals("LEADING_ORGANIZATION")) continue;
                var fields = new LinkedHashMap<String, Span>();
                capture(fields, "organization", text, marker.end(), stop,
                        "(?isuU)Полное\\b[\\s\\S]*?" + CELL_END);
                if (!fields.isEmpty()) participants.add(new Participant(role, fields));
                continue;
            }
            var fields = new LinkedHashMap<String, Span>();
            int nameStop = Math.min(stop, marker.end() + 300);
            var cellEnd = NAME_CELL_END.matcher(text).region(marker.end(), nameStop);
            if (cellEnd.find()) nameStop = cellEnd.start();
            var names = NAME.matcher(text).region(marker.end(), nameStop);
            Span name = names.find() ? new Span(names.start(), names.end()) : null;
            boolean columnOrder = name == null;
            if (columnOrder) name = columnName(text, marker.end(), stop);
            if (name == null) { unresolvedNames++; continue; }
            fields.put("name", name);
            capture(fields, "degree", text, name.end(), stop, "(?iuU)(?:доктор|кандидат)[а-яё-]*\\s+[а-яё-]+\\s+наук");
            capture(fields, "academicTitle", text, name.end(), stop, "(?iuU)(?:профессор|доцент|академик)\\b");
            capture(fields, "organization", text, name.end(), stop,
                    "(?isuU)Полное\\b[\\s\\S]*?(?=Должность|"+JOB+"|Ведомственная|Почтовый\\s+адрес|(?m:^\\h*Сокращ[её]нное\\s+наименование)|Список\\b|(?m:^\\h*\\d{1,3}[.)]\\h+)|$)");
            if (columnOrder && !fields.containsKey("organization")) capture(fields, "organization", text, name.end(), stop,
                    "(?isuU)(?m:^\\h*)(?:федеральн[а-яё]+\\s+государственн[а-яё]+|(?:АО|ПАО|ООО|ФГАОУ|ФГБОУ)\\b)[\\s\\S]*?(?="+JOB+")");
            capture(fields, "position", text, name.end(), stop,
                    "(?isuU)Должность\\b[\\s\\S]*?" + CELL_END);
            if (!fields.containsKey("position")) capture(fields, "position", text, name.end(), stop,
                    "(?isuU)(?m:^\\h*)"+JOB+"[\\s\\S]*?" + CELL_END);
            // A damaged unknown row label after a quoted organization must not become its name.
            var organization = fields.get("organization");
            if (organization != null) {
                String raw = text.substring(organization.start(), organization.end());
                int closing = raw.lastIndexOf('»');
                if (closing >= 0 && raw.substring(closing + 1).matches("(?s)\\s*\\p{L}{4,30}\\s*"))
                    fields.put("organization", new Span(organization.start(), organization.start() + closing + 1));
            }
            participants.add(new Participant(role.isBlank() ? "UNKNOWN" : role, fields));
        }
        return new Result(role, List.copyOf(participants), unresolvedNames);
    }

    /** Column OCR may emit every label before the value column. Require a full standalone
     * name immediately followed by a degree, and never search inside bibliography rows. */
    private static Span columnName(String text, int start, int end) {
        int limit = Math.min(end, start + 1600);
        var names = COLUMN_NAME.matcher(text).region(start, limit);
        while (names.find()) {
            String header = text.substring(start, names.start()).toLowerCase(java.util.Locale.ROOT).replaceAll("(?U)\\s+", " ");
            if (!header.contains("ученая степень") && !header.contains("учёная степень")) continue;
            if (!header.contains("должность") || !header.contains("список публикаций") || !header.contains("наименование")) continue;
            if (BIBLIOGRAPHY_ROW.matcher(text).region(start, names.start()).find()) return null;
            if (FOLLOWING_DEGREE.matcher(text).region(names.end(), end).lookingAt()) return new Span(names.start(1), names.end(1));
        }
        return null;
    }

    private static void capture(Map<String, Span> fields, String field, String text, int start, int end, String regex) {
        var matcher = Pattern.compile(regex).matcher(text).region(start, end);
        if (matcher.find()) fields.put(field, new Span(matcher.start(), matcher.end()));
    }

    /** Strip only ordered label prefixes; the caller retains the unmodified evidence span. */
    public static String value(String field, String quote) {
        List<LabelPart> parts;
        if (field.equals("organization")) parts = ORGANIZATION_LABEL;
        else if (field.equals("position")) parts = Pattern.compile("(?iuU)^\\s*Должность\\s+с\\b").matcher(quote).find()
                ? POSITION_LABEL : POSITION_LABEL.subList(0, 1);
        else return compact(quote);
        var lines = new ArrayList<String>();
        int next = 0;
        for (String line : quote.split("\\R")) {
            String remaining = line.strip();
            while (next < parts.size() && !remaining.isEmpty()) {
                boolean removed = false;
                for (int candidate = next; candidate < parts.size(); candidate++) {
                    var part = parts.get(candidate);
                    var matcher = part.pattern().matcher(remaining);
                    if (matcher.find()) {
                        remaining = remaining.substring(matcher.end()).stripLeading();
                        next = candidate + 1;
                        removed = true;
                        break;
                    }
                    if (part.required()) break;
                }
                if (!removed) break;
            }
            if (!remaining.isEmpty()) lines.add(remaining);
        }
        // An unfamiliar or incomplete label is kept intact rather than guessed away.
        if (parts.subList(next, parts.size()).stream().anyMatch(LabelPart::required)) return compact(quote);
        return compact(String.join(" ", lines));
    }

    private static LabelPart label(String regex, boolean required) {
        return new LabelPart(Pattern.compile("(?iuU)^" + regex + "\\b\\h*"), required);
    }

    private static String compact(String text) { return text.replaceAll("(?U)\\s+", " ").trim(); }
}
