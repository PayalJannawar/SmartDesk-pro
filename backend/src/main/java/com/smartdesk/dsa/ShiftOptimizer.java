package com.smartdesk.dsa;

import java.util.*;

/**
 * Dynamic programming (0/1 knapsack) for an engineer's shift.
 *
 * Given queued tickets with estimated durations and the minutes left in the shift,
 * choose the subset that MAXIMISES THE NUMBER OF COMPLETED TICKETS without exceeding the shift;
 * ties are broken by total priority.   value(ticket) = 1_000_000 + priority  so count dominates.
 *
 *   dp[i][w] = max( dp[i-1][w], dp[i-1][w - t_i] + value_i )
 *
 * Durations are divided by their gcd first so the table stays small (30,60,15,90 -> 2,4,1,6).
 * Time O(n * W/g), space O(n * W/g).
 */
public final class ShiftOptimizer {
    private ShiftOptimizer() {}

    public record Task(long id, String label, int minutes, double priority) {}

    public record Result(List<Task> tasks, List<Task> chosen, int usedMinutes, int unit, int capUnits,
                         long[][] table, int fifoCount, int dpCount) {}

    private static final long BIG = 1_000_000L;

    public static Result optimize(List<Task> tasks, int capacityMinutes) {
        int n = tasks.size();
        int g = 0;
        for (Task t : tasks) g = gcd(g, Math.max(1, t.minutes()));
        if (g == 0) g = 1;
        int cap = Math.max(0, capacityMinutes / g);
        int[] wt = new int[n];
        long[] val = new long[n];
        for (int i = 0; i < n; i++) {
            wt[i] = (int) Math.ceil(tasks.get(i).minutes() / (double) g);
            val[i] = BIG + (long) tasks.get(i).priority();
        }
        long[][] dp = new long[n + 1][cap + 1];
        for (int i = 1; i <= n; i++)
            for (int w = 0; w <= cap; w++) {
                dp[i][w] = dp[i - 1][w];
                if (wt[i - 1] <= w) dp[i][w] = Math.max(dp[i][w], dp[i - 1][w - wt[i - 1]] + val[i - 1]);
            }
        List<Task> chosen = new ArrayList<>();
        int w = cap, used = 0;
        for (int i = n; i >= 1; i--) {
            if (dp[i][w] != dp[i - 1][w]) {
                chosen.add(tasks.get(i - 1));
                w -= wt[i - 1];
                used += tasks.get(i - 1).minutes();
            }
        }
        chosen.sort(Comparator.comparingDouble(Task::priority).reversed());

        // baseline: process the queue in order until the next ticket no longer fits
        int fifo = 0, left = capacityMinutes;
        for (Task t : tasks) {
            if (t.minutes() <= left) { fifo++; left -= t.minutes(); } else break;
        }
        boolean small = n <= 12 && cap <= 60;
        return new Result(tasks, chosen, used, g, cap, small ? dp : null, fifo, chosen.size());
    }

    private static int gcd(int a, int b) { return b == 0 ? a : gcd(b, a % b); }
}
