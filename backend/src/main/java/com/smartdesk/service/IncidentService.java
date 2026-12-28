package com.smartdesk.service;

import com.smartdesk.dsa.LcsMatcher;
import com.smartdesk.dsa.RuleBasedPredictor;
import com.smartdesk.dsa.RuleBasedPredictor.Prediction;
import com.smartdesk.model.*;
import com.smartdesk.repo.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

@Service
@RequiredArgsConstructor
public class IncidentService {
    private final IncidentRepository incidents;
    private final CustomerRepository customers;
    private final EngineerRepository engineers;
    private final IncidentHistoryRepository history;
    private final AttachmentRepository attachments;
    private final FileStorage files;
    private final SmartDeskEngine engine;
    private final EngineQueries queries;

    public record AgentTicketRequest(String title, String description, Long customerId, String category, String service,
                                     String application, String location, Integer severity, String team, Integer slaTargetMin) {}

    // ---------- creation ------------------------------------------------------------------

    /** Customer enters ONLY title, description and an optional attachment. Everything else is predicted. */
    public Incident createFromCustomer(User u, String title, String description, MultipartFile file) {
        Customer c = customers.findByUserId(u.getId()).orElseThrow(() -> new IllegalStateException("No customer profile for this user"));
        Prediction p = RuleBasedPredictor.predict(title + " " + description);
        Incident i = base(title, description, p, "CUSTOMER");
        i.setCustomerId(c.getId());
        i.setCustomerName(c.getName());
        i.setCreatedById(u.getId());
        Incident saved = engine.submit(i, c.getName());
        if (file != null && !file.isEmpty()) files.store(file, saved.getId(), u.getId());
        return saved;
    }

    /** Agent can accept the prediction or edit any field before submitting. */
    public Incident createByAgent(User agent, AgentTicketRequest r) {
        String text = (r.title() == null ? "" : r.title()) + " " + (r.description() == null ? "" : r.description());
        Prediction p = RuleBasedPredictor.predict(text);
        Incident i = base(r.title(), r.description(), p, "AGENT");
        if (notBlank(r.category())) i.setCategory(r.category());
        if (notBlank(r.service())) i.setService(r.service());
        if (notBlank(r.application())) i.setApplication(r.application());
        if (notBlank(r.location())) i.setLocation(r.location());
        if (notBlank(r.team())) i.setTeam(r.team());
        if (r.severity() != null && r.severity() >= 1 && r.severity() <= 4) {
            i.setSeverity(r.severity());
            i.setSlaTargetMin(engine.slaTarget(r.severity()));
        }
        if (r.slaTargetMin() != null && r.slaTargetMin() > 0) i.setSlaTargetMin(r.slaTargetMin());
        i.setEstMinutes(RuleBasedPredictor.estimate(i.getSeverity(), i.getTeam()));
        if (r.customerId() != null) {
            customers.findById(r.customerId()).ifPresent(c -> {
                i.setCustomerId(c.getId());
                i.setCustomerName(c.getName());
            });
        }
        i.setCreatedById(agent.getId());
        return engine.submit(i, agent.getFullName());
    }

    public Incident createFromAlert(MonitoringAlert a) {
        Prediction p = RuleBasedPredictor.forService(a.getService(), a.getSeverity());
        Incident i = base("[" + a.getSource() + "] " + a.getService() + ": " + shorten(a.getDescription(), 70),
                a.getDescription() + " (monitoring alert " + a.getAlertCode() + " from " + a.getSource() + ")", p, "MONITORING");
        i.setAlertId(a.getId());
        return engine.submit(i, a.getSource());
    }

