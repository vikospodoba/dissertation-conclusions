package ru.mirea.dissertation.meeting.application.api;
public interface MeetingArithmetic {
    Result evaluate(int total, int present, Integer yes, Integer no, Integer invalid, int qn, int qd, int vn, int vd);
    record Result(String status, int requiredPresent, int requiredFor, String message) {}
}
