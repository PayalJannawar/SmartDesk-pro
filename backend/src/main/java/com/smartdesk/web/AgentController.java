package com.smartdesk.web;

import com.smartdesk.model.*;
import com.smartdesk.repo.CustomerRepository;
import com.smartdesk.service.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/** Support agent portal: search customers, create / update / escalate / close tickets. */
@RestController
@RequestMapping("/api/agent")
@RequiredArgsConstructor
public class AgentController {
    private final CustomerRepository customers;
    private final IncidentService incidents;
    private final SmartDeskEngine engine;
    private final EngineQueries queries;

    public record EscalateRequest(String reason) {}

    @GetMapping("/customers")
    public List<Customer> searchCustomers(@RequestParam(defaultValue = "") String q) {
        return q.isBlank() ? customers.findAll() : customers.search(q.trim());
    }

    @PostMapping("/incidents")
    public Incident create(@RequestBody IncidentService.AgentTicketRequest r, @AuthenticationPrincipal User me) {
        if (r.title() == null || r.title().isBlank()) throw new IllegalArgumentException("Title is required");
        return incidents.createByAgent(me, r);
    }

    @PutMapping("/incidents/{id}")
    public Incident update(@PathVariable Long id, @RequestBody IncidentPatch p, @AuthenticationPrincipal User me) {
        return engine.update(id, p, me.getFullName());
    }

    @PostMapping("/incidents/{id}/escalate")
    public Incident escalate(@PathVariable Long id, @RequestBody(required = false) EscalateRequest r, @AuthenticationPrincipal User me) {
        String reason = r == null || r.reason() == null || r.reason().isBlank() ? "Escalated by " + me.getFullName() : r.reason();
        return engine.escalate(id, reason, me.getFullName(), false);
    }

    public record HoldRequest(String reason) {}

    /** Zendesk-style Pending / On-hold: reason = CUSTOMER | THIRD_PARTY | NONE. */
    @PostMapping("/incidents/{id}/hold")
    public Incident hold(@PathVariable Long id, @RequestBody HoldRequest r, @AuthenticationPrincipal User me) {
        Incident i = engine.setHold(id, r.reason(), me.getFullName());
        queries.decorate(i);
        return i;
    }

    @PostMapping("/incidents/{id}/close")
    public Incident close(@PathVariable Long id, @AuthenticationPrincipal User me) {
        return engine.close(id, me.getFullName());
    }
}
