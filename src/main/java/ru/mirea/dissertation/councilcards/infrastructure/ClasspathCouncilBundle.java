package ru.mirea.dissertation.councilcards.infrastructure;
import java.io.IOException;
import java.util.List;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;
import ru.mirea.dissertation.councilcards.application.api.CouncilCards.*;
import ru.mirea.dissertation.councilcards.application.port.CouncilBundle;
@Component
final class ClasspathCouncilBundle implements CouncilBundle {
    private static final String ROOT="/council/24.2.326.02/";
    private final Profile profile;
    private final List<Sample> samples;
    ClasspathCouncilBundle(JsonMapper json) {
        profile=json.readValue(read("profile.json"),Profile.class);
        samples=List.of(json.readValue(read("samples.json"),Sample[].class));
        if(profile.fields().size()!=95||profile.fields().stream().map(Field::code).distinct().count()!=95)
            throw new IllegalStateException("Council field map must contain 95 distinct fields");
    }
    public Profile profile(){return profile;}
    public List<Sample> samples(){return samples;}
    public byte[] template(){return read("template.docx");}
    private static byte[] read(String name) {
        try(var stream=ClasspathCouncilBundle.class.getResourceAsStream(ROOT+name)) {
            if(stream==null)throw new IllegalStateException("Missing council bundle: "+name);
            return stream.readAllBytes();
        }catch(IOException e){throw new IllegalStateException("Cannot read council bundle",e);}
    }
}
