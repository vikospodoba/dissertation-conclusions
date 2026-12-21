package ru.mirea.dissertation.conclusion.api.http;

import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import ru.mirea.dissertation.conclusion.application.api.ConclusionProjects;

@RestController
@RequestMapping("/api/v1/defense-projects")
final class ProjectRegistryController {
    private final ConclusionProjects projects;
    ProjectRegistryController(ConclusionProjects projects) { this.projects = projects; }
    @GetMapping
    ResponseEntity<?> list(@RequestParam(defaultValue="") String query, @RequestParam(defaultValue="0") int offset,
                            @RequestParam(defaultValue="25") int limit) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(projects.list(query, offset, limit));
    }
    @ExceptionHandler(IllegalArgumentException.class)
    ProblemDetail invalid(IllegalArgumentException error) { return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, error.getMessage()); }
}
