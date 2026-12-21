package ru.mirea.dissertation.meeting.domain;

/** Arithmetic only. Policy fractions are supplied and versioned by the reviewer. */
public final class Ballot {
    private Ballot() {}
    public record Result(String status, int requiredPresent, int requiredFor, String message) {}
    public static Result evaluate(int total, int present, Integer yes, Integer no, Integer invalid,
                                  int qn, int qd, int vn, int vd) {
        fraction(qn, qd); fraction(vn, vd);
        if (total < 0 || total > 1000 || present < 0 || present > total)
            throw new IllegalArgumentException("Некорректный состав совета");
        int requiredPresent = ceil(total, qn, qd), requiredFor = ceil(present, vn, vd);
        if (total == 0) return new Result("INSUFFICIENT_DATA", requiredPresent, requiredFor, "Не заполнен состав совета");
        if (present < requiredPresent) return new Result("NO_QUORUM", requiredPresent, requiredFor, "Нет кворума по заданному правилу");
        if (yes == null || no == null || invalid == null)
            return new Result("INSUFFICIENT_DATA", requiredPresent, requiredFor, "Не заполнены результаты тайного голосования");
        if (yes < 0 || no < 0 || invalid < 0 || yes > 1000 || no > 1000 || invalid > 1000 || yes + no + invalid != present)
            return new Result("INVALID", requiredPresent, requiredFor, "Сумма бюллетеней должна равняться числу присутствующих");
        return yes >= requiredFor ? new Result("POSITIVE", requiredPresent, requiredFor, "Порог голосов достигнут")
                : new Result("NEGATIVE", requiredPresent, requiredFor, "Порог голосов не достигнут");
    }
    public static void fraction(int n, int d) {
        if (n < 1 || d < 1 || n > d || d > 1000) throw new IllegalArgumentException("Порог должен быть дробью от 0 до 1");
    }
    private static int ceil(int count, int n, int d) { return (count * n + d - 1) / d; }
}
