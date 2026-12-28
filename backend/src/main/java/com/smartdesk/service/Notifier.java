package com.smartdesk.service;

import com.smartdesk.model.Notification;
import com.smartdesk.model.Role;
import com.smartdesk.repo.CustomerRepository;
import com.smartdesk.repo.EngineerRepository;
import com.smartdesk.repo.NotificationRepository;
import com.smartdesk.repo.UserRepository;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;

/** Persists notifications and pushes them (and generic events) over STOMP. Payloads are plain maps with ISO strings. */
@Service
@RequiredArgsConstructor
public class Notifier {
    private final NotificationRepository repo;
    private final UserRepository users;
    private final EngineerRepository engineers;
    private final CustomerRepository customers;
    private final SimpMessagingTemplate ws;

    public void toUser(Long userId, String type, String message, Long incidentId) {
        if (userId == null) return;
        Notification n = new Notification();
        n.setUserId(userId);
        n.setType(type);
        n.setMessage(message);
        n.setIncidentId(incidentId);
        n = repo.save(n);
        ws.convertAndSend("/topic/notifications/" + userId, map(n));
    }

    public void toRole(Role role, String type, String message, Long incidentId) {
        users.findByRole(role).forEach(u -> toUser(u.getId(), type, message, incidentId));
    }

    public void toEngineer(Long engineerId, String type, String message, Long incidentId) {
        if (engineerId == null) return;
        engineers.findById(engineerId).ifPresent(e -> toUser(e.getUserId(), type, message, incidentId));
    }

    public void toCustomer(Long customerId, String type, String message, Long incidentId) {
        if (customerId == null) return;
        customers.findById(customerId).ifPresent(c -> toUser(c.getUserId(), type, message, incidentId));
    }

    public void publish(String topic, Object payload) {
        ws.convertAndSend(topic, payload);
    }

    public static Map<String, Object> map(Notification n) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", n.getId());
        m.put("type", n.getType());
        m.put("message", n.getMessage());
        m.put("incidentId", n.getIncidentId());
        m.put("seen", n.isSeen());
        m.put("createdAt", n.getCreatedAt().toString());
        return m;
    }
}
