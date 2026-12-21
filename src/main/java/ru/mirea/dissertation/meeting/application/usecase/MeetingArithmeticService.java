package ru.mirea.dissertation.meeting.application.usecase;
import org.springframework.stereotype.Service;
import ru.mirea.dissertation.meeting.application.api.MeetingArithmetic;
import ru.mirea.dissertation.meeting.domain.Ballot;
@Service
final class MeetingArithmeticService implements MeetingArithmetic {
    @Override public Result evaluate(int total, int present, Integer yes, Integer no, Integer invalid, int qn, int qd, int vn, int vd) {
        var r = Ballot.evaluate(total, present, yes, no, invalid, qn, qd, vn, vd);
        return new Result(r.status(), r.requiredPresent(), r.requiredFor(), r.message());
    }
}
