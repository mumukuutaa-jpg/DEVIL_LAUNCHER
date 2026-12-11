package net.kdt.pojavlaunch.discord;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class DiscordPresenceTextTest {

    @Test
    public void plainVersionIsUnchanged() {
        assertEquals("1.21.4", DiscordPresenceText.prettyVersion("1.21.4"));
    }

    @Test
    public void fabricVersionDropsLoaderPrefix() {
        assertEquals("1.21.4",
                DiscordPresenceText.prettyVersion("fabric-loader-0.16.9-1.21.4"));
        assertEquals("Fabric",
                DiscordPresenceText.loaderFor("fabric-loader-0.16.9-1.21.4"));
    }

    @Test
    public void forgeSuffixIsKept() {
        assertEquals("1.20.1-forge-47.2.0",
                DiscordPresenceText.prettyVersion("1.20.1-forge-47.2.0"));
        assertEquals("Forge",
                DiscordPresenceText.loaderFor("1.20.1-forge-47.2.0"));
        assertEquals("NeoForge",
                DiscordPresenceText.loaderFor("1.21.1-neoforge-21.1.72"));
        assertEquals("Quilt",
                DiscordPresenceText.loaderFor("quilt-loader-0.24.0-1.21.4"));
        assertEquals("Vanilla", DiscordPresenceText.loaderFor("1.21.4"));
    }

    @Test
    public void nullAndEmptyAreSafe() {
        assertEquals("", DiscordPresenceText.prettyVersion(null));
        assertEquals("Playing Minecraft", DiscordPresenceText.playingDetails(null));
    }

    @Test
    public void sanitizeStripsControlCharactersAndCapsLength() {
        String control = " a" + ((char) 0) + "b" + ((char) 0x7f) + " ";
        assertEquals("ab", DiscordPresenceText.sanitize(control));
        StringBuilder longText = new StringBuilder();
        for (int i = 0; i < 300; i++) longText.append('x');
        assertEquals(128, DiscordPresenceText.sanitize(longText.toString()).length());
        assertTrue(DiscordPresenceText.stateFor("1.21.4").contains("Devil Launcher Pro"));
    }
}
