package com.smartdesk.dsa;

import java.util.*;

/**
 * Word-prefix Trie for knowledge-base search.
 * Every word of every title is inserted; each node remembers which article ids pass through it.
 * Typing "upi" walks u -> p -> i and returns every article containing a word starting with "upi".
 * A multi-word query intersects the id sets of its words.
 *
 *   insert O(L)    search O(L + k)   (L = characters, k = results)
 */
public class Trie {
    private static class Node {
        final Map<Character, Node> next = new TreeMap<>();
        final Set<Long> ids = new LinkedHashSet<>();
    }

    public record Step(String prefix, int matches, List<String> children) {}

    private Node root = new Node();
    private final Map<Long, String> titles = new LinkedHashMap<>();

    public void clear() {
        root = new Node();
        titles.clear();
    }

    public void insert(long id, String title) {
        titles.put(id, title);
        for (String w : tokens(title)) {
            Node n = root;
            for (char c : w.toCharArray()) {
                n = n.next.computeIfAbsent(c, k -> new Node());
                n.ids.add(id);
            }
        }
    }

    public List<Long> search(String query) {
        List<String> qs = tokens(query);
        if (qs.isEmpty()) return new ArrayList<>(titles.keySet());
        Set<Long> result = null;
        for (String q : qs) {
            Node n = walk(q);
            Set<Long> ids = n == null ? Set.of() : n.ids;
            if (result == null) result = new LinkedHashSet<>(ids);
            else result.retainAll(ids);
        }
        String ql = String.join(" ", qs);
        List<Long> out = new ArrayList<>(result);
        out.sort(Comparator
                .comparing((Long id) -> !titles.get(id).toLowerCase().startsWith(ql))
                .thenComparingInt(id -> titles.get(id).length())
                .thenComparingLong(id -> id));
        return out;
    }

    /** Character-by-character walk, for the visualisation. */
    public List<Step> trace(String word) {
        List<Step> steps = new ArrayList<>();
        Node n = root;
        StringBuilder sb = new StringBuilder();
        steps.add(new Step("(root)", n.ids.size(), childList(n)));
        for (char c : word.toLowerCase().toCharArray()) {
            n = n.next.get(c);
            sb.append(c);
            if (n == null) {
                steps.add(new Step(sb.toString(), 0, List.of()));
                break;
            }
            steps.add(new Step(sb.toString(), n.ids.size(), childList(n)));
        }
        return steps;
    }

    private List<String> childList(Node n) {
        List<String> l = new ArrayList<>();
        n.next.keySet().forEach(c -> l.add(String.valueOf(c)));
        return l;
    }

    private Node walk(String w) {
        Node n = root;
        for (char c : w.toCharArray()) {
            n = n.next.get(c);
            if (n == null) return null;
        }
        return n;
    }

    public static List<String> tokens(String s) {
        List<String> out = new ArrayList<>();
        if (s == null) return out;
        for (String t : s.toLowerCase().split("[^a-z0-9]+")) if (!t.isEmpty()) out.add(t);
        return out;
    }
}
