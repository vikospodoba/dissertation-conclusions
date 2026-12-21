package ru.mirea.dissertation.conclusion.application.api;

/** A safe diagnostic code and message; provider responses and source texts are never error details. */
public final class SynthesisFailure extends RuntimeException {
    private final String code;
    public SynthesisFailure(String code, String message) { super(message); this.code = code; }
    public String code() { return code; }
}
