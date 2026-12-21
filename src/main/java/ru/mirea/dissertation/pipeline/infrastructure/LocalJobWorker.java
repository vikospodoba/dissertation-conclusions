package ru.mirea.dissertation.pipeline.infrastructure;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import ru.mirea.dissertation.pipeline.application.api.ExtractionJobs;
/** Standalone single-instance worker; SIOUD deployment will supply its shared queue. */
@Configuration @EnableScheduling
@ConditionalOnProperty(name="pipeline.worker.enabled",havingValue="true",matchIfMissing=true)
class LocalJobWorker {
    private final ExtractionJobs jobs;
    LocalJobWorker(ExtractionJobs jobs){this.jobs=jobs;}
    @EventListener(ApplicationReadyEvent.class) public void recover(){jobs.recoverInterrupted();}
    @Scheduled(fixedDelayString="${pipeline.poll-delay-ms:1000}", initialDelay=2000) public void process(){jobs.runNext();}
}
