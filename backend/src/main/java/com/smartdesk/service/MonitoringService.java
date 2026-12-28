package com.smartdesk.service;

import com.smartdesk.model.Incident;
import com.smartdesk.model.MonitoringAlert;
import com.smartdesk.model.ServiceNode;
import com.smartdesk.repo.MonitoringAlertRepository;
import com.smartdesk.repo.ServiceNodeRepository;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Simulated monitoring stack (Splunk, Prometheus, Grafana, AppDynamics). Generates a random alert every
 * 5-10 seconds (or on demand). Forwarding an alert (manually, or automatically when auto-forward is on)
 * creates an incident in the SmartDesk backend.
 */
@Service
@RequiredArgsConstructor
public class MonitoringService {
    private final MonitoringAlertRepository alerts;
    private final ServiceNodeRepository services;
    private final IncidentService incidentService;
    private final Notifier notifier;

    private volatile boolean streamEnabled = true;
    private volatile boolean autoForward = false;
    private volatile long nextAt = 0;
    private final Random rnd = new Random();

    private record Tpl(String source, String text, int severity) {}

    private static final List<Tpl> TEMPLATES = List.of(
            new Tpl("Splunk", "ERROR rate spike in %s logs: 480 errors/min", 2),
            new Tpl("Splunk", "Repeated unauthorized access attempts detected on %s", 1),
            new Tpl("Splunk", "Slow query warnings increasing on %s", 3),
            new Tpl("Splunk", "Log ingestion lag for %s above 5 minutes", 4),
            new Tpl("Prometheus", "CPU usage above 90%% on %s nodes for 5 minutes", 2),
            new Tpl("Prometheus", "%s is down: no heartbeat from all instances", 1),
            new Tpl("Prometheus", "High request latency p99 above 2s on %s", 3),
            new Tpl("Prometheus", "Memory usage at 85%% on %s pod", 4),
            new Tpl("Grafana", "Transaction throughput of %s dropped by 60%%", 2),
            new Tpl("Grafana", "Disk usage 92%% on %s storage volume", 3),
            new Tpl("Grafana", "Error budget burn rate high for %s", 3),
            new Tpl("Grafana", "Dashboard threshold: connection pool exhausted for %s", 1),
            new Tpl("AppDynamics", "Business transaction slow: %s response time 4.2s", 2),
            new Tpl("AppDynamics", "JVM heap exhausted, frequent GC pauses on %s", 2),
            new Tpl("AppDynamics", "Health rule violation: %s node unavailable", 1),
            new Tpl("AppDynamics", "Database call time increased 3x for %s", 3)
    );

    public boolean isStreamEnabled() { return streamEnabled; }
    public boolean isAutoForward() { return autoForward; }
    public void setStreamEnabled(boolean v) { streamEnabled = v; }
    public void setAutoForward(boolean v) { autoForward = v; }

    @Scheduled(fixedRate = 1000)
    public void tick() {
        if (!streamEnabled) return;
        long now = System.currentTimeMillis();
        if (now < nextAt) return;
        nextAt = now + 5000 + rnd.nextInt(5001);
        generate();
    }

    public MonitoringAlert generate() {
        List<String> names = new ArrayList<>();
        for (ServiceNode s : services.findAll()) names.add(s.getName());
        if (names.isEmpty()) names.addAll(List.of("Core Banking", "UPI", "Mobile Banking"));
        Tpl t = TEMPLATES.get(rnd.nextInt(TEMPLATES.size()));
        MonitoringAlert a = new MonitoringAlert();
        a.setSource(t.source());
        a.setService(names.get(rnd.nextInt(names.size())));
        a.setSeverity(t.severity());
        a.setDescription(String.format(t.text(), a.getService()));
        a = alerts.save(a);
        a.setAlertCode("ALT-" + (5000 + a.getId()));
        a = alerts.save(a);
        notifier.publish("/topic/alerts", map(a));
        if (autoForward) return forward(a.getId());
        return a;
    }

    public synchronized MonitoringAlert forward(Long id) {
        MonitoringAlert a = alerts.findById(id).orElseThrow(() -> new IllegalArgumentException("Unknown alert"));
        if (a.isForwarded()) return a;
        Incident inc = incidentService.createFromAlert(a);
        a.setForwarded(true);
        a.setIncidentId(inc.getId());
        a = alerts.save(a);
        notifier.publish("/topic/alerts", map(a));
        return a;
    }

    public List<Map<String, Object>> latest() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (MonitoringAlert a : alerts.findTop50ByOrderByIdDesc()) out.add(map(a));
        return out;
    }

    public static Map<String, Object> map(MonitoringAlert a) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", a.getId());
        m.put("alertId", a.getAlertCode());
        m.put("source", a.getSource());
        m.put("service", a.getService());
        m.put("severity", a.getSeverity());
        m.put("description", a.getDescription());
        m.put("timestamp", a.getTimestamp().toString());
        m.put("forwarded", a.isForwarded());
        m.put("incidentCode", a.getIncidentId() == null ? null : SmartDeskEngine.codeFor(a.getIncidentId()));
        return m;
    }
}
