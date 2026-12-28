package com.smartdesk.web;

import com.smartdesk.dsa.RuleBasedPredictor;
import com.smartdesk.model.*;
import com.smartdesk.repo.*;
import com.smartdesk.service.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

/** Endpoints shared by several roles: incidents, prediction, chat, notifications, knowledge search. */
@RestController
@RequiredArgsConstructor
public class IncidentController {
    private final IncidentService incidents;
    private final IncidentRepository incidentRepo;
    private final ChatMessageRepository chats;
    private final AttachmentRepository attachments;
    private final CustomerRepository customers;
    private final NotificationRepository notifications;
    private final KnowledgeService knowledge;
    private final FileStorage files;
    private final SimpMessagingTemplate ws;

    public record PredictRequest(String title, String description) {}
    public record NoteRequest(String text) {}

    // ---------------- incidents ----------------
    @GetMapping("/api/incidents")
    public List<Incident> list(@AuthenticationPrincipal User me) { return incidents.listFor(me); }

    @GetMapping("/api/incidents/{id}")
    public Map<String, Object> detail(@PathVariable Long id, @AuthenticationPrincipal User me) { return incidents.detail(id, me); }

    @PostMapping("/api/incidents/{id}/notes")
    public Map<String, Object> note(@PathVariable Long id, @RequestBody NoteRequest r, @AuthenticationPrincipal User me) {
        if (me.getRole() == Role.CUSTOMER) throw new AccessDeniedException("Customers cannot add internal notes");
        if (r.text() == null || r.text().isBlank()) throw new IllegalArgumentException("Note is empty");
        incidents.addNote(id, r.text().trim(), me);
        return Map.of("ok", true);
    }

    /** LCS similar-incident finder (staff only). */
    @GetMapping("/api/incidents/{id}/similar")
    public List<Map<String, Object>> similar(@PathVariable Long id, @AuthenticationPrincipal User me) {
        if (me.getRole() == Role.CUSTOMER) throw new AccessDeniedException("Staff only");
        return incidents.similar(id, 5);
    }

    // ---------------- prediction (customer + agent) ----------------
    /** Category, service, application, location, severity, SLA, team. NOTE: never returns a priority. */
    @PostMapping("/api/predict")
    public RuleBasedPredictor.Prediction predict(@RequestBody PredictRequest r) {
        return RuleBasedPredictor.predict((r.title() == null ? "" : r.title()) + " " + (r.description() == null ? "" : r.description()));
    }

    // ---------------- customer portal ----------------
    @PostMapping(value = "/api/customer/incidents", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Incident createFromCustomer(@RequestParam String title, @RequestParam String description,
                                       @RequestParam(required = false) MultipartFile file, @AuthenticationPrincipal User me) {
        if (title.isBlank() || description.isBlank()) throw new IllegalArgumentException("Title and description are required");
        Incident i = incidents.createFromCustomer(me, title, description, file);
        i.setPriorityScore(0);   // priority belongs to the heap, never the customer
        return i;
    }

    // ---------------- chat (customer <-> support agent) ----------------
    private Incident chatAccess(Long id, User me) {
        if (me.getRole() == Role.ENGINEER) throw new AccessDeniedException("Chat is between customer and support agent");
        return incidents.requireAccess(id, me);
    }

    private static boolean closed(Incident i) { return i.getStatus() == IncidentStatus.RESOLVED || i.getStatus() == IncidentStatus.CLOSED; }

    @GetMapping("/api/chat/{incidentId}")
    public Map<String, Object> chat(@PathVariable Long incidentId, @AuthenticationPrincipal User me) {
        Incident i = chatAccess(incidentId, me);
        List<Map<String, Object>> msgs = new ArrayList<>();
        for (ChatMessage m : chats.findByIncidentIdOrderByIdAsc(incidentId)) msgs.add(chatMap(m));
        return Map.of("closed", closed(i), "code", i.getCode(), "title", i.getTitle(), "messages", msgs);
    }

    @PostMapping(value = "/api/chat/{incidentId}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String, Object> send(@PathVariable Long incidentId, @RequestParam(required = false, defaultValue = "") String message,
                                    @RequestParam(required = false) MultipartFile file, @AuthenticationPrincipal User me) {
        Incident i = chatAccess(incidentId, me);
        if (closed(i)) throw new IllegalStateException("This conversation is closed because the ticket is " + i.getStatus());
        boolean hasFile = file != null && !file.isEmpty();
        if (message.isBlank() && !hasFile) throw new IllegalArgumentException("Empty message");
        ChatMessage m = new ChatMessage();
        m.setIncidentId(incidentId);
        m.setSenderId(me.getId());
        m.setSenderName(me.getFullName());
        m.setSenderRole(me.getRole().name());
        m.setMessage(message.trim());
        if (hasFile) m.setAttachmentId(files.store(file, incidentId, me.getId()).getId());
        m = chats.save(m);
        Map<String, Object> out = chatMap(m);
        ws.convertAndSend("/topic/chat/" + incidentId, out);
        return out;
    }

    private Map<String, Object> chatMap(ChatMessage m) {
        Map<String, Object> o = new LinkedHashMap<>();
        o.put("id", m.getId());
        o.put("senderName", m.getSenderName());
        o.put("senderRole", m.getSenderRole());
        o.put("message", m.getMessage());
        o.put("createdAt", m.getCreatedAt().toString());
        if (m.getAttachmentId() != null) {
            attachments.findById(m.getAttachmentId()).ifPresent(a -> {
                o.put("attachmentName", a.getFileName());
                o.put("attachmentUrl", "/api/files/" + a.getStoredName());
                o.put("attachmentType", a.getContentType());
            });
        }
        return o;
    }

    // ---------------- notifications ----------------
    @GetMapping("/api/notifications")
    public Map<String, Object> notifications(@AuthenticationPrincipal User me) {
        List<Map<String, Object>> items = new ArrayList<>();
        for (Notification n : notifications.findTop50ByUserIdOrderByIdDesc(me.getId())) items.add(Notifier.map(n));
        return Map.of("unread", notifications.countByUserIdAndSeenFalse(me.getId()), "items", items);
    }

    @PostMapping("/api/notifications/read")
    public Map<String, Object> markRead(@AuthenticationPrincipal User me) {
        List<Notification> l = notifications.findByUserIdAndSeenFalse(me.getId());
        l.forEach(n -> n.setSeen(true));
        notifications.saveAll(l);
        return Map.of("ok", true);
    }

    // ---------------- knowledge base (read: any logged-in user, TRIE search) ----------------
    @GetMapping("/api/knowledge")
    public List<KnowledgeArticle> knowledge(@RequestParam(required = false) String q) { return knowledge.search(q); }
}
