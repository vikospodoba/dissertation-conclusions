package ru.mirea.dissertation.documents.domain;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Versioned working map. Patterns return verbatim candidate passages for human review. */
public final class ExtractionMap {
    private ExtractionMap() {}
    private static final String NAME_WORD = "(?:[А-ЯЁ][а-яё-]+|[А-ЯЁ]{2,})";
    private static final String APPLICANT = "(?m)^\\h*" + NAME_WORD + "[\\h\\r\\n]+" + NAME_WORD
            + "[\\h\\r\\n]+[А-ЯЁа-яё-]+(?iu:вич|вна|ич|ична)\\h*$";
    public static final List<String> KINDS = List.of("DISSERTATION", "ABSTRACT", "ORGANIZATION_CONCLUSION",
            "SUPERVISOR_REVIEW", "COMMISSION_DECISION", "ACCEPTANCE_DECISION", "PARTICIPANTS",
            "OPPONENT_REVIEW", "LEADING_ORGANIZATION_REVIEW", "ABSTRACT_REVIEW", "SPECIALTY_PASSPORT", "DISSERTATION_REVIEW", "APPLICANT_STATEMENT", "EDUCATION", "IMPLEMENTATION_ACT");

    /** Institution headings above the applicant on a cover are not dissertation titles. */
    public static int titleRegionStart(String text) {
        var applicant = java.util.regex.Pattern.compile(APPLICANT).matcher(text);
        return applicant.find() ? applicant.end() : 0;
    }

    /** A cover's specialty, degree and role blocks are outside the applicant/title region. */
    public static int coverIdentityEnd(String text) {
        var boundary = java.util.regex.Pattern.compile("(?imuU)^\\h*(?:[1-5]\\.\\d{1,2}\\.\\d{1,2}\\b|Специальност[ьи]\\b|Научн[а-яё\\h]+(?:руководитель|консультант)\\b|ДИССЕРТАЦИЯ\\h*$|А\\h*В\\h*Т\\h*О\\h*Р\\h*Е\\h*Ф\\h*Е\\h*Р\\h*А\\h*Т\\h*$|на\\s+соискание\\b)").matcher(text);
        return boundary.find() ? boundary.start() : text.length();
    }

