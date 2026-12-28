package com.smartdesk.service;

import com.smartdesk.model.AlgorithmLog;
import com.smartdesk.model.IncidentHistory;
import com.smartdesk.repo.AlgorithmLogRepository;
import com.smartdesk.repo.IncidentHistoryRepository;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * The audit trail: per-ticket history ("what happened to this ticket") and the algorithm log ("what did the heap /
 * greedy / queue just do"). Written DIRECTLY by the code that takes the decision, not through the event bus: an audit
 * record must never be lost because some subscriber failed.
 */
@Service
public class AuditService {
    private final IncidentHistoryRepository history;
    private final AlgorithmLogRepository algoLogs;
    private final Notifier notifier;

    public AuditService(IncidentHistoryRepository history, AlgorithmLogRepository algoLogs, Notifier notifier) {
        this.history = history;
        this.algoLogs = algoLogs;
        this.notifier = notifier;
    }

    public void history(Long incidentId, String type, String message, String actor) {
        IncidentHistory h = new IncidentHistory();
        h.setIncidentId(incidentId);
        h.setType(type);
        h.setMessage(message != null && message.length() > 1900 ? message.substring(0, 1900) : message);
        h.setActor(actor);
        history.save(h);
    }

    public void algo(String algorithm, String action, String detail) {
        AlgorithmLog l = new AlgorithmLog();
        l.setAlgorithm(algorithm);
        l.setAction(action);
        l.setDetail(detail.length() > 1900 ? detail.substring(0, 1900) : detail);
        l = algoLogs.save(l);
        notifier.publish("/topic/algo", Map.of("id", l.getId(), "algorithm", algorithm, "action", action, "detail", l.getDetail(), "createdAt", l.getCreatedAt().toString()));
    }
}
