package net.kdt.pojavlaunch.servers;

import org.junit.Test;
import static org.junit.Assert.*;

public class FeaturedServersTest {
    @Test public void zeroSmpRetainsHostnameForSrvAndQuickJoin() {
        assertEquals(1, FeaturedServers.all().size());
        FeaturedServers.Item item = FeaturedServers.all().get(0);
        assertEquals("ZeroSMP", item.name);
        assertEquals("Best Bliss Gem SMP", item.tagline);
        assertEquals("ZeroSMP1.aternos.me", item.address);
        ServerEntry entry = item.newEntry();
        assertEquals("ZeroSMP1.aternos.me", entry.getJoinAddress());
        assertFalse(entry.hasExplicitPort());
        assertEquals(25565, entry.getPort());
        assertSame(item, FeaturedServers.find("zerosmp1.aternos.me:25565"));
        assertNull(FeaturedServers.find("play.indianpvp.fun:19015"));
    }

    @Test public void nonDefaultPortRemainsExplicit() {
        FeaturedServers.Item item = new FeaturedServers.Item("example.org", 25570,
                "Example", "Example", null, 0, 0);
        assertEquals("example.org:25570", item.address);
        assertTrue(item.newEntry().hasExplicitPort());
    }
}
