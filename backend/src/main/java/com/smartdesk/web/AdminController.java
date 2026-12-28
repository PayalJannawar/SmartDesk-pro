package com.smartdesk.web;

import com.smartdesk.model.*;
import com.smartdesk.repo.*;
import com.smartdesk.service.*;
import java.io.IOException;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;

/** Admin portal: all incidents, workloads, analytics, users, knowledge base, reports, demo controls. */
@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class AdminController {
    private final IncidentService incidents;
    private final IncidentRepository incidentRepo;
    private final SmartDeskEngine engine;
    private final EngineQueries queries;
    private final ReportService reports;
    private final UserRepository users;
    private final EngineerRepository engineers;
    private final CustomerRepository customers;
    private final KnowledgeService knowledge;
    private final PasswordEncoder encoder;

    public record UserRequest(String username, String password, String fullName, String email, Role role, Boolean active,
                              String skills, Integer experienceYears, Boolean senior, Integer maxCapacity, Boolean available,
                              Integer shiftMinutesLeft, String branch, String phone) {}

    // ---------------- incidents / workloads ----------------
    @GetMapping("/incidents")
    public List<Incident> all(@AuthenticationPrincipal User me) { return incidents.listFor(me); }

    /** Self-check for the demo: empty list = no ticket sits in two queues at once. */
    @GetMapping("/consistency")
    public Map<String, Object> consistency() {
        List<String> problems = queries.consistencyProblems();
        return Map.of("ok", problems.isEmpty(), "problems", problems);
    }

    @GetMapping("/workloads")
    public List<Map<String, Object>> workloads() { return queries.workloads(); }

    @PostMapping("/incidents/{id}/resolve")
    public Incident forceResolve(@PathVariable Long id, @AuthenticationPrincipal User me) { return engine.resolve(id, me.getFullName()); }

    // ---------------- analytics & reports ----------------
    @GetMapping("/analytics")
    public Map<String, Object> analytics(@RequestParam(defaultValue = "monthly") String period) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("report", reports.build(period));
        m.put("live", queries.openCounts());
        m.put("timeScale", engine.getTimeScale());
        return m;
    }

    @GetMapping("/reports/{period}")
    public ReportService.Report report(@PathVariable String period) { return reports.build(period); }

    @GetMapping("/reports/{period}/export")
    public ResponseEntity<byte[]> export(@PathVariable String period, @RequestParam(defaultValue = "pdf") String format) throws IOException {
        ReportService.Report r = reports.build(period);
        boolean pdf = !format.equalsIgnoreCase("xlsx");
        byte[] body = pdf ? ReportExporter.pdf(r) : ReportExporter.xlsx(r);
        String type = pdf ? "application/pdf" : "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"smartdesk-" + period + "-report." + (pdf ? "pdf" : "xlsx") + "\"")
                .contentType(MediaType.parseMediaType(type)).body(body);
    }

    // ---------------- demo controls ----------------
    @GetMapping("/settings")
    public Map<String, Object> settings() {
        return Map.of("timeScale", engine.getTimeScale(), "paused", engine.isPaused(), "autoDispatch", engine.isAutoDispatch(),
                "strategy", engine.getStrategy().id(), "strategyLabel", engine.getStrategy().label());
    }

    /** timeScale: 1 real second = N SLA seconds. paused: freeze the SLA clock. autoDispatch=false: manual step mode. */
    @PostMapping("/settings")
    public Map<String, Object> setSettings(@RequestBody Map<String, Object> body) {
        if (body.get("timeScale") instanceof Number n) engine.setTimeScale(n.doubleValue());
        if (body.get("paused") instanceof Boolean p) engine.setPaused(p);
        if (body.get("autoDispatch") instanceof Boolean a) engine.setAutoDispatch(a);
        if (body.get("strategy") instanceof String st) engine.setStrategy(st);
        return settings();
    }

    /** Manual step mode: extract-max from the global heap + greedy assignment for exactly one ticket. */
    @PostMapping("/dispatch-next")
    public Map<String, Object> dispatchNext() { return engine.dispatchOne(); }

    @PostMapping("/incidents/{id}/force-breach")
    public Incident forceBreach(@PathVariable Long id, @AuthenticationPrincipal User me) { return engine.forceBreach(id, me.getFullName()); }

    @PostMapping("/seed")
    public Map<String, Object> seed(@RequestParam(defaultValue = "5") int n) {
        List<Incident> l = incidents.seedDemo(Math.min(Math.max(n, 1), 50));
        return Map.of("created", l.size());
    }

    // ---------------- user management ----------------
    @GetMapping("/users")
    public List<Map<String, Object>> users() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (User u : users.findAll()) out.add(userView(u));
        return out;
    }

    @PostMapping("/users")
    public Map<String, Object> createUser(@RequestBody UserRequest r) {
        if (r.username() == null || r.username().isBlank() || r.password() == null || r.password().length() < 4 || r.role() == null)
            throw new IllegalArgumentException("username, role and a password of 4+ characters are required");
        if (users.existsByUsername(r.username().trim())) throw new IllegalStateException("Username already exists");
        User u = new User();
        u.setUsername(r.username().trim());
        u.setPasswordHash(encoder.encode(r.password()));
        u.setFullName(r.fullName() == null || r.fullName().isBlank() ? r.username() : r.fullName());
        u.setEmail(r.email());
        u.setRole(r.role());
        u = users.save(u);
        if (r.role() == Role.ENGINEER) {
            Engineer e = new Engineer();
            e.setUserId(u.getId());
            e.setName(u.getFullName());
            applyEngineer(e, r);
            engineers.save(e);
            engine.redispatch();
        } else if (r.role() == Role.CUSTOMER) {
            Customer c = new Customer();
            c.setUserId(u.getId());
            c.setName(u.getFullName());
            c.setEmail(r.email());
            c.setPhone(r.phone());
            c.setBranch(r.branch() == null ? "Mumbai Main" : r.branch());
            c.setAccountNo("AC" + (100000 + u.getId()));
            customers.save(c);
        }
        return userView(u);
    }

    @PutMapping("/users/{id}")
    public Map<String, Object> updateUser(@PathVariable Long id, @RequestBody UserRequest r) {
        User u = users.findById(id).orElseThrow(() -> new IllegalArgumentException("Unknown user"));
        if (r.fullName() != null && !r.fullName().isBlank()) u.setFullName(r.fullName());
        if (r.email() != null) u.setEmail(r.email());
        if (r.active() != null) u.setActive(r.active());
        if (r.password() != null && !r.password().isBlank()) u.setPasswordHash(encoder.encode(r.password()));
        users.save(u);
        if (u.getRole() == Role.ENGINEER) {
            engineers.findByUserId(u.getId()).ifPresent(e -> {
                e.setName(u.getFullName());
                applyEngineer(e, r);
                engineers.save(e);
            });
            engine.redispatch();
        }
        return userView(u);
    }

    private void applyEngineer(Engineer e, UserRequest r) {
        if (r.skills() != null) e.setSkills(r.skills());
        if (r.experienceYears() != null) e.setExperienceYears(r.experienceYears());
        if (r.senior() != null) e.setSenior(r.senior());
        if (r.maxCapacity() != null && r.maxCapacity() > 0) e.setMaxCapacity(r.maxCapacity());
        if (r.available() != null) e.setAvailable(r.available());
        if (r.shiftMinutesLeft() != null && r.shiftMinutesLeft() >= 0) e.setShiftMinutesLeft(r.shiftMinutesLeft());
    }

    private Map<String, Object> userView(User u) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", u.getId());
        m.put("username", u.getUsername());
        m.put("fullName", u.getFullName());
        m.put("email", u.getEmail());
        m.put("role", u.getRole());
        m.put("active", u.isActive());
        engineers.findByUserId(u.getId()).ifPresent(e -> {
            m.put("skills", e.getSkills());
            m.put("experienceYears", e.getExperienceYears());
            m.put("senior", e.isSenior());
            m.put("maxCapacity", e.getMaxCapacity());
            m.put("available", e.isAvailable());
            m.put("shiftMinutesLeft", e.getShiftMinutesLeft());
        });
        customers.findByUserId(u.getId()).ifPresent(c -> {
            m.put("accountNo", c.getAccountNo());
            m.put("branch", c.getBranch());
        });
        return m;
    }

    // ---------------- knowledge base management ----------------
    @PostMapping("/knowledge")
    public KnowledgeArticle saveArticle(@RequestBody KnowledgeArticle a) {
        if (a.getTitle() == null || a.getTitle().isBlank()) throw new IllegalArgumentException("Title is required");
        return knowledge.save(a);
    }

    @DeleteMapping("/knowledge/{id}")
    public Map<String, Object> deleteArticle(@PathVariable Long id) {
        knowledge.delete(id);
        return Map.of("ok", true);
    }
}
