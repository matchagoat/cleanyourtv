package com.gathin.filmtipps;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.List;
import org.json.JSONObject;
import org.junit.Test;

public class ProviderTest {

    static final String WP = "{\"results\":{\"DE\":{\"link\":\"x\","
            + "\"flatrate\":[{\"provider_id\":8,\"provider_name\":\"Netflix\",\"display_priority\":1},"
            + "{\"provider_id\":1796,\"provider_name\":\"Netflix Standard with Ads\",\"display_priority\":2}],"
            + "\"ads\":[{\"provider_id\":304,\"provider_name\":\"Joyn\",\"display_priority\":5}],"
            + "\"rent\":[{\"provider_id\":2,\"provider_name\":\"Apple TV\"}]},"
            + "\"US\":{\"flatrate\":[{\"provider_id\":15,\"provider_name\":\"Hulu\"}]}}}";

    @Test
    public void keepsStreamingInTheRegionOnly() {
        List<Provider> p = Provider.parse(new JSONObject(WP), "DE");
        assertEquals(2, p.size());
        assertEquals("Netflix", p.get(0).name);
        assertEquals("Joyn", p.get(1).name);
        assertEquals(Provider.ADS, p.get(1).kind);
        assertTrue(Provider.parse(new JSONObject(WP), "AT").isEmpty());
    }

    @Test
    public void matchesTheWaysPeopleNameServices() {
        List<String> mine = Store.DEFAULT_SERVICES;
        assertTrue(new Provider(9, "Amazon Prime Video", "flatrate", null, 1).isOneOf(mine));
        assertTrue(new Provider(298, "RTL+", "flatrate", null, 1).isOneOf(mine));
        assertTrue(new Provider(188, "YouTube Premium", "flatrate", null, 1).isOneOf(mine));
        assertTrue(new Provider(421, "Joyn Plus", "flatrate", null, 1).isOneOf(mine));
        assertFalse(new Provider(337, "Disney Plus", "flatrate", null, 1).isOneOf(mine));
        assertFalse(new Provider(30, "WOW", "flatrate", null, 1).isOneOf(mine));
    }
}
