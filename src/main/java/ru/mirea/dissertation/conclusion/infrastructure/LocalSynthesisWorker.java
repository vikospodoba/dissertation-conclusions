package ru.mirea.dissertation.conclusion.infrastructure;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.*;
import ru.mirea.dissertation.conclusion.application.api.SectionSynthesis;

/** A standalone, single-instance worker. The HTTP request only enqueues the immutable input. */
@Configuration @EnableScheduling
@ConditionalOnProperty(name="synthesis.worker.enabled", havingValue="true", matchIfMissing=true)
class LocalSynthesisWorker {
    private final SectionSynthesis synthesis;
    LocalSynthesisWorker(SectionSynthesis synthesis) { this.synthesis = synthesis; }
    @EventListener(ApplicationReadyEvent.class) public void recover() { synthesis.recoverInterrupted(); }
    @Scheduled(fixedDelayString="${synthesis.poll-delay-ms:1000}", initialDelay=3000) public void process() { synthesis.runNext(); }
}
