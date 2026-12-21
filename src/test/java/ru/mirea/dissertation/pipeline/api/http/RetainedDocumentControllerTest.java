package ru.mirea.dissertation.pipeline.api.http;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import tools.jackson.databind.json.JsonMapper;
import ru.mirea.dissertation.pipeline.application.api.ExtractionJobs;

class RetainedDocumentControllerTest {
    @Test void sendsOnlyNewFileBytesAndPinnedRetainedIdsToQueue() throws Exception {
        var jobs=mock(ExtractionJobs.class);var controller=new ExtractionJobController(jobs);
        var defense=UUID.randomUUID();var key=UUID.randomUUID();var base=UUID.randomUUID();var retained=List.of("doc-1","doc-2");
        var job=new ExtractionJobs.Job(UUID.randomUUID(),defense,key,base,"QUEUED",0,Instant.EPOCH,null,null,null,"",retained);
        when(jobs.enqueue(eq(defense),eq(key),eq(base),anyList(),eq(retained))).thenReturn(job);
        var manifest=JsonMapper.builder().build().readValue("""
                {"requestKey":"%s","expectedSnapshotId":"%s","retainedDocumentIds":["doc-1","doc-2"],
                 "documents":[{"fileIndex":0,"kind":"SPECIALTY_PASSPORT","fromPage":1,"toPage":8}]}
                """.formatted(key,base),ExtractionJobController.Manifest.class);
        var response=controller.enqueue(defense,List.of(new MockMultipartFile("files","passport.pdf","application/pdf",new byte[]{9})),manifest);
        assertThat(response.getStatusCode().value()).isEqualTo(202);assertThat(response.getBody()).isEqualTo(job);
        verify(jobs).enqueue(eq(defense),eq(key),eq(base),argThat(inputs->inputs.size()==1&&inputs.getFirst().filename().equals("passport.pdf")&&Arrays.equals(inputs.getFirst().content(),new byte[]{9})),eq(retained));
    }
    @Test void olderManifestWithoutRetainedIdsKeepsTheReplacementContract() throws Exception {
        var jobs=mock(ExtractionJobs.class);var controller=new ExtractionJobController(jobs);var defense=UUID.randomUUID();
        var manifest=JsonMapper.builder().build().readValue("""
                {"requestKey":"%s","expectedSnapshotId":null,"documents":[{"fileIndex":0,"kind":"ABSTRACT"}]}
                """.formatted(UUID.randomUUID()),ExtractionJobController.Manifest.class);
        controller.enqueue(defense,List.of(new MockMultipartFile("files","abstract.pdf","application/pdf",new byte[]{1})),manifest);
        verify(jobs).enqueue(eq(defense),eq(manifest.requestKey()),isNull(),argThat(inputs->inputs.size()==1),isNull());
    }
}
