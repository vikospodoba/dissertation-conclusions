package ru.mirea.dissertation.audit.api.http;
import java.util.UUID;
import org.springframework.web.bind.annotation.*;
import ru.mirea.dissertation.audit.application.api.AuditTrail;
@RestController
@RequestMapping("/api/v1/defenses/{defenseId}/audit")
final class AuditController {
    private final AuditTrail audit;
    AuditController(AuditTrail audit){this.audit=audit;}
    @GetMapping Object list(@PathVariable UUID defenseId){return audit.list(defenseId);}
}
