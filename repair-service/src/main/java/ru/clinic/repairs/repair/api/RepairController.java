package ru.clinic.repairs.repair.api;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import ru.clinic.repairs.repair.api.RepairPayloads.CreateRepairRequest;
import ru.clinic.repairs.repair.api.RepairPayloads.RepairResponse;
import ru.clinic.repairs.repair.api.RepairPayloads.TransitionRequest;
import ru.clinic.repairs.repair.app.RepairApplicationService;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/repairs")
public class RepairController {

    private final RepairApplicationService repairs;

    public RepairController(RepairApplicationService repairs) {
        this.repairs = repairs;
    }

    @PostMapping
    @PreAuthorize("hasRole('RECEPTIONIST')")
    public ResponseEntity<RepairResponse> create(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CreateRepairRequest request,
            Authentication authentication) {
        var created = repairs.create(request, authentication.getName(), role(authentication), idempotencyKey);
        return ResponseEntity.status(HttpStatus.CREATED)
                .header("Idempotency-Replayed", Boolean.toString(created.replayed()))
                .body(created.response());
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('RECEPTIONIST','LEAD','TECHNICIAN','ADMIN')")
    public List<RepairResponse> list(Authentication authentication) {
        return repairs.list(role(authentication));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('RECEPTIONIST','LEAD','TECHNICIAN','ADMIN')")
    public RepairResponse one(@PathVariable UUID id, Authentication authentication) {
        return repairs.get(id, role(authentication));
    }

    @PostMapping("/{id}/transitions")
    @PreAuthorize("hasAnyRole('LEAD','TECHNICIAN','ADMIN')")
    public RepairResponse transition(
            @PathVariable UUID id,
            @Valid @RequestBody TransitionRequest request,
            Authentication authentication) {
        return repairs.transition(id, request.to(), request.comment(), authentication.getName(), role(authentication));
    }

    private static String role(Authentication authentication) {
        return authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .filter(authority -> authority.startsWith("ROLE_"))
                .map(authority -> authority.substring("ROLE_".length()))
                .findFirst()
                .orElse("");
    }
}
