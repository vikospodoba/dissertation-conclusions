package ru.mirea.dissertation.defense.api.http;

import jakarta.validation.Valid;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RequestParam;
import ru.mirea.dissertation.defense.application.api.CreateDefenseUseCase;
import ru.mirea.dissertation.defense.application.api.DefenseResult;
import ru.mirea.dissertation.defense.application.api.GetDefenseUseCase;

@RestController
@RequestMapping("/api/v1/defenses")
final class DefenseController {
    private final CreateDefenseUseCase createDefense;
    private final GetDefenseUseCase getDefense;

    DefenseController(CreateDefenseUseCase createDefense, GetDefenseUseCase getDefense) {
        this.createDefense = createDefense;
        this.getDefense = getDefense;
    }

    @PostMapping
    ResponseEntity<DefenseResponse> create(@Valid @RequestBody CreateDefenseRequest request) {
        DefenseResult result = createDefense.create(DefenseApiMapper.toCommand(request));
        return ResponseEntity.created(URI.create("/api/v1/defenses/" + result.id()))
                .body(DefenseApiMapper.toResponse(result));
    }

    @GetMapping("/{id}")
    ResponseEntity<DefenseResponse> findById(@PathVariable UUID id) {
        return getDefense.findById(id)
                .map(DefenseApiMapper::toResponse)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @GetMapping
    java.util.List<DefenseResponse> list(@RequestParam(defaultValue="") String query,
                                         @RequestParam(defaultValue="0") int offset,
                                         @RequestParam(defaultValue="25") int limit) {
        return getDefense.list(query, offset, limit).stream().map(DefenseApiMapper::toResponse).toList();
    }
}
