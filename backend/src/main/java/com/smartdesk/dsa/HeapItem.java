package com.smartdesk.dsa;

/** Element stored in the priority heaps. Higher score = more urgent. Older (smaller seq) wins ties. */
public class HeapItem {
    public final long id;
    public final String label;
    public double score;
    public final long seq;

    public HeapItem(long id, String label, double score, long seq) {
        this.id = id;
        this.label = label;
        this.score = score;
        this.seq = seq;
    }
}
