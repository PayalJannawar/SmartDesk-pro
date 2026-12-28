package com.smartdesk.dsa;

import java.util.*;

/**
 * Rule-based NLP (keyword matching) that predicts category, service, application, location,
 * severity, suggested SLA and recommended team from free text.  NO priority is computed here -
 * priority is owned by the heap / incident-management side.
 */
public final class RuleBasedPredictor {
    private RuleBasedPredictor() {}

    public record Prediction(String category, String service, String application, String location,
                             int severity, int slaMinutes, String team, int estMinutes,
                             double confidence, List<String> matched) {}

    private record Rule(String service, String application, String category, String team, String... keywords) {}

    /** Ordered from most to least specific. */
    private static final List<Rule> RULES = List.of(
            new Rule("UPI", "UPI Switch", "Payments", "PAYMENTS", "upi", "vpa", "npci", "collect request", "qr payment"),
            new Rule("Payment Gateway", "Payment Gateway", "Payments", "PAYMENTS", "imps", "neft", "rtgs", "payment gateway", "bill pay", "fund transfer"),
            new Rule("ATM Switch", "ATM Network", "Infrastructure", "INFRA", "atm", "cash withdrawal", "cash dispenser", "card swallowed"),
            new Rule("Card Management", "Card Management System", "Payments", "PAYMENTS", "debit card", "credit card", "card block", "card pin", "chargeback"),
            new Rule("Mobile Banking", "Mobile Banking App", "Application", "APPLICATION", "mobile", "android", "ios", "app crash", "app login"),
            new Rule("Internet Banking", "Internet Banking Portal", "Application", "APPLICATION", "internet banking", "netbanking", "net banking", "web portal", "portal"),
            new Rule("Core Banking", "Finacle CBS", "Core Banking", "CORE_BANKING", "core banking", "cbs", "finacle", "ledger", "balance mismatch", "end of day", "eod batch"),
            new Rule("Customer Database", "Oracle DB Cluster", "Database", "DATABASE", "database", "db", "sql", "oracle", "postgres", "deadlock", "replication", "tablespace"),
            new Rule("Network", "WAN / Firewall", "Network", "NETWORK", "network", "vpn", "firewall", "latency", "packet loss", "router", "link down", "wan", "dns"),
            new Rule("Fraud Monitoring", "Fraud Detection Engine", "Security", "SECURITY", "phishing", "fraud", "breach", "malware", "suspicious", "unauthorized", "ransomware", "hacked"),
            new Rule("Loan Management", "Loan Origination System", "Application", "APPLICATION", "loan", "emi", "disbursement"),
            new Rule("Notification Service", "SMS / Email Gateway", "Application", "APPLICATION", "otp", "sms", "email", "notification", "alert message")
    );

    private static final String[] SEV1 = {"down", "outage", "all customers", "unavailable", "crash", "data loss", "breach", "ransomware",
            "completely", "not working for all", "complete failure", "all branches", "hacked"};
    private static final String[] SEV2 = {"timeout", "time out", "timed out", "failing", "failure", "failed", "slow", "degraded",
            "high latency", "error rate", "unable", "declined", "deadlock", "not working", "stuck"};
    private static final String[] SEV3 = {"intermittent", "delay", "delayed", "occasionally", "some users", "error", "issue", "glitch", "wrong", "mismatch"};
    private static final String[] SEV4 = {"query", "request", "how to", "enquiry", "inquiry", "cosmetic", "typo", "feature", "information", "update my", "statement"};

    private static final String[][] CITIES = {{"mumbai", "Mumbai"}, {"delhi", "Delhi"}, {"pune", "Pune"}, {"bengaluru", "Bengaluru"},
            {"bangalore", "Bengaluru"}, {"chennai", "Chennai"}, {"hyderabad", "Hyderabad"}, {"kolkata", "Kolkata"},
            {"ahmedabad", "Ahmedabad"}, {"jaipur", "Jaipur"}, {"lucknow", "Lucknow"}};

    public static Prediction predict(String text) {
        String t = " " + LcsMatcher.normalize(text) + " ";
        List<String> matched = new ArrayList<>();

        Rule best = null;
        int bestHits = 0;
        for (Rule r : RULES) {
            int hits = 0;
            for (String k : r.keywords()) if (has(t, k)) { hits++; matched.add(k); }
            if (hits > bestHits) { best = r; bestHits = hits; }
        }
        int sev = 3;
        int[] sevHits = {hits(t, SEV1, matched), hits(t, SEV2, matched), hits(t, SEV3, matched), hits(t, SEV4, matched)};
        for (int i = 0; i < 4; i++) if (sevHits[i] > 0) { sev = i + 1; break; }

        String city = "Head Office (Mumbai)";
        for (String[] c : CITIES) if (t.contains(" " + c[0] + " ")) { city = c[1]; break; }

        String service, app, cat, team;
        if (best == null) { service = "Internet Banking"; app = "Internet Banking Portal"; cat = "Application"; team = "APPLICATION"; }
        else { service = best.service(); app = best.application(); cat = best.category(); team = best.team(); }

        double conf = Math.min(0.95, 0.40 + 0.15 * bestHits + 0.05 * (sevHits[sev - 1 < 0 ? 0 : sev - 1]));
        if (best == null) conf = 0.30;
        return new Prediction(cat, service, app, city, sev, SlaEngine.targetMinutes(sev), team,
                estimate(sev, team), Math.round(conf * 100) / 100.0, new ArrayList<>(new LinkedHashSet<>(matched)));
    }

    /** Used for monitoring alerts, which already name the service. */
    public static Prediction forService(String serviceName, int severity) {
        for (Rule r : RULES)
            if (r.service().equalsIgnoreCase(serviceName))
                return new Prediction(r.category(), r.service(), r.application(), "Data Centre (Mumbai)", severity,
                        SlaEngine.targetMinutes(severity), r.team(), estimate(severity, r.team()), 0.9, List.of("monitoring"));
        // services that are not keyword rules (e.g. "Customer Database" is, "Core Banking" is) fall back here
        return new Prediction("Infrastructure", serviceName, serviceName, "Data Centre (Mumbai)", severity,
                SlaEngine.targetMinutes(severity), "INFRA", estimate(severity, "INFRA"), 0.6, List.of("monitoring"));
    }

    /** Estimated handling time in minutes - input for the shift-optimising DP. */
    public static int estimate(int severity, String team) {
        int base = switch (severity) { case 1 -> 60; case 2 -> 45; case 3 -> 30; default -> 15; };
        int extra = switch (team) { case "DATABASE", "CORE_BANKING" -> 30; case "NETWORK", "SECURITY" -> 15; default -> 0; };
        return base + extra;
    }

    private static int hits(String t, String[] kws, List<String> matched) {
        int h = 0;
        for (String k : kws) if (has(t, k)) { h++; matched.add(k); }
        return h;
    }

    private static boolean has(String padded, String kw) {
        if (kw.length() <= 4 && !kw.contains(" ")) return padded.contains(" " + kw + " ");
        return padded.contains(kw);
    }
}
