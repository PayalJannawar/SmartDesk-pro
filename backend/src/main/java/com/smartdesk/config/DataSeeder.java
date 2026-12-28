package com.smartdesk.config;

import com.smartdesk.model.*;
import com.smartdesk.repo.*;
import com.smartdesk.service.IncidentService;
import com.smartdesk.service.KnowledgeService;
import com.smartdesk.service.RuleService;
import com.smartdesk.service.SmartDeskEngine;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * Fills an empty database with a realistic banking demo: users, engineers, the service dependency graph,
 * SLA rules, knowledge base, closed historical tickets (for LCS + reports) and a few live tickets.
 * On every start-up it then rebuilds the in-memory heap / priority queues from the database.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class DataSeeder implements CommandLineRunner {
    private final UserRepository users;
    private final CustomerRepository customers;
    private final EngineerRepository engineers;
    private final ServiceNodeRepository serviceNodes;
    private final ServiceDependencyRepository deps;
    private final SlaRuleRepository slaRules;
    private final KnowledgeArticleRepository kb;
    private final PasswordEncoder encoder;
    private final IncidentService incidentService;
    private final KnowledgeService knowledge;
    private final SmartDeskEngine engine;
    private final RuleService ruleService;

    @Value("${smartdesk.seed-live-tickets:5}")
    private int liveTickets;

    @Override
    public void run(String... args) {
        boolean fresh = users.count() == 0;
        if (fresh) {
            seedSla();
            seedServices();
            seedUsers();
            seedKnowledge();
            incidentService.seedHistory(28);
        }
        knowledge.reindex();
        ruleService.seedDefaultsIfEmpty();
        engine.rebuild();
        if (fresh && liveTickets > 0) incidentService.seedDemo(liveTickets);
        log.info("SmartDesk Pro ready. Logins: admin/admin123  agent/agent123  rahul/rahul123  customer/customer123");
    }

    private void seedSla() {
        int[][] r = {{1, 30}, {2, 60}, {3, 240}, {4, 480}};
        for (int[] x : r) { SlaRule s = new SlaRule(); s.setSeverity(x[0]); s.setTargetMinutes(x[1]); slaRules.save(s); }
    }

    private void seedServices() {
        String[][] svc = {{"Customer Database", "DATA"}, {"Core Banking", "CORE"}, {"Network", "INFRA"}, {"Fraud Monitoring", "SECURITY"},
                {"Payment Gateway", "CHANNEL"}, {"UPI", "CHANNEL"}, {"Card Management", "CHANNEL"}, {"Loan Management", "CHANNEL"},
                {"ATM Switch", "CHANNEL"}, {"Internet Banking", "DIGITAL"}, {"Mobile Banking", "DIGITAL"}, {"Notification Service", "SUPPORT"}};
        for (String[] s : svc) { ServiceNode n = new ServiceNode(); n.setName(s[0]); n.setTier(s[1]); serviceNodes.save(n); }
        // upstream -> dependent (if the upstream fails, the dependent is impacted)
        String[][] d = {{"Customer Database", "Core Banking"}, {"Core Banking", "UPI"}, {"UPI", "Mobile Banking"},
                {"Core Banking", "Payment Gateway"}, {"Payment Gateway", "UPI"}, {"Core Banking", "Internet Banking"},
                {"Core Banking", "Card Management"}, {"Core Banking", "Loan Management"}, {"Core Banking", "ATM Switch"},
                {"Network", "ATM Switch"}, {"Network", "Internet Banking"}, {"Network", "Payment Gateway"},
                {"Fraud Monitoring", "Card Management"}, {"Fraud Monitoring", "UPI"}, {"Notification Service", "Mobile Banking"}};
        for (String[] x : d) { ServiceDependency sd = new ServiceDependency(); sd.setUpstream(x[0]); sd.setDependent(x[1]); deps.save(sd); }
    }

    private User user(String username, String password, String name, Role role) {
        User u = new User();
        u.setUsername(username);
        u.setPasswordHash(encoder.encode(password));
        u.setFullName(name);
        u.setEmail(username + "@smartbank.example");
        u.setRole(role);
        return users.save(u);
    }

    private void seedUsers() {
        user("admin", "admin123", "Admin User", Role.ADMIN);
        user("agent", "agent123", "Asha Support", Role.SUPPORT_AGENT);
        user("agent2", "agent123", "Kiran Support", Role.SUPPORT_AGENT);

        Object[][] eng = {
                {"rahul", "Rahul", "PAYMENTS,DATABASE", 4, 5, false},
                {"priya", "Priya", "CORE_BANKING,DATABASE,PAYMENTS", 9, 5, true},
                {"amit", "Amit", "NETWORK,INFRA", 5, 5, false},
                {"sneha", "Sneha", "APPLICATION,SECURITY", 3, 4, false},
                {"vikram", "Vikram", "SECURITY,NETWORK,CORE_BANKING,INFRA", 12, 5, true},
                {"neha", "Neha", "APPLICATION,PAYMENTS", 2, 4, false}};
        for (Object[] x : eng) {
            User u = user((String) x[0], x[0] + "123", (String) x[1], Role.ENGINEER);
            Engineer e = new Engineer();
            e.setUserId(u.getId());
            e.setName(u.getFullName());
            e.setSkills((String) x[2]);
            e.setExperienceYears((Integer) x[3]);
            e.setMaxCapacity((Integer) x[4]);
            e.setSenior((Boolean) x[5]);
            e.setShiftMinutesLeft(240 + 30 * (int) (e.getExperienceYears() % 5));
            engineers.save(e);
        }

        String[][] cust = {{"customer", "Anita Sharma", "AC100231", "Mumbai Main"}, {"ravi", "Ravi Verma", "AC100232", "Pune Camp"},
                {"meera", "Meera Iyer", "AC100233", "Chennai T Nagar"}, {"john", "John D'Souza", "AC100234", "Delhi CP"}};
        int ph = 9800010;
        for (String[] x : cust) {
            User u = user(x[0], x[0] + "123", x[1], Role.CUSTOMER);
            Customer c = new Customer();
            c.setUserId(u.getId());
            c.setName(x[1]);
            c.setAccountNo(x[2]);
            c.setBranch(x[3]);
            c.setEmail(u.getEmail());
            c.setPhone("+91 " + (ph++) + "00");
            customers.save(c);
        }
    }

    private void article(String title, String category, String tags, String content) {
        KnowledgeArticle a = new KnowledgeArticle();
        a.setTitle(title);
        a.setCategory(category);
        a.setTags(tags);
        a.setContent(content);
        kb.save(a);
    }

    private void seedKnowledge() {
        article("UPI Timeout", "Payments", "upi timeout npci", "1. Check NPCI switch heartbeat.\n2. Verify PSP gateway thread pool and connection count.\n3. Raise the timeout threshold temporarily and drain the pending queue.\n4. Run reconciliation for transactions in PENDING state.");
        article("UPI Failure", "Payments", "upi failure decline", "1. Pull the response-code histogram (U30, U16, ...).\n2. Compare with NPCI status page.\n3. If our side: fail over to the secondary UPI switch.");
        article("UPI Gateway", "Payments", "upi gateway", "Restart the gateway pods one at a time, watch the TPS dashboard, and confirm the health endpoint returns UP before the next pod.");
        article("UPI NPCI Issue", "Payments", "upi npci", "When NPCI is degraded, enable the customer banner, switch collect requests to deferred mode and open a bridge call with NPCI.");
        article("Core Banking Down", "Core Banking", "cbs finacle outage", "Declare Sev-1. Check DB listener, application server heap, EOD batch lock. Fail over to the DR site if recovery is above 15 minutes.");
        article("Core Banking EOD Batch Stuck", "Core Banking", "eod batch ledger", "Identify the blocking job from the batch scheduler, kill the dependent session, resume from the last checkpoint.");
        article("Database Deadlock", "Database", "oracle deadlock sql", "Capture the deadlock graph, identify the victim session, add the missing index or reorder updates, then tune the isolation level.");
        article("Database Replication Lag", "Database", "postgres replication lag", "Check WAL sender status and network throughput, pause long running reports on the replica, and increase wal_keep_size if the replica falls behind.");
        article("ATM Cash Dispenser Fault", "Infrastructure", "atm cash dispenser", "Remote reset of the dispenser module; if the error persists dispatch the field engineer and put the ATM out of service.");
        article("ATM Switch Connectivity Loss", "Infrastructure", "atm switch network", "Check the leased line and the HSM connection, then restart the ATM switch listener.");
        article("Mobile App Crash On Login", "Application", "mobile android ios crash", "Roll back the latest release in the app store console, collect crash logs from the APM tool and verify the API contract.");
        article("Internet Banking Login Failure", "Application", "internet banking login portal", "Check the identity provider, session store and WAF rules; clear the stuck session cache.");
        article("VPN Tunnel Down", "Network", "vpn tunnel branch wan", "Verify IKE phase 1/2 status on both firewalls, check the ISP link and fail over to the backup MPLS path.");
        article("High Latency On WAN Link", "Network", "wan latency packet loss", "Run mtr to the branch gateway, check QoS policies and interface errors, and open a ticket with the ISP.");
        article("Phishing Email Response", "Security", "phishing malware email", "Quarantine the mail, block the sender domain, reset affected credentials and brief the staff.");
        article("Unauthorized Access Attempts", "Security", "fraud unauthorized breach", "Lock the targeted accounts, block the source IPs on the firewall and preserve logs for forensics.");
        article("OTP SMS Delay", "Application", "otp sms gateway", "Check the SMS provider queue depth and DLR reports; switch to the secondary SMS route.");
        article("NEFT Batch Failure", "Payments", "neft batch rtgs imps", "Re-run the outward batch after clearing the failed message, verify RBI file format and reconcile.");
        article("Credit Card Block Not Processed", "Payments", "card block credit debit", "Force a hotlist update on the card management system and confirm with the switch.");
        article("Loan EMI Posted Twice", "Application", "loan emi posting", "Reverse the duplicate posting with a maker-checker entry and notify the customer.");
    }
}