    private static final String[][] DEMO = {
            {"UPI timeout on payment gateway", "UPI payments are failing with timeout errors for customers across branches"},
            {"UPI transaction failure NPCI", "UPI transactions failed with NPCI error during peak hours, collect requests declined"},
            {"Core banking system down", "Core banking finacle is down for all customers in all branches, complete outage"},
            {"Database deadlock on customer tables", "Oracle database deadlock detected on account tables causing very slow queries"},
            {"ATM cash dispenser not working", "ATM in Pune branch is not dispensing cash, dispenser jammed"},
            {"Mobile banking app crash on login", "Android mobile app crashes immediately on login after the latest update"},
            {"Internet banking login failure", "Some users unable to login to internet banking portal, intermittent error"},
            {"VPN tunnel down to Chennai branch", "Network VPN link down between head office and Chennai branch, branch offline"},
            {"Phishing email reported", "Suspicious phishing email with malware attachment targeting staff in Delhi"},
            {"OTP SMS delayed", "Customers receive OTP sms with delay, sms gateway slow"},
            {"NEFT batch failed", "NEFT outward batch failed, fund transfer pending for customers"},
            {"Credit card block not processed", "Credit card block request not processed, card still active"},
            {"Loan EMI posted twice", "Loan EMI deducted twice from customer account, posting error in loan system"},
            {"High latency on WAN link Hyderabad", "High latency and packet loss on network WAN link to Hyderabad branch"},
            {"Statement email query", "How to update my statement email address, customer enquiry"},
            {"Database replication lag", "Postgres replication lag high on reporting database, delayed data"}
    };

    public List<Incident> seedDemo(int n) {
        Random rnd = new Random();
        List<Customer> cs = customers.findAll();
        List<Incident> out = new ArrayList<>();
        for (int k = 0; k < n; k++) {
            String[] s = DEMO[rnd.nextInt(DEMO.length)];
            Prediction p = RuleBasedPredictor.predict(s[0] + " " + s[1]);
            Incident i = base(s[0], s[1], p, "CUSTOMER");
            if (!cs.isEmpty()) {
                Customer c = cs.get(rnd.nextInt(cs.size()));
                i.setCustomerId(c.getId());
                i.setCustomerName(c.getName());
            }
            out.add(engine.submit(i, "demo-generator"));
        }
        return out;
    }


    /** Past, already-closed tickets so that LCS similarity, reports and charts have data on the very first start. */
    public void seedHistory(int n) {
        Random rnd = new Random(42);
        List<Customer> cs = customers.findAll();
        List<Engineer> es = engineers.findAll();
        for (int k = 0; k < n; k++) {
            String[] s = DEMO[k % DEMO.length];
            Prediction p = RuleBasedPredictor.predict(s[0] + " " + s[1]);
            Incident i = base(s[0], s[1], p, k % 5 == 0 ? "MONITORING" : "CUSTOMER");
            long daysAgo = rnd.nextInt(26);
            java.time.Instant created = java.time.Instant.now().minus(daysAgo, java.time.temporal.ChronoUnit.DAYS)
                    .minus(rnd.nextInt(600), java.time.temporal.ChronoUnit.MINUTES);
            double res = i.getSlaTargetMin() * (0.35 + rnd.nextDouble() * 0.95);   // some meet SLA, some breach
            i.setCreatedAt(created);
            i.setStartedAt(created.plusSeconds(60));
            i.setResolvedAt(created.plusSeconds(3600));
            i.setClosedAt(created.plusSeconds(7200));
            i.setResolutionMin(Math.round(res * 10) / 10.0);
            i.setSlaBreached(res > i.getSlaTargetMin());
            i.setStatus(IncidentStatus.CLOSED);
            if (!cs.isEmpty()) { Customer c = cs.get(rnd.nextInt(cs.size())); i.setCustomerId(c.getId()); i.setCustomerName(c.getName()); }
            final String team = i.getTeam();
            Engineer eng = es.stream().filter(e -> e.getSkills() != null && e.getSkills().contains(team)).findFirst()
                    .orElse(es.isEmpty() ? null : es.get(rnd.nextInt(es.size())));
            if (eng != null) { i.setAssignedEngineerId(eng.getId()); i.setAssignedEngineerName(eng.getName()); }
            i = incidents.save(i);
            i.setCode(SmartDeskEngine.codeFor(i.getId()));
            incidents.save(i);
        }
    }

    private Incident base(String title, String description, Prediction p, String source) {
        Incident i = new Incident();
        i.setTitle(title == null ? "" : title.trim());
        i.setDescription(description == null ? "" : description.trim());
        i.setSource(source);
        i.setCategory(p.category());
        i.setService(p.service());
        i.setApplication(p.application());
        i.setLocation(p.location());
        i.setSeverity(p.severity());
        i.setTeam(p.team());
        i.setSlaTargetMin(engine.slaTarget(p.severity()));
        i.setEstMinutes(p.estMinutes());
        i.setTicketType("MONITORING".equals(source) || p.severity() <= 2 ? "Incident" : "Question");
        i.setTags((p.team() + " " + p.service().replace(' ', '_') + " " + String.valueOf(source)).toLowerCase());
        return i;
    }

