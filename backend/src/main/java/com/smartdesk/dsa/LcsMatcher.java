package com.smartdesk.dsa;

import java.util.*;

/**
 * Longest Common Subsequence (dynamic programming) used to find similar incidents.
 *
 *   dp[i][j] = dp[i-1][j-1] + 1                 if a[i-1] == b[j-1]
 *            = max(dp[i-1][j], dp[i][j-1])      otherwise
 *
 * similarity = 2 * LCS / (|a| + |b|)   on normalised text (characters).
 * A word-level LCS is also produced so the UI can show *which* words matched.
 * Time O(m*n), space O(m*n) (the table is kept so the back-tracking can be visualised).
 */
public final class LcsMatcher {
    private LcsMatcher() {}

    public record Match(long id, String text, double score, List<String> commonWords) {}

    public static String normalize(String s) {
        if (s == null) return "";
        return s.toLowerCase().replaceAll("[^a-z0-9]+", " ").trim();
    }

    public static int[][] table(String[] a, String[] b) {
        int[][] dp = new int[a.length + 1][b.length + 1];
        for (int i = 1; i <= a.length; i++)
            for (int j = 1; j <= b.length; j++)
                dp[i][j] = a[i - 1].equals(b[j - 1]) ? dp[i - 1][j - 1] + 1 : Math.max(dp[i - 1][j], dp[i][j - 1]);
        return dp;
    }

    public static int[][] table(char[] a, char[] b) {
        int[][] dp = new int[a.length + 1][b.length + 1];
        for (int i = 1; i <= a.length; i++)
            for (int j = 1; j <= b.length; j++)
                dp[i][j] = a[i - 1] == b[j - 1] ? dp[i - 1][j - 1] + 1 : Math.max(dp[i - 1][j], dp[i][j - 1]);
        return dp;
    }

    /** Back-track through the table to recover one LCS (words). */
    public static List<String> backtrack(String[] a, String[] b, int[][] dp) {
        LinkedList<String> out = new LinkedList<>();
        int i = a.length, j = b.length;
        while (i > 0 && j > 0) {
            if (a[i - 1].equals(b[j - 1])) { out.addFirst(a[i - 1]); i--; j--; }
            else if (dp[i - 1][j] >= dp[i][j - 1]) i--;
            else j--;
        }
        return out;
    }

    public static double similarity(String x, String y) {
        String a = normalize(x), b = normalize(y);
        if (a.isEmpty() || b.isEmpty()) return 0;
        int l = table(a.toCharArray(), b.toCharArray())[a.length()][b.length()];
        return 2.0 * l / (a.length() + b.length());
    }

    public static List<String> commonWords(String x, String y) {
        String[] a = normalize(x).split(" "), b = normalize(y).split(" ");
        return backtrack(a, b, table(a, b));
    }

    public static List<Match> topMatches(String query, Map<Long, String> corpus, int k, double minScore) {
        List<Match> all = new ArrayList<>();
        for (Map.Entry<Long, String> e : corpus.entrySet()) {
            double s = similarity(query, e.getValue());
            if (s >= minScore) all.add(new Match(e.getKey(), e.getValue(), Math.round(s * 1000) / 10.0, commonWords(query, e.getValue())));
        }
        all.sort(Comparator.comparingDouble(Match::score).reversed());
        return all.size() > k ? new ArrayList<>(all.subList(0, k)) : all;
    }
}
