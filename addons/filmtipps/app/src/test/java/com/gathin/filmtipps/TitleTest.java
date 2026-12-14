package com.gathin.filmtipps;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.json.JSONObject;
import org.junit.Test;

public class TitleTest {

    static final String DETAILS = "{\"id\":8363,\"title\":\"Superbad\",\"original_title\":\"Superbad\","
            + "\"release_date\":\"2007-08-17\",\"overview\":\"Zwei Freunde\",\"poster_path\":\"/p.jpg\","
            + "\"backdrop_path\":null,\"vote_average\":7.2,\"vote_count\":7000,"
            + "\"genres\":[{\"id\":35,\"name\":\"Komödie\"}],"
            + "\"belongs_to_collection\":null,"
            + "\"keywords\":{\"keywords\":[{\"id\":9,\"name\":\"party\"}]},"
            + "\"credits\":{\"cast\":[{\"id\":21007,\"name\":\"Jonah Hill\"}],"
            + "\"crew\":[{\"id\":19274,\"name\":\"Seth Rogen\",\"job\":\"Screenplay\"},{\"id\":5,\"name\":\"X\",\"job\":\"Editor\"}]},"
            + "\"recommendations\":{\"results\":[{\"id\":10189,\"title\":\"Pineapple Express\",\"release_date\":\"2008-08-06\",\"genre_ids\":[35]}]},"
            + "\"similar\":{\"results\":[{\"id\":10189,\"title\":\"Pineapple Express\"},{\"id\":8363,\"title\":\"Superbad\"}]},"
            + "\"watch/providers\":" + ProviderTest.WP + "}";

    @Test
    public void readsADetailsAnswer() {
        Title t = Title.fromDetails(new JSONObject(DETAILS), Title.MOVIE, "DE");
        assertEquals("Superbad", t.name);
        assertEquals(2007, t.year);
        assertEquals(null, t.backdrop);
        assertEquals("Komödie", t.genreNames.get(35));
        assertEquals(1, t.keywords.size());
        assertEquals(2, t.people.size());
        assertEquals(1, t.related.size());
        assertEquals(2, t.providers.size());
        assertTrue(t.full);
    }

    @Test
    public void survivesTheCache() throws Exception {
        Title t = Title.fromDetails(new JSONObject(DETAILS), Title.MOVIE, "DE");
        Title back = Title.fromJson(new JSONObject(t.toJson().toString()));
        assertEquals(t.key(), back.key());
        assertEquals(t.people, back.people);
        assertEquals(t.related.get(0).name, back.related.get(0).name);
        assertEquals(t.providers.get(1).name, back.providers.get(1).name);
        assertEquals("Komödie", back.genreNames.get(35));
    }

    @Test
    public void searchPrefersTheExactTitle() {
        JSONObject r = new JSONObject("{\"results\":[{\"id\":1,\"title\":\"Superbad 2\"},{\"id\":2,\"title\":\"Super-Bad\"}]}");
        assertEquals(2, Tmdb.best(r, Title.MOVIE, "Superbad").id);
    }
}
