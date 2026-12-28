package com.smartdesk.dsa;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class SlaAndScoringTest {
    @Test
    void slaTargetsPerSeverity() {
        assertEquals(30, SlaEngine.targetMinutes(1));
        assertEquals(60, SlaEngine.targetMinutes(2));
        assertEquals(240, SlaEngine.targetMinutes(3));
        assertEquals(480, SlaEngine.targetMinutes(4));
    }

    @Test
    void slaStateWarningInLastQuarterBreachedAtZero() {
        assertEquals(SlaEngine.State.OK, SlaEngine.state(60, 10));
        assertEquals(SlaEngine.State.WARNING, SlaEngine.state(60, 46));
        assertEquals(SlaEngine.State.BREACHED, SlaEngine.state(60, 60));
        assertEquals(SlaEngine.State.BREACHED, SlaEngine.state(60, 90));
    }

    @Test
    void freshTicketsRankBySeverity() {
        assertTrue(PriorityScorer.score(1, 30, 0, 0, 0) > PriorityScorer.score(2, 60, 0, 0, 0));
        assertTrue(PriorityScorer.score(2, 60, 0, 0, 0) > PriorityScorer.score(3, 240, 0, 0, 0));
        assertTrue(PriorityScorer.score(3, 240, 0, 0, 0) > PriorityScorer.score(4, 480, 0, 0, 0));
    }

    @Test
    void agingRaisesScoreButUrgencyIsCapped() {
        double fresh = PriorityScorer.score(4, 480, 0, 0, 0);
        double old = PriorityScorer.score(4, 480, 480 * 3, 0, 0);       // 3x the SLA
        assertEquals(100.0, fresh, 0.001);
        assertEquals(700.0, old, 0.001);                                  // 100 + 400 + 200 (cap)
        assertTrue(old > PriorityScorer.score(3, 240, 0, 0, 0));          // starved Sev-4 passes a fresh Sev-3
        assertTrue(old < PriorityScorer.score(1, 30, 0, 0, 0));           // but never a fresh Sev-1
    }

    @Test
    void impactAndEscalationAddToScore() {
        double base = PriorityScorer.score(3, 240, 0, 0, 0);
        assertEquals(base + 75, PriorityScorer.score(3, 240, 0, 3, 0), 0.001);
        assertEquals(base + 250, PriorityScorer.score(3, 240, 0, 0, 1), 0.001);
    }
}
