package com.gathin.filmtipps;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.List;
import org.junit.Test;

public class EntryTest {

    @Test
    public void readsTheSpreadsheetExport() {
        List<Entry> l = Entry.parseCsv("\uFEFFtitle,year,type,status,rating,tmdb_id\n"
                + "Superbad,2007,movie,gesehen,10,8363\n"
                + "\"Harold & Kumar, Part 2\",2008,,watchlist,,\n"
                + "Fear and Loathing in Las Vegas,1998,movie,abgebrochen,,\n"
                + "\n# a comment\n"
                + "Ted,2012,film,seen,\"11\",\n");
        assertEquals(4, l.size());
        assertEquals("Superbad", l.get(0).title);
        assertEquals(8363, l.get(0).tmdbId);
        assertEquals(10, l.get(0).rating, 0);
        assertEquals("Harold & Kumar, Part 2", l.get(1).title);
        assertEquals(Entry.WATCHLIST, l.get(1).status);
        assertEquals(Entry.DROPPED, l.get(2).status);
        assertEquals(Title.MOVIE, l.get(3).type);
        assertEquals(11, l.get(3).rating, 0);
    }

    @Test
    public void columnsMayComeInAnyOrder() {
        List<Entry> l = Entry.parseCsv("rating,title,status\n8,Clerks,gesehen\n");
        assertEquals("Clerks", l.get(0).title);
        assertEquals(8, l.get(0).rating, 0);
    }

    @Test
    public void roundTrips() {
        List<Entry> l = Entry.parseCsv("title,year,type,status,rating,tmdb_id\n\"A, \"\"B\"\"\",2001,tv,nein,7.5,12\n");
        List<Entry> again = Entry.parseCsv(Entry.toCsv(l));
        assertEquals("A, \"B\"", again.get(0).title);
        assertEquals(Title.TV, again.get(0).type);
        assertEquals(Entry.SKIP, again.get(0).status);
        assertEquals(7.5, again.get(0).rating, 0);
        assertEquals(12, again.get(0).tmdbId);
    }

    @Test
    public void importWinsAndKeepsTvOnlyTitles() {
        List<Entry> tv = Entry.parseCsv("title,year,status,rating,tmdb_id\nMallrats,1995,watchlist,,2293\nClerks,1994,gesehen,8,2292\n");
        List<Entry> in = Entry.parseCsv("title,year,status,rating\nmallrats,1995,gesehen,9\nSuperbad,2007,gesehen,10\n");
        List<Entry> m = Entry.merge(tv, in);
        assertEquals(3, m.size());
        assertEquals(Entry.SEEN, m.get(0).status);
        assertEquals(9, m.get(0).rating, 0);
        assertEquals(2293, m.get(0).tmdbId);
        assertEquals("Superbad", m.get(2).title);
    }

    @Test
    public void weightFollowsTheRating() {
        assertEquals(1.0, new Entry("x", 0, Title.MOVIE, Entry.SEEN, 10, 0).weight(), 1e-9);
        assertEquals(0.0, new Entry("x", 0, Title.MOVIE, Entry.SEEN, 6.5, 0).weight(), 1e-9);
        assertTrue(new Entry("x", 0, Title.MOVIE, Entry.SEEN, 11, 0).weight() > 1.0);
        assertTrue(new Entry("x", 0, Title.MOVIE, Entry.DROPPED, 0, 0).weight() < 0);
    }
}