    public static Map<String, String> fields(String kind) {
        var m = new LinkedHashMap<String, String>();
        switch (kind) {
            case "SPECIALTY_PASSPORT" -> m.put("passportSpecialty", "(?m)^\\h*(?:Шифр\\h+(?:научной\\h+)?специальности\\h*[:—-]?\\h*)?[1-5]\\.\\d{1,2}\\.\\d{1,2}\\.?[^\\r\\n]*");
            case "DISSERTATION", "ABSTRACT" -> {
                m.put("applicant", APPLICANT);
                m.put("title", "(?:на тему\\s*[:：]?\\s*[«\"][\\s\\S]*?[»\"]|[А-ЯЁ][А-ЯЁ ,:()–—-]{15,}(?:\\R\\h*[А-ЯЁ][А-ЯЁ ,:()–—-]{7,})*)");
                m.put("degree", "(?:кандидата|доктора)\\s+[а-яё-]+\\s+наук");
                m.put("specialty", "\\b[1-5]\\.\\d{1,2}\\.\\d{1,2}\\.?[^\\r\\n]*"
                        + "(?:\\R(?:\\h*\\R)?\\h*(?!(?:кандидата|доктора|на соискание|ученой|учёной)\\b)(?-i:[а-яё])[^\\r\\n]{2,100})?");
                m.put("workplace", "(?:Работа|Диссертационная\\s+работа|Диссертация)\\s+выполнена[\\s\\S]{1,1400}?"
                        + "(?=\\R\\h*(?:Научн[а-яё\\h]+(?:руководитель|консультант)|Официальн[а-яё\\h]+оппонент|В\\s+20\\d{2}\\s+году)|[.]\\h*\\R|\\z)");
                m.put("supervisor", "Научн[а-яё\\h]+(?:руководитель|консультант)\\h*[:—-]?\\s*"
                        + "(?<value>[\\s\\S]{1,1000}?)(?=\\R\\h*(?:Официальн[а-яё\\h]+оппонент|Ведущ[а-яё\\h]+организаци|"
                        + "(?:Москва|Санкт-Петербург|[А-ЯЁ][а-яё-]+)\\s*(?:[–—-]\\s*)?20\\d{2}\\b|Защита\\b|С диссертацией\\b)|\\z)");
                if (kind.equals("ABSTRACT")) {
                    m.put("propositions", "(?:положения[^\\n]*защит|выносимые на защит)[\\s\\S]{0,3500}");
                    m.put("novelty", "Научная новизна[\\s\\S]{0,3000}");
                    m.put("publications", "(?:Публикации|Список опубликованных|Основные публикации)[\\s\\S]{0,5000}");
                }
            }
            case "ORGANIZATION_CONCLUSION" -> {
                m.put("organization", "(?:Федеральн[а-яё ]+|ФГБОУ|ФГАОУ|ФГБУН)[^\\n]*(?:\\n[^\\n]+){0,3}");
                m.put("workplace", "(?:выполнена|выполнялась)[\\s\\S]{1,1400}?(?=[.]\\h*\\R|\\R\\h*В\\s+20\\d{2}\\s+году|\\z)");
                m.put("personalContribution", "(?:Личн[а-яё ]+вклад|участие автора)[\\s\\S]{0,2000}");
                m.put("characterization", "(?:характеризуется|проявил|зарекомендовал|самостоятельн)[\\s\\S]{0,1200}");
            }
            case "COMMISSION_DECISION", "ACCEPTANCE_DECISION" -> {
                m.put("decisionKind", "(?:РЕШЕНИЕ|ВЫПИСКА|ПРОТОКОЛ)[^\\n]*");
                m.put("decisionDate", "(?:\\d{1,2}[.]\\d{1,2}[.]\\d{4}|[«\"]?\\d{1,2}[»\"]?\\s+[а-яё]+\\s+20\\d{2})");
                m.put("decisionNumber", "(?:№|протокол)[ \\n]*[0-9/–-]+");
                m.put("council", "\\b(?:24\\.\\d\\.\\d{3}\\.\\d{2}|Д\\s*\\d{3}\\.\\d{3}\\.\\d{2})");
                if (kind.equals("ACCEPTANCE_DECISION")) {
                    m.put("defenseDate", "(?:назначить\\s+(?:дату\\s+)?защит[уы]|защит[ау]\\s+состоится|провести\\s+защиту)[^\\n]*");
                    m.put("opponents", "(?:официальными оппонентами|оппонент[а-яё]*:)[\\s\\S]{0,1800}");
                    m.put("leadingOrganization", "ведущ[а-яё ]+организаци[а-яё]*[\\s\\S]{0,900}");
                }
            }
            case "APPLICANT_STATEMENT", "EDUCATION" -> {
                m.put("citizenship", "Гражданство\\h*[:—-]?\\h*[^\\r\\n]+");
                m.put("birthDate", "Дата\\s+рождения\\h*[:—-]?\\h*[^\\r\\n]+");
                m.put("graduationYear", "(?:Год\\s+окончания|Окончил[а]?)\\h*[:—-]?\\h*[^\\r\\n]+");
                m.put("educationOrganization", "(?:Учебное\\s+заведение|Образовательная\\s+организация)\\h*[:—-]?\\h*[^\\r\\n]+");
                m.put("educationDirection", "(?:Направление\\s+подготовки|Специальность)\\h*[:—-]?\\h*[^\\r\\n]+");
                m.put("qualification", "Квалификация\\h*[:—-]?\\h*[^\\r\\n]+");
                m.put("postgraduate", "Аспирантур[а-яё]*[^\\r\\n]*");
                m.put("exams", "Кандидатские\\s+экзамены[^\\r\\n]*");
                m.put("employment", "Место\\s+работы\\h*[:—-]?\\h*[^\\r\\n]+");
                m.put("applicantPosition", "Должность\\h*[:—-]?\\h*[^\\r\\n]+");
            }
            case "IMPLEMENTATION_ACT" -> m.put("implementation", "(?:внедрен[а-яё]*|использу[а-яё]*|акт\\s+внедрения)[\\s\\S]{0,1800}");
            default -> {
                m.put("author", "(?:Фамилия[^\\n]*|Ф[.]?И[.]?О[.]?[^\\n]*|[А-ЯЁ][а-яё]+ [А-ЯЁ][а-яё]+ [А-ЯЁ][а-яё]+)");
                m.put("role", "(?:научный руководитель|научный консультант|официальный оппонент|ведущая организация)");
                m.put("degree", "(?:доктор|кандидат)[а-яё ]+наук");
                m.put("academicTitle", "(?:профессор|доцент|академик)[^\\n]*");
                m.put("position", "(?:Должность|заведующ|профессор кафедры|директор)[^\\n]*(?:\\n[^\\n]+)?");
                m.put("organization", "(?:Место работы|Полное наименование|Федеральн[а-яё ]+|ФГБОУ|ФГАОУ)[^\\n]*(?:\\n[^\\n]+){0,3}");
                if (!kind.equals("PARTICIPANTS")) {
                    m.put("date", "(?:\\d{1,2}[.]\\d{1,2}[.]\\d{4}|[«\"]?\\d{1,2}[»\"]?\\s+[а-яё]+\\s+20\\d{2})");
                    m.put("characterization", "(?:характеризуется|актуальность|самостоятельн|проявил)[\\s\\S]{0,1200}");
                    m.put("remarks", "(?:Замечани[яе]|недостатк|дискуссионн)[\\s\\S]{0,2500}");
                    m.put("assessment", "(?:заслуживает|соответствует требованиям|не соответствует требованиям|рекоменд)[\\s\\S]{0,1000}");
                    // The applicant's biography and signature certifiers are not reviewer metadata.
                    // ReviewDetails extracts these attributes only from the reviewer's signature block.
                    for (String key : List.of("author", "degree", "position", "organization", "academicTitle")) m.remove(key);
                }
            }
        }
        return m;
    }
}
