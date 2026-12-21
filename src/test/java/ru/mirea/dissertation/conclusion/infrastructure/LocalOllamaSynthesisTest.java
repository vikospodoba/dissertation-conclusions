package ru.mirea.dissertation.conclusion.infrastructure;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import java.net.*;
import java.net.http.*;
import java.nio.ByteBuffer;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import tools.jackson.databind.json.JsonMapper;
import ru.mirea.dissertation.conclusion.application.api.ConclusionProjects.*;
import ru.mirea.dissertation.conclusion.application.api.SynthesisFailure;

class LocalOllamaSynthesisTest {
    private final JsonMapper json=JsonMapper.builder().build();
    private LocalOllamaSynthesis model;
    private String content,doneReason="stop",digest="a".repeat(64); private boolean remote;
    private final List<String> requests=new ArrayList<>();
    @BeforeEach void setup() throws Exception {
        var client=mock(HttpClient.class);
        when(client.send(any(HttpRequest.class),org.mockito.ArgumentMatchers.<HttpResponse.BodyHandler<byte[]>>any())).thenAnswer(invocation->{
            HttpRequest request=invocation.getArgument(0); byte[] bytes;
            if(request.uri().getPath().equals("/api/tags")) {
                var tag=new LinkedHashMap<String,Object>();tag.put("name","local-test");tag.put("digest",digest);tag.put("details",Map.of("format","gguf"));if(remote)tag.put("remote_host","https://remote.example");
                bytes=json.writeValueAsBytes(Map.of("models",List.of(tag)));
            } else {
                String body=body(request);requests.add(body);
                String response=body.contains("doc-second")?content.replace("e1","e2"):content;
                bytes=json.writeValueAsBytes(Map.of("model","local-test","done",true,"done_reason",doneReason,"message",Map.of("role","assistant","content",response)));
            }
            @SuppressWarnings("unchecked") HttpResponse<byte[]> response=mock(HttpResponse.class);
            when(response.statusCode()).thenReturn(200);when(response.body()).thenReturn(bytes);return response;
        });
        model=new LocalOllamaSynthesis(json,"http://127.0.0.1:11434","local-test",true,5,()->client);
        content=json.writeValueAsString(Map.of("claims",List.of(Map.of("text","Предложен метод обработки сигнала.","citations",List.of(Map.of("sourceId","e1","quoteId","e1.q1")))),"notes",List.of()));
    }
    private String body(HttpRequest request) {
        var bytes=new ByteArrayOutputStream(); var completed=new CompletableFuture<String>();
        request.bodyPublisher().orElseThrow().subscribe(new Flow.Subscriber<ByteBuffer>() {
            public void onSubscribe(Flow.Subscription subscription){subscription.request(Long.MAX_VALUE);}
            public void onNext(ByteBuffer buffer){byte[] chunk=new byte[buffer.remaining()];buffer.get(chunk);bytes.writeBytes(chunk);}
            public void onError(Throwable error){completed.completeExceptionally(error);}
            public void onComplete(){completed.complete(bytes.toString(StandardCharsets.UTF_8));}
        });
        return completed.join();
    }
    @Test void sendsSchemaAndPreservesClaimsThenChecksMeaning() {
        var result=model.generate(input());assertThat(result.claims()).hasSize(1);assertThat(result.modelDigest()).isEqualTo(digest);
        var sent=json.readTree(requests.getFirst());assertThat(sent.path("stream").asBoolean()).isFalse();assertThat(sent.path("think").asBoolean()).isFalse();
        assertThat(sent.path("format").path("properties").has("claims")).isTrue();assertThat(requests.getFirst()).contains("Предложен метод обработки сигнала.");
        content="{\"checks\":[{\"index\":1,\"verdict\":\"SUPPORTED\",\"reason\":\"Основание есть\"}]}";
        assertThat(model.verify(input(),result).getFirst().verdict()).isEqualTo("SUPPORTED");assertThat(requests).hasSize(2);
    }
    @Test void rejectsTruncatedAndUnexpectedOrMalformedResponses() {
        doneReason="length";assertThatThrownBy(()->model.generate(input())).isInstanceOf(SynthesisFailure.class).hasMessageContaining("не завершила");
        doneReason="stop";content="{\"claims\":[],\"notes\":[],\"extra\":true}";assertThatThrownBy(()->model.generate(input())).isInstanceOf(SynthesisFailure.class);
        content="not JSON";assertThatThrownBy(()->model.generate(input())).isInstanceOf(SynthesisFailure.class);
    }
    @Test void rejectsRemoteModelsAndNonLoopbackEndpoints() {
        remote=true;assertThat(model.status().available()).isFalse();assertThatThrownBy(()->model.generate(input())).isInstanceOf(SynthesisFailure.class);assertThat(requests).isEmpty();
        assertThatThrownBy(()->new LocalOllamaSynthesis(json,"https://example.com","model",true,5)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->new LocalOllamaSynthesis(json,"http://localhost:11434@evil.example","model",true,5)).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void detectsChangedModelBetweenGenerationAndVerification() {
        var generated=model.generate(input());digest="b".repeat(64);
        assertThatThrownBy(()->model.verify(input(),generated)).isInstanceOf(SynthesisFailure.class).hasMessageContaining("изменилась");assertThat(requests).hasSize(1);
    }
    @Test void preparesEachReviewInASeparateRequestWithoutLosingItsSourceAddress() {
        var first=new SynthesisSource("e1","document.doc-first.remarks","Замечания",false,new Source(UUID.randomUUID(),"doc-first","sha","reviews.pdf",1,"Предложен метод обработки сигнала.","PDF_TEXT"));
        var second=new SynthesisSource("e2","document.doc-second.remarks","Замечания",false,new Source(UUID.randomUUID(),"doc-second","sha","reviews.pdf",3,"Предложен метод обработки сигнала.","PDF_TEXT"));
        var result=model.generate(new SynthesisInput(UUID.randomUUID(),1,UUID.randomUUID(),0,"reviews","Обзор отзывов",false,List.of(first,second),"hash"));
        assertThat(requests).hasSize(2);
        assertThat(json.readTree(requests.getFirst()).path("messages").get(1).path("content").asText()).contains("doc-first").doesNotContain("doc-second");
        assertThat(result.claims()).hasSize(2);
        assertThat(result.claims().get(0).citations().getFirst().sourceId()).isEqualTo("e1");
        assertThat(result.claims().get(1).citations().getFirst().sourceId()).isEqualTo("e2");
    }
    @Test void excludesPublicationSummaryFromPersonalContributionModelInput() {
        String quote="Публикации и личный вклад автора. По теме диссертационной работы опубликовано десять научных работ в журналах по специальности и материалах международных конференций. Все научные результаты получены автором лично или совместно с научным руководителем.";
        var source=new SynthesisSource("e1","document.doc-1.personalContribution","Личный вклад",false,new Source(UUID.randomUUID(),"doc-1","sha","abstract.pdf",5,quote,"PDF_TEXT"));
        model.generate(new SynthesisInput(UUID.randomUUID(),1,UUID.randomUUID(),0,"personalContribution","Личный вклад",false,List.of(source),"hash"));
        String sent=json.readTree(requests.getFirst()).path("messages").get(1).path("content").asText();
        assertThat(sent).contains("Все научные результаты получены").doesNotContain("опубликовано десять");
    }
    @Test void unavailableSocketDoesNotPreventApplicationStartupOrChangeTheProject() {
        var unavailable=new LocalOllamaSynthesis(json,"http://127.0.0.1:11434","local-test",true,5,()->{throw new UncheckedIOException(new IOException("socket unavailable"));});
        assertThat(unavailable.status().available()).isFalse();
        assertThatThrownBy(()->unavailable.generate(input())).isInstanceOf(SynthesisFailure.class).hasMessageContaining("подключиться");
        var disabled=new LocalOllamaSynthesis(json,"http://127.0.0.1:11434","local-test",false,5,()->{throw new AssertionError("Disabled provider must not open a client");});
        assertThat(disabled.status().available()).isFalse();
    }
    private SynthesisInput input(){return new SynthesisInput(UUID.randomUUID(),1,UUID.randomUUID(),0,"novelty","Научная новизна",false,
            List.of(new SynthesisSource("e1","novelty","Новизна",true,new Source(UUID.randomUUID(),"doc","sha","test.pdf",1,"Предложен метод обработки сигнала.","PDF_TEXT"))),"hash");}
}
