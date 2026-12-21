package ru.mirea.dissertation.pipeline.application.usecase;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import java.util.concurrent.*;
import org.springframework.stereotype.Service;
import ru.mirea.dissertation.pipeline.application.api.ExtractionJobs;
import ru.mirea.dissertation.pipeline.application.port.JobRepository;
import ru.mirea.dissertation.documents.application.api.*;
import ru.mirea.dissertation.defense.application.api.GetDefenseUseCase;
@Service
final class ExtractionJobsService implements ExtractionJobs {
    private final JobRepository jobs; private final DefenseExtractions extractions; private final GetDefenseUseCase defenses; private final CardCorrections corrections;
    ExtractionJobsService(JobRepository jobs, DefenseExtractions extractions, GetDefenseUseCase defenses, CardCorrections corrections) { this.jobs=jobs;this.extractions=extractions;this.defenses=defenses;this.corrections=corrections; }
    public Job enqueue(UUID defense, UUID key, UUID expected, List<ExtractDocuments.Input> inputs) {
        return enqueue(defense, key, expected, inputs, List.of());
    }
    public Job enqueue(UUID defense, UUID key, UUID expected, List<ExtractDocuments.Input> inputs, List<String> retainedDocumentIds) {
        if (key == null || inputs == null || inputs.isEmpty() || inputs.size()>40) throw new IllegalArgumentException("Нужны ключ запроса и 1–40 документов");
        if (retainedDocumentIds != null && retainedDocumentIds.stream().anyMatch(Objects::isNull)) throw new IllegalArgumentException("Пустой идентификатор сохраняемого документа");
        var retained = retainedDocumentIds == null ? List.<String>of() : List.copyOf(retainedDocumentIds);
        if (new HashSet<>(retained).size() != retained.size() || inputs.size() + retained.size() > 40)
            throw new IllegalArgumentException("Новая версия может содержать до 40 документов без повторяющихся идентификаторов");
        if (defenses.findById(defense).isEmpty()) throw new NoSuchElementException("Защита не найдена");
        if (expected != null && extractions.find(defense, expected).isEmpty()) throw new IllegalArgumentException("Версия относится к другой защите или не найдена");
        if (!retained.isEmpty()) {
            if (expected == null) throw new IllegalArgumentException("Укажите исходную версию для сохраняемых документов");
            var source = extractions.find(defense, expected).orElseThrow();
            if (retained.stream().anyMatch(id -> source.card().documents().stream().noneMatch(d -> d.id().equals(id))))
                throw new IllegalArgumentException("Сохраняемый документ отсутствует в исходной версии");
        }
        long total=0;
        try {
            var digest=MessageDigest.getInstance("SHA-256");
            for (var input:inputs) {
                if (input.kind()==null || input.kind().length()>100 || input.fromPage()<1 || input.toPage()<input.fromPage() || input.toPage()>1000) throw new IllegalArgumentException("Проверьте тип и диапазон документа");
                var bytes=input.content();total+=bytes.length;
                if(bytes.length>30L*1024*1024||total>150L*1024*1024)throw new IllegalArgumentException("Превышен размер комплекта");
                digest.update(MessageDigest.getInstance("SHA-256").digest(bytes));
                digest.update((input.filename()+":"+input.kind()+":"+input.fromPage()+":"+input.toPage()+":"+input.ocr()).getBytes(StandardCharsets.UTF_8));
            }
            digest.update(String.valueOf(expected).getBytes(StandardCharsets.UTF_8));
            retained.stream().sorted().forEach(id -> digest.update(("\nretain:" + id.length() + ":" + id).getBytes(StandardCharsets.UTF_8)));
            return jobs.enqueue(defense,key,expected,HexFormat.of().formatHex(digest.digest()),inputs,retained);
        }catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
    public Job find(UUID defense, UUID id){return jobs.find(defense,id).orElseThrow(()->new NoSuchElementException("Задание не найдено"));}
    public List<Job> list(UUID defense){return jobs.list(defense);}
    public Job retry(UUID defense, UUID id){return jobs.retry(defense,id);}
    public void recoverInterrupted(){jobs.recoverInterrupted();}
    public void runNext(){
        var next=jobs.claim();if(next.isEmpty())return;var job=next.get();
        try (var executor=Executors.newVirtualThreadPerTaskExecutor()) {
            var future=executor.submit(()->{
                var result = job.retainedDocumentIds().isEmpty()
                        ? extractions.saveOnce(job.defenseId(),job.id(),job.expectedSnapshotId(),jobs.inputs(job.id()))
                        : extractions.extendOnce(job.defenseId(),job.id(),job.expectedSnapshotId(),job.retainedDocumentIds(),jobs.inputs(job.id()));
                if (!job.retainedDocumentIds().isEmpty()) corrections.inherit(job.defenseId(),job.expectedSnapshotId(),result.id(),job.retainedDocumentIds());
                return result;
            });
            try {
                var result=future.get(30,TimeUnit.MINUTES);
                jobs.finish(job.id(),"SUCCEEDED",result.id(),"");
            }catch(TimeoutException e){future.cancel(true);jobs.finish(job.id(),"FAILED",null,"Превышено 30 минут. Исходные файлы сохранены; уменьшите комплект или проверьте OCR.");}
            catch(InterruptedException e){future.cancel(true);Thread.currentThread().interrupt();jobs.finish(job.id(),"FAILED",null,"Обработка прервана. Исходные файлы сохранены.");}
            catch(ExecutionException e){
                if(e.getCause() instanceof StaleDocumentSet stale)jobs.finish(job.id(),"STALE",null,stale.getMessage());
                else if (e.getCause() instanceof IllegalArgumentException invalid) jobs.finish(job.id(),"FAILED",null,invalid.getMessage() == null ? "Проверьте параметры файлов" : invalid.getMessage());
                else jobs.finish(job.id(),"FAILED",null,"Обработка не завершена ("+e.getCause().getClass().getSimpleName()+"). Исходные файлы сохранены; можно повторить попытку.");
            }
        }
    }
}
