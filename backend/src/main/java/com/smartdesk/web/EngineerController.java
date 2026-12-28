package com.smartdesk.web;

import com.smartdesk.dsa.ShiftOptimizer;
import com.smartdesk.model.*;
import com.smartdesk.repo.*;
import com.smartdesk.service.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/** Engineer portal: In Progress / Queue / Completed, Resolve, availability and the shift optimiser. */
@RestController
@RequestMapping("/api/engineer")
@RequiredArgsConstructor
public class EngineerController {
    private final EngineerRepository engineers;
    private final IncidentRepository incidents;
    private final SmartDeskEngine engine;
    private final EngineQueries queries;

    public record EscalateRequest(String reason) {}

    private Engineer me(User u, Long engineerId) {
        if (u.getRole() == Role.ADMIN && engineerId != null)
            return engineers.findById(engineerId).orElseThrow(() -> new IllegalArgumentException("Unknown engineer"));
        return engineers.findByUserId(u.getId()).orElseThrow(() -> new IllegalArgumentException("No engineer profile for this user"));
    }

    @GetMapping("/board")
    public Map<String, Object> board(@RequestParam(required = false) Long engineerId, @AuthenticationPrincipal User u) {
        Engineer e = me(u, engineerId);
        Map<String, Object> m = new LinkedHashMap<>();
        for (Map<String, Object> w : queries.workloads()) {
            if (e.getId().equals(w.get("id"))) { m.putAll(w); break; }
        }
        List<Map<String, Object>> done = new ArrayList<>();
        for (Incident i : incidents.findByAssignedEngineerIdOrderByIdDesc(e.getId()))
            if (i.getStatus() == IncidentStatus.RESOLVED || i.getStatus() == IncidentStatus.CLOSED) {
                Map<String, Object> b = queries.brief(i, null);
                b.put("resolutionMin", Math.round(i.getResolutionMin() * 10) / 10.0);
                done.add(b);
            }
        m.put("completed", done);
        return m;
    }

    @PostMapping("/incidents/{id}/resolve")
    public Incident resolve(@PathVariable Long id, @AuthenticationPrincipal User u) {
        owns(id, u);
        return engine.resolve(id, u.getFullName());
    }

    @PostMapping("/incidents/{id}/escalate")
    public Incident escalate(@PathVariable Long id, @RequestBody(required = false) EscalateRequest r, @AuthenticationPrincipal User u) {
        owns(id, u);
        String reason = r == null || r.reason() == null || r.reason().isBlank() ? "Engineer requested senior help" : r.reason();
        return engine.escalate(id, reason, u.getFullName(), false);
    }

    @PostMapping("/availability")
    public Map<String, Object> availability(@RequestBody Map<String, Boolean> body, @RequestParam(required = false) Long engineerId,
                                            @AuthenticationPrincipal User u) {
        Engineer e = me(u, engineerId);
        e.setAvailable(Boolean.TRUE.equals(body.get("available")));
        engineers.save(e);
        engine.redispatch();
        return Map.of("available", e.isAvailable());
    }

    /** DYNAMIC PROGRAMMING: best subset of the queue that fits in the remaining shift time. */
    @GetMapping("/optimize")
    public ShiftOptimizer.Result optimize(@RequestParam(required = false) Long engineerId, @RequestParam(required = false) Integer minutes,
                                          @AuthenticationPrincipal User u) {
        return queries.optimizeFor(me(u, engineerId).getId(), minutes);
    }

    private void owns(Long incidentId, User u) {
        if (u.getRole() == Role.ADMIN) return;
        Engineer e = me(u, null);
        Incident i = incidents.findById(incidentId).orElseThrow(() -> new IllegalArgumentException("Unknown incident"));
        if (!e.getId().equals(i.getAssignedEngineerId())) throw new AccessDeniedException("This ticket is not assigned to you");
    }
}
