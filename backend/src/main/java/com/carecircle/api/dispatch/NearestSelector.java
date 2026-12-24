package com.carecircle.api.dispatch;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;

/**
 * Picks the k best candidates without sorting all of them.
 *
 * <p>Keeps a <b>max-heap of size k</b> ordered so the worst kept candidate is on top. Each new
 * candidate is compared with that top: if it is better, the top is evicted and the newcomer pushed.
 * That is O(n log k) time and O(k) memory, versus O(n log n) for a full sort, which matters when a
 * dense city has hundreds of responders in the searched cells and we only ever offer to a handful.
 *
 * <p>"Better" is {@link #ORDER}: nearer first; on a tie (same distance to the metre), the one whose
 * location was reported more recently, because a fresh location is more likely to be true; then the
 * id, so the result is deterministic and the same incident never flips between two responders.
 */
public final class NearestSelector {
    private NearestSelector() {}

    public record Candidate(java.util.UUID responderId, String name, int distanceMeters, long locationAgeSeconds) {}

    public static final Comparator<Candidate> ORDER = Comparator
            .comparingInt(Candidate::distanceMeters)
            .thenComparingLong(Candidate::locationAgeSeconds)
            .thenComparing(Candidate::responderId);

    public static List<Candidate> nearest(Iterable<Candidate> candidates, int k) {
        if (k <= 0) return List.of();
        PriorityQueue<Candidate> worstOnTop = new PriorityQueue<>(k, ORDER.reversed());
        for (Candidate c : candidates) {
            if (worstOnTop.size() < k) {
                worstOnTop.add(c);
            } else if (ORDER.compare(c, worstOnTop.peek()) < 0) {
                worstOnTop.poll();
                worstOnTop.add(c);
            }
        }
        List<Candidate> out = new ArrayList<>(worstOnTop);
        Collections.sort(out, ORDER); // k log k, k is tiny
        return out;
    }
}
