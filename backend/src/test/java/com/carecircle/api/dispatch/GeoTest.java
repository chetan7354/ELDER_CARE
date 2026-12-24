package com.carecircle.api.dispatch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.carecircle.api.dispatch.NearestSelector.Candidate;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class GeoTest {
    // Jaipur, Hawa Mahal and Jaipur Junction railway station: about 3.9 km apart.
    static final double HM_LAT = 26.9239, HM_LNG = 75.8267;
    static final double JN_LAT = 26.9196, JN_LNG = 75.7878;

    @Test
    void haversineMatchesKnownDistances() {
        assertThat(Geo.distanceMeters(HM_LAT, HM_LNG, HM_LAT, HM_LNG)).isZero();
        assertThat(Geo.distanceMeters(HM_LAT, HM_LNG, JN_LAT, JN_LNG)).isCloseTo(3880, within(60.0));
        // One degree of latitude is about 111.2 km everywhere.
        assertThat(Geo.distanceMeters(26, 75, 27, 75)).isCloseTo(111_195, within(10.0));
        // Symmetric.
        assertThat(Geo.distanceMeters(JN_LAT, JN_LNG, HM_LAT, HM_LNG))
                .isCloseTo(Geo.distanceMeters(HM_LAT, HM_LNG, JN_LAT, JN_LNG), within(1e-6));
    }

    @Test
    void geohashMatchesTheReferenceEncoding() {
        // Reference value from the original geohash.org definition.
        assertThat(Geo.encode(57.64911, 10.40744, 11)).isEqualTo("u4pruydqqvj");
        assertThat(Geo.encode(HM_LAT, HM_LNG, 5)).isEqualTo(Geo.encode(HM_LAT + 0.0001, HM_LNG + 0.0001, 5));
        double[] b = Geo.bounds(Geo.encode(HM_LAT, HM_LNG, 7));
        assertThat(HM_LAT).isBetween(b[0], b[1]);
        assertThat(HM_LNG).isBetween(b[2], b[3]);
    }

    /**
     * Completeness: every point within the radius must fall in one of the 9 cover cells, or a nearby
     * responder would be silently missed. Checked on thousands of random points, including near cell edges.
     */
    @Test
    void coverNeverMissesAPointInsideTheRadius() {
        Random rnd = new Random(42);
        for (double radiusKm : new double[] {0.5, 2, 5, 10, 25}) {
            for (int t = 0; t < 400; t++) {
                double lat = 8 + rnd.nextDouble() * 25, lng = 68 + rnd.nextDouble() * 29; // India's bounding box
                Geo.Cover cover = Geo.cover(lat, lng, radiusKm);
                for (int s = 0; s < 10; s++) {
                    double bearing = rnd.nextDouble() * 2 * Math.PI, dist = rnd.nextDouble() * radiusKm * 1000;
                    double pLat = lat + (dist * Math.cos(bearing)) / 111_195;
                    double pLng = lng + (dist * Math.sin(bearing)) / (111_195 * Math.cos(Math.toRadians(lat)));
                    if (Geo.distanceMeters(lat, lng, pLat, pLng) > radiusKm * 1000) continue;
                    String cell = Geo.encode(pLat, pLng, cover.precision());
                    assertThat(cover.cells()).as("r=%s km at %s,%s", radiusKm, lat, lng).contains(cell);
                }
            }
        }
    }

    @Test
    void coverUsesTheFinestPrecisionThatStillCoversTheRadius() {
        assertThat(Geo.cover(HM_LAT, HM_LNG, 0.5).precision()).isEqualTo(6);
        assertThat(Geo.cover(HM_LAT, HM_LNG, 3).precision()).isEqualTo(5);
        assertThat(Geo.cover(HM_LAT, HM_LNG, 10).precision()).isEqualTo(4);
        assertThat(Geo.cover(HM_LAT, HM_LNG, 25).precision()).isEqualTo(3);
        assertThat(Geo.cover(HM_LAT, HM_LNG, 10).cells()).hasSize(9);
    }

    @Test
    void heapSelectionEqualsFullSortOnRandomInput() {
        Random rnd = new Random(7);
        for (int t = 0; t < 200; t++) {
            List<Candidate> all = new ArrayList<>();
            int n = rnd.nextInt(300);
            for (int i = 0; i < n; i++) {
                all.add(new Candidate(new UUID(rnd.nextLong(), rnd.nextLong()), "r" + i, rnd.nextInt(10_000), rnd.nextInt(3600)));
            }
            int k = 1 + rnd.nextInt(5);
            List<Candidate> sorted = new ArrayList<>(all);
            sorted.sort(NearestSelector.ORDER);
            assertThat(NearestSelector.nearest(all, k)).containsExactlyElementsOf(sorted.subList(0, Math.min(k, n)));
        }
    }

    @Test
    void tiesPreferTheFresherLocation() {
        UUID a = new UUID(0, 1), b = new UUID(0, 2);
        List<Candidate> picked = NearestSelector.nearest(List.of(
                new Candidate(a, "old", 800, 3000), new Candidate(b, "fresh", 800, 60)), 1);
        assertThat(picked.get(0).responderId()).isEqualTo(b);
    }
}
