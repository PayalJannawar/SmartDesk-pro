package com.smartdesk.web;

import com.smartdesk.model.Attachment;
import com.smartdesk.model.ServiceNode;
import com.smartdesk.repo.AttachmentRepository;
import com.smartdesk.repo.ServiceNodeRepository;
import com.smartdesk.repo.SlaRuleRepository;
import com.smartdesk.service.FileStorage;
import com.smartdesk.service.MonitoringService;
import com.smartdesk.service.SmartDeskEngine;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

/** Endpoints that need no login: the Monitoring Console, reference data and uploaded files. */
@RestController
@RequiredArgsConstructor
public class PublicController {
    private final MonitoringService monitoring;
    private final ServiceNodeRepository services;
    private final SlaRuleRepository slaRules;
    private final SmartDeskEngine engine;
    private final AttachmentRepository attachments;
    private final FileStorage storage;

    // ---------------- Monitoring console (public) ----------------
    @GetMapping("/api/monitoring/alerts")
    public List<Map<String, Object>> alerts() { return monitoring.latest(); }

    @PostMapping("/api/monitoring/generate")
    public Map<String, Object> generate() { return MonitoringService.map(monitoring.generate()); }

    @PostMapping("/api/monitoring/alerts/{id}/forward")
    public Map<String, Object> forward(@PathVariable Long id) { return MonitoringService.map(monitoring.forward(id)); }

    @GetMapping("/api/monitoring/settings")
    public Map<String, Object> settings() {
        return Map.of("streamEnabled", monitoring.isStreamEnabled(), "autoForward", monitoring.isAutoForward());
    }

    @PostMapping("/api/monitoring/settings")
    public Map<String, Object> setSettings(@RequestBody Map<String, Boolean> body) {
        if (body.containsKey("streamEnabled")) monitoring.setStreamEnabled(body.get("streamEnabled"));
        if (body.containsKey("autoForward")) monitoring.setAutoForward(body.get("autoForward"));
        return settings();
    }

    // ---------------- Reference data ----------------
    @GetMapping("/api/meta")
    public Map<String, Object> meta() {
        Map<String, Object> m = new LinkedHashMap<>();
        List<Map<String, Object>> svc = new ArrayList<>();
        for (ServiceNode s : services.findAll()) svc.add(Map.of("name", s.getName(), "tier", String.valueOf(s.getTier())));
        m.put("services", svc);
        m.put("teams", List.of("PAYMENTS", "CORE_BANKING", "DATABASE", "NETWORK", "INFRA", "APPLICATION", "SECURITY"));
        m.put("categories", List.of("Payments", "Core Banking", "Database", "Network", "Infrastructure", "Application", "Security"));
        m.put("severities", List.of(1, 2, 3, 4));
        Map<Integer, Integer> sla = new LinkedHashMap<>();
        for (int s = 1; s <= 4; s++) sla.put(s, engine.slaTarget(s));
        m.put("sla", sla);
        m.put("timeScale", engine.getTimeScale());
        return m;
    }

    // ---------------- Uploaded files ----------------
    @GetMapping("/api/files/{storedName}")
    public ResponseEntity<?> file(@PathVariable String storedName) throws Exception {
        Attachment a = attachments.findByStoredName(storedName).orElse(null);
        if (a == null) return ResponseEntity.notFound().build();
        Path p = storage.resolve(storedName);
        if (!Files.exists(p)) return ResponseEntity.notFound().build();
        MediaType mt;
        try { mt = a.getContentType() == null ? MediaType.APPLICATION_OCTET_STREAM : MediaType.parseMediaType(a.getContentType()); }
        catch (Exception e) { mt = MediaType.APPLICATION_OCTET_STREAM; }
        return ResponseEntity.ok().contentType(mt)
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"" + a.getFileName() + "\"")
                .body(new FileSystemResource(p));
    }
}
