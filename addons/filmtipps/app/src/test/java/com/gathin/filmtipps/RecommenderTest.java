package com.gathin.filmtipps;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.Test;

public class RecommenderTest {

    static Title t(int id, String name, int year, int[] genres, int[] people, String... providers) {
        Title t = new Title(Title.MOVIE, id);
        t.name = name;
        t.year = year;
        for (int g : genres) t.genres.add(g);
        for (int p : people) t.people.put(p, "Person " + p);
        for (String p : providers) t.providers.add(new Provider(p.hashCode(), p, Provider.FLATRATE, null, 1));
        t.voteAverage = 7;
        t.voteCount = 1000;
        t.full = true;
        return t;
    }

    static Title thin(Title full) {
        Title r = new Title(full.type, full.id);
        r.name = full.name;
        r.year = full.year;
        r.genres.addAll(full.genres);
        return r;
    }

    final Map<String, Title> details = new HashMap<>();
    final List<Title> candidates = new ArrayList<>();

    final Title liked = t(1, "Superbad", 2007, new int[] {35}, new int[] {100, 101});
    final Title hated = t(2, "Serious Drama", 2015, new int[] {18}, new int[] {200});
    final Title comedy = t(10, "Pineapple Express", 2008, new int[] {35, 28}, new int[] {100}, "Netflix");
    final Title comedy2 = t(11, "Neighbors", 2014, new int[] {35}, new int[] {100}, "WOW");
    final Title drama = t(12, "Another Drama", 2016, new int[] {18}, new int[] {200}, "Prime Video");
    final Title nowhere = t(13, "Not streaming", 2008, new int[] {35}, new int[] {100});
    final Title watch = t(14, "Mallrats", 1995, new int[] {35}, new int[] {300}, "Joyn");

    List<Entry> entries() {
        liked.related.addAll(Arrays.asList(thin(comedy), thin(comedy2), thin(nowhere), thin(liked)));
        hated.related.addAll(Arrays.asList(thin(drama)));
        for (Title x : new Title[] {liked, hated, comedy, comedy2, drama, nowhere, watch}) details.put(x.key(), x);
        candidates.addAll(Arrays.asList(comedy, comedy2, drama, nowhere, watch, liked));
        return new ArrayList<>(Arrays.asList(
                new Entry("Superbad", 2007, Title.MOVIE, Entry.SEEN, 10, 1),
                new Entry("Serious Drama", 2015, Title.MOVIE, Entry.SEEN, 3, 2),
                new Entry("Mallrats", 1995, Title.MOVIE, Entry.WATCHLIST, 0, 14)));
    }

    @Test
    public void likedNeighboursBeatDislikedOnes() {
        Recommender r = new Recommender(entries(), details);
        List<Recommender.Pick> p = r.rank(candidates, Store.DEFAULT_SERVICES, false, 10);
        assertEquals("Pineapple Express", p.get(0).title.name);
        assertEquals("Weil dir Superbad gefallen hat", p.get(0).reason);
        int drama = -1, neighbours = -1;
        for (int i = 0; i < p.size(); i++) {
            if (p.get(i).title.id == 12) drama = i;
            if (p.get(i).title.id == 11) neighbours = i;
        }
        assertTrue(neighbours < drama);
        assertEquals(p.size() - 1, drama);
    }

    @Test
    public void seenAndNotStreamingAreLeftOut() {
        Recommender r = new Recommender(entries(), details);
        for (Recommender.Pick p : r.rank(candidates, Store.DEFAULT_SERVICES, false, 10)) {
            assertFalse(p.title.id == 1);
            assertFalse(p.title.id == 13);
        }
    }

    @Test
    public void watchlistComesWithItsReason() {
        Recommender r = new Recommender(entries(), details);
        boolean found = false;
        for (Recommender.Pick p : r.rank(candidates, Store.DEFAULT_SERVICES, false, 10)) {
            if (p.title.id == 14) {
                found = true;
                assertTrue(p.onWatchlist);
                assertTrue(p.reason.startsWith("Auf deiner Watchlist"));
            }
        }
        assertTrue(found);
    }

    @Test
    public void onlyMineKeepsMyServices() {
        Recommender r = new Recommender(entries(), details);
        for (Recommender.Pick p : r.rank(candidates, Store.DEFAULT_SERVICES, true, 10)) {
            assertFalse("WOW is not one of mine", p.title.id == 11);
        }
    }

    @Test
    public void candidatesComeFromNeighboursAndWatchlist() {
        Recommender r = new Recommender(entries(), details);
        List<Title> c = r.candidates();
        List<Integer> ids = new ArrayList<>();
        for (Title x : c) ids.add(x.id);
        assertTrue(ids.contains(10));
        assertTrue(ids.contains(14));
        assertFalse(ids.contains(1));
    }
}
