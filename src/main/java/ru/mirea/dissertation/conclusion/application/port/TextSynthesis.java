package ru.mirea.dissertation.conclusion.application.port;

import java.util.List;
import ru.mirea.dissertation.conclusion.application.api.ConclusionProjects.*;
import ru.mirea.dissertation.conclusion.application.api.SectionSynthesis.*;

public interface TextSynthesis {
    ModelStatus status();
    Generated generate(SynthesisInput input);
    List<Verification> verify(SynthesisInput input, Generated generated);
    record Generated(List<SynthesizedClaim> claims, List<String> notes, String model, String modelDigest, String promptVersion) {
        public Generated { claims = List.copyOf(claims); notes = List.copyOf(notes); }
    }
}
