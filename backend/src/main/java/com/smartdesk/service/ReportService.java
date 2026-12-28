package com.smartdesk.service;

import com.smartdesk.model.Incident;
import com.smartdesk.repo.IncidentRepository;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** Daily / weekly / monthly reports and analytics. Resolution times are in virtual (SLA-clock) minutes. */
@Service
@RequiredArgsConstructor
public class ReportService {
    private final IncidentRepository incidents;

    public record NameCount(String name, int count) {}
    public record EngPerf(String name, int resolved, double avgResolutionMin, double slaPct) {}
    public record Trend(String label, int created, int resolved) {}
    public record Report(String period, String generatedAt, int total, int resolved, int open, int breached,
                         double avgResolutionMin, double slaCompliancePct,
                         List<NameCount> bySeverity, List<NameCount> byStatus, List<NameCount> byCategory,
                         List<NameCount> byService, List<EngPerf> engineers, List<Trend> trend) {}

    public Report build(String periodIn) {
        String period = periodIn == null ? "monthly" : periodIn.toLowerCase();
        boolean daily = period.equals("daily"), weekly = period.equals("weekly");
        Instant now = Instant.now();
        Instant since = now.minus(daily ? Duration.ofDays(1) : weekly ? Duration.ofDays(7) : Duration.ofDays(30));
        List<Incident> all = incidents.findAll();
        List<Incident> list = all.stream().filter(i -> i.getCreatedAt().isAfter(since)).collect(Collectors.toList());
        List<Incident> done = list.stream().filter(i -> i.getResolvedAt() != null).collect(Collectors.toList());

        double avg = done.stream().mapToDouble(Incident::getResolutionMin).average().orElse(0);
        long met = done.stream().filter(i -> i.getResolutionMin() <= i.getSlaTargetMin()).count();
        double sla = done.isEmpty() ? 100 : 100.0 * met / done.size();
        int open = (int) list.stream().filter(i -> i.getResolvedAt() == null).count();
        int breached = (int) list.stream().filter(Incident::isSlaBreached).count();

        List<NameCount> sev = counts(list, i -> "Sev-" + i.getSeverity());
        sev.sort(Comparator.comparing(NameCount::name));

        Map<String, List<Incident>> byEng = done.stream().filter(i -> i.getAssignedEngineerName() != null)
                .collect(Collectors.groupingBy(Incident::getAssignedEngineerName, TreeMap::new, Collectors.toList()));
        List<EngPerf> eng = new ArrayList<>();
        byEng.forEach((name, l) -> eng.add(new EngPerf(name, l.size(),
                round(l.stream().mapToDouble(Incident::getResolutionMin).average().orElse(0)),
                round(100.0 * l.stream().filter(i -> i.getResolutionMin() <= i.getSlaTargetMin()).count() / l.size()))));
        eng.sort(Comparator.comparingInt(EngPerf::resolved).reversed());

        // trend buckets
        ChronoUnit unit = daily ? ChronoUnit.HOURS : ChronoUnit.DAYS;
        int n = daily ? 24 : weekly ? 7 : 30;
        DateTimeFormatter fmt = DateTimeFormatter.ofPattern(daily ? "HH:00" : "dd MMM");
        ZonedDateTime end = now.atZone(ZoneId.systemDefault()).truncatedTo(unit);
        List<Trend> trend = new ArrayList<>();
        for (int k = n - 1; k >= 0; k--) {
            Instant s = end.minus(k, unit).toInstant(), e = end.minus(k, unit).plus(1, unit).toInstant();
            int c = (int) all.stream().filter(i -> in(i.getCreatedAt(), s, e)).count();
            int r = (int) all.stream().filter(i -> i.getResolvedAt() != null && in(i.getResolvedAt(), s, e)).count();
            trend.add(new Trend(end.minus(k, unit).format(fmt), c, r));
        }
        return new Report(period, now.toString(), list.size(), done.size(), open, breached, round(avg), round(sla),
                sev, counts(list, i -> String.valueOf(i.getStatus())), counts(list, Incident::getCategory),
                counts(list, Incident::getService), eng, trend);
    }

    private static boolean in(Instant t, Instant s, Instant e) { return !t.isBefore(s) && t.isBefore(e); }

    private static List<NameCount> counts(List<Incident> l, java.util.function.Function<Incident, String> key) {
        Map<String, Long> m = l.stream().collect(Collectors.groupingBy(i -> key.apply(i) == null ? "Unknown" : key.apply(i), Collectors.counting()));
        List<NameCount> out = new ArrayList<>();
        m.forEach((k, v) -> out.add(new NameCount(k, v.intValue())));
        out.sort(Comparator.comparingInt(NameCount::count).reversed().thenComparing(NameCount::name));
        return out;
    }

    private static double round(double v) { return Math.round(v * 10) / 10.0; }
}
