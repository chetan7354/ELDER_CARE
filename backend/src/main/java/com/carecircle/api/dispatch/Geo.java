package com.carecircle.api.dispatch;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Geometry for finding nearby responders, with no external map service.
 *
 * <p><b>Geohash</b> turns a (lat, lng) point into a short string by repeatedly halving the world:
 * one bit for "east or west half", the next for "north or south half", and so on, alternating, five
 * bits per base-32 character. Points that share a prefix are in the same rectangular cell, so "who is
 * near this senior?" becomes "whose geohash starts with one of these 9 cell strings?", which an
 * ordinary B-tree index answers by equality instead of scanning every responder (O(log n + k)).
 * The 8 neighbour cells are included because a responder 50 m away can sit across a cell edge.
 *
 * <p><b>Haversine</b> gives the exact great-circle distance for the few candidates the index returns.
 * It is a straight-line distance, not a road route, and is always labelled "approx." in the UI.
 */
public final class Geo {
    private Geo() {}

    private static final String BASE32 = "0123456789bcdefghjkmnpqrstuvwxyz";
    private static final double EARTH_RADIUS_M = 6_371_008.8;

    /** Height of a cell in km at each precision (index = precision). Width is similar near the equator, less towards the poles. */
    private static final double[] CELL_HEIGHT_KM = {0, 5000, 625, 156, 19.5, 4.89, 0.61, 0.153, 0.019};
    /** Width of a cell in km at the equator, per precision. */
    private static final double[] CELL_WIDTH_KM = {0, 5000, 1250, 156, 39.1, 4.89, 1.22, 0.153, 0.038};

    /** Great-circle distance in metres between two points (haversine formula). */
    public static double distanceMeters(double lat1, double lng1, double lat2, double lng2) {
        double p1 = Math.toRadians(lat1), p2 = Math.toRadians(lat2);
        double dp = p2 - p1, dl = Math.toRadians(lng2 - lng1);
        double a = Math.sin(dp / 2) * Math.sin(dp / 2) + Math.cos(p1) * Math.cos(p2) * Math.sin(dl / 2) * Math.sin(dl / 2);
        return 2 * EARTH_RADIUS_M * Math.asin(Math.min(1, Math.sqrt(a)));
    }

    /** Encodes a point as a geohash of the given precision (1..12). */
    public static String encode(double lat, double lng, int precision) {
        if (precision < 1 || precision > 12) throw new IllegalArgumentException("precision 1..12");
        check(lat, lng);
        double latLo = -90, latHi = 90, lngLo = -180, lngHi = 180;
        StringBuilder sb = new StringBuilder(precision);
        boolean even = true; // even bits split longitude, odd bits latitude
        int bit = 0, ch = 0;
        while (sb.length() < precision) {
            if (even) {
                double mid = (lngLo + lngHi) / 2;
                if (lng >= mid) { ch = (ch << 1) | 1; lngLo = mid; } else { ch <<= 1; lngHi = mid; }
            } else {
                double mid = (latLo + latHi) / 2;
                if (lat >= mid) { ch = (ch << 1) | 1; latLo = mid; } else { ch <<= 1; latHi = mid; }
            }
            even = !even;
            if (++bit == 5) { sb.append(BASE32.charAt(ch)); bit = 0; ch = 0; }
        }
        return sb.toString();
    }

    /** Bounding box of a geohash cell: {latLo, latHi, lngLo, lngHi}. */
    public static double[] bounds(String hash) {
        double latLo = -90, latHi = 90, lngLo = -180, lngHi = 180;
        boolean even = true;
        for (char c : hash.toCharArray()) {
            int v = BASE32.indexOf(c);
            if (v < 0) throw new IllegalArgumentException("not a geohash: " + hash);
            for (int b = 4; b >= 0; b--) {
                boolean on = ((v >> b) & 1) == 1;
                if (even) { double mid = (lngLo + lngHi) / 2; if (on) lngLo = mid; else lngHi = mid; }
                else { double mid = (latLo + latHi) / 2; if (on) latLo = mid; else latHi = mid; }
                even = !even;
            }
        }
        return new double[] {latLo, latHi, lngLo, lngHi};
    }

    /**
     * The cell containing the point plus its 8 neighbours, at a precision whose cells are at least
     * {@code radiusKm} tall and wide. Any point within {@code radiusKm} of the centre then lies in
     * one of these 9 cells, so searching them misses nobody (completeness), while staying small.
     */
    public static Cover cover(double lat, double lng, double radiusKm) {
        int precision = precisionFor(lat, radiusKm);
        String centre = encode(lat, lng, precision);
        double[] b = bounds(centre);
        double dLat = b[1] - b[0], dLng = b[3] - b[2];
        double cLat = (b[0] + b[1]) / 2, cLng = (b[2] + b[3]) / 2;
        Set<String> cells = new LinkedHashSet<>();
        for (int i = -1; i <= 1; i++) {
            for (int j = -1; j <= 1; j++) {
                double nLat = cLat + i * dLat;
                if (nLat > 90 || nLat < -90) continue;           // no cells beyond the poles
                double nLng = wrap(cLng + j * dLng);
                cells.add(encode(nLat, nLng, precision));
            }
        }
        return new Cover(precision, centre, new ArrayList<>(cells));
    }

    public record Cover(int precision, String centre, List<String> cells) {}

    /** Finest precision (most selective index lookup) whose cells still cover the radius. */
    static int precisionFor(double lat, double radiusKm) {
        double shrink = Math.max(Math.cos(Math.toRadians(lat)), 0.01); // cells get narrower away from the equator
        for (int p = CELL_HEIGHT_KM.length - 1; p >= 1; p--) {
            if (CELL_HEIGHT_KM[p] >= radiusKm && CELL_WIDTH_KM[p] * shrink >= radiusKm) return p;
        }
        return 1;
    }

    private static double wrap(double lng) {
        if (lng >= 180) return lng - 360;
        if (lng < -180) return lng + 360;
        return lng;
    }

    static void check(double lat, double lng) {
        if (!(lat >= -90 && lat <= 90) || !(lng >= -180 && lng <= 180)) {
            throw new IllegalArgumentException("coordinates out of range");
        }
    }
}