    // ---------- queries -------------------------------------------------------------------

    public List<Incident> listFor(User me) {
        List<Incident> l = switch (me.getRole()) {
            case CUSTOMER -> customers.findByUserId(me.getId()).map(c -> incidents.findByCustomerIdOrderByIdDesc(c.getId())).orElse(List.of());
            case ENGINEER -> engineers.findByUserId(me.getId()).map(e -> incidents.findByAssignedEngineerIdOrderByIdDesc(e.getId())).orElse(List.of());
            default -> incidents.findTop300ByOrderByIdDesc();
        };
        l.forEach(i -> { sanitize(i, me); queries.decorate(i); });
        return l;
    }

    /** Throws 403 unless the user may see this incident. */
    public Incident requireAccess(Long id, User me) {
        Incident i = incidents.findById(id).orElseThrow(() -> new IllegalArgumentException("Unknown incident " + id));
        if (me.getRole() == Role.CUSTOMER) {
            Long cid = customers.findByUserId(me.getId()).map(Customer::getId).orElse(-1L);
            if (!cid.equals(i.getCustomerId())) throw new AccessDeniedException("Not your ticket");
        }
        return i;
    }

    public Map<String, Object> detail(Long id, User me) {
        Incident i = requireAccess(id, me);
        List<IncidentHistory> h = history.findByIncidentIdOrderByIdAsc(id);
        if (me.getRole() == Role.CUSTOMER) {
            List<IncidentHistory> visible = new ArrayList<>();
            for (IncidentHistory x : h) {
                if (Set.of("CREATED", "STARTED", "RESOLVED", "CLOSED", "ASSIGNED").contains(x.getType())) {
                    if (x.getType().equals("ASSIGNED")) x.setMessage("An engineer has been assigned to your ticket");
                    if (x.getType().equals("CREATED")) x.setMessage("Your ticket was created");
                    if (x.getType().equals("RESOLVED")) x.setMessage("Your ticket was resolved");
                    visible.add(x);
                }
            }
            h = visible;
        }
        sanitize(i, me);
        queries.decorate(i);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("incident", i);
        m.put("history", h);
        m.put("attachments", attachments.findByIncidentId(id));
        return m;
    }

    /** Priority is an internal concept (heap) - customers never see it. */
    private void sanitize(Incident i, User me) {
        if (me.getRole() == Role.CUSTOMER) i.setPriorityScore(0);
    }

    public void addNote(Long id, String text, User actor) {
        incidents.findById(id).orElseThrow(() -> new IllegalArgumentException("Unknown incident"));
        IncidentHistory h = new IncidentHistory();
        h.setIncidentId(id);
        h.setType("NOTE");
        h.setMessage(text);
        h.setActor(actor.getFullName());
        history.save(h);
    }

    /** LCS-based similar incident finder. */
    public List<Map<String, Object>> similar(Long id, int k) {
        Incident cur = incidents.findById(id).orElseThrow(() -> new IllegalArgumentException("Unknown incident"));
        Map<Long, String> corpus = new LinkedHashMap<>();
        Map<Long, Incident> byId = new HashMap<>();
        for (Incident o : incidents.findAll()) {
            if (o.getId().equals(id)) continue;
            corpus.put(o.getId(), text(o));
            byId.put(o.getId(), o);
        }
        List<Map<String, Object>> out = new ArrayList<>();
        for (LcsMatcher.Match m : LcsMatcher.topMatches(text(cur), corpus, k, 0.3)) {
            Incident o = byId.get(m.id());
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("id", o.getId());
            r.put("code", o.getCode());
            r.put("title", o.getTitle());
            r.put("service", o.getService());
            r.put("status", o.getStatus());
            r.put("score", m.score());
            r.put("commonWords", m.commonWords());
            out.add(r);
        }
        return out;
    }

    public static String text(Incident i) {
        String d = i.getDescription() == null ? "" : i.getDescription();
        return shorten(i.getTitle() + " " + d, 220);
    }

    private static boolean notBlank(String s) { return s != null && !s.isBlank(); }

    static String shorten(String s, int n) { return s == null ? "" : s.length() <= n ? s : s.substring(0, n - 3) + "..."; }
}
