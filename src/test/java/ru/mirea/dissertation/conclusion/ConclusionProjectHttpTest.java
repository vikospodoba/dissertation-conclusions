package ru.mirea.dissertation.conclusion;
import static org.assertj.core.api.Assertions.*;
import java.net.URI;
import java.net.http.*;
import java.time.LocalDate;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.json.JsonMapper;
import ru.mirea.dissertation.bootstrap.DissertationConclusionsApplication;
import ru.mirea.dissertation.defense.application.api.*;
import ru.mirea.dissertation.documents.application.api.*;
import ru.mirea.dissertation.documents.application.port.ExtractionArchive;
@SpringBootTest(classes=DissertationConclusionsApplication.class,webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("dev")
class ConclusionProjectHttpTest {
    @Autowired Environment environment;@Autowired CreateDefenseUseCase defenses;@Autowired ExtractionArchive archive;@Autowired JsonMapper json;
    @Test void browserCanGenerateSaveAndExportWithoutBypassingVersionChecks()throws Exception{
        var defense=defenses.create(new CreateDefenseCommand("test","Тест HTTP проекта",Degree.CANDIDATE,LocalDate.of(2027,1,1)));
        var snapshot=archive.append(defense.id(),new ExtractDocuments.Card("REVIEW",List.of(),Map.of(),Map.of()),List.of());
        String path="http://127.0.0.1:"+environment.getProperty("local.server.port")+"/api/v1/defenses/"+defense.id()+"/conclusion-project";
        try(var client=HttpClient.newHttpClient()){
            var generate=HttpRequest.newBuilder(URI.create(path+"/generate")).header("Content-Type","application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(Map.of("snapshotId",snapshot.id(),"expectedVersion",0,"actor","Проверяющий","reason","Начало")))).build();
            var response=client.send(generate,HttpResponse.BodyHandlers.ofString());assertThat(response.statusCode()).isEqualTo(200);
            var tree=json.readTree(response.body());assertThat(tree.get("version").asInt()).isEqualTo(1);assertThat(tree.get("status").asText()).isEqualTo("DRAFT");
            String save="""
                    {"expectedVersion":1,"actor":"Проверяющий","reason":"Ручная правка",
                     "facts":[{"key":"identity.applicant","value":"Иванов Иван Иванович","confirmed":true}],"sections":[],"publications":[],"specialtyMappings":[],
                     "policy":{"minimumPublications":null,"quorumNumerator":2,"quorumDenominator":3,"voteNumerator":2,"voteDenominator":3,"confirmed":false,"basis":""},
                     "meeting":{"members":[],"forVotes":null,"againstVotes":null,"invalidVotes":null,"rosterConfirmed":false,"openVoteConfirmed":false,"remarks":"","responses":""}}
                    """;
            var put=HttpRequest.newBuilder(URI.create(path)).header("Content-Type","application/json").PUT(HttpRequest.BodyPublishers.ofString(save)).build();
            var saved=client.send(put,HttpResponse.BodyHandlers.ofString());assertThat(saved.statusCode()).isEqualTo(200);assertThat(json.readTree(saved.body()).get("version").asInt()).isEqualTo(2);
            assertThat(client.send(put,HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(409);
            var docx=client.send(HttpRequest.newBuilder(URI.create(path+"/versions/2/document.docx")).GET().build(),HttpResponse.BodyHandlers.ofByteArray());
            assertThat(docx.statusCode()).isEqualTo(200);assertThat(docx.body()[0]).isEqualTo((byte)'P');assertThat(docx.headers().firstValue("content-type").orElseThrow()).contains("wordprocessingml");
            var checks=client.send(HttpRequest.newBuilder(URI.create(path+"/checks")).GET().build(),HttpResponse.BodyHandlers.ofString());assertThat(checks.statusCode()).isEqualTo(200);assertThat(checks.body()).contains("REQUIRED_FIELD");
            var segment=client.send(HttpRequest.newBuilder(URI.create(path+"/segment-text")).header("Content-Type","application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("{\"text\":\"Первое утверждение. Второе утверждение.\"}")).build(),HttpResponse.BodyHandlers.ofString());
            assertThat(segment.statusCode()).isEqualTo(200);assertThat(json.readTree(segment.body()).size()).isEqualTo(2);
            String withClaim=save.replace("\"expectedVersion\":1","\"expectedVersion\":2").replace("\"sections\":[]","""
                    "sections":[{"id":"novelty","text":"Ручной тезис","confirmed":true,"bases":["identity.applicant"],
                    "claims":[{"id":"statement","text":"Ручной тезис","confirmed":true,"bases":["identity.applicant"]}]}]
                    """.strip());
            var claimResponse=client.send(HttpRequest.newBuilder(URI.create(path)).header("Content-Type","application/json")
                    .PUT(HttpRequest.BodyPublishers.ofString(withClaim)).build(),HttpResponse.BodyHandlers.ofString());
            assertThat(claimResponse.statusCode()).isEqualTo(200);assertThat(claimResponse.body()).contains("manual-1","Ручной тезис","Проверяющий");
            var get=client.send(HttpRequest.newBuilder(URI.create(path)).GET().build(),HttpResponse.BodyHandlers.ofString());
            assertThat(get.body()).isEqualTo(claimResponse.body());
        }
    }
}
