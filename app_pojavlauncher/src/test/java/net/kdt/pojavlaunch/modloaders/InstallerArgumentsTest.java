package net.kdt.pojavlaunch.modloaders;
import org.junit.Test;
import static org.junit.Assert.*;
import java.util.Arrays;
public class InstallerArgumentsTest {
    @Test public void parsesQuotedPathsWithoutSplitting() {
        assertEquals(Arrays.asList("-jar", "/data/my installers/forge.jar", "--install-client"),
                InstallerArguments.parse("-jar \"/data/my installers/forge.jar\" --install-client"));
    }
    @Test public void rejectsUnclosedQuotes() {
        try { InstallerArguments.parse("-jar 'broken"); fail(); }
        catch (IllegalArgumentException expected) { assertTrue(expected.getMessage().contains("quote")); }
    }
    @Test public void preservesStructuredAgentArguments() {
        assertEquals("-javaagent:/private dir/agent.jar=\"Pack 1\"",
                InstallerArguments.of("-javaagent:/private dir/agent.jar=\"Pack 1\"", "-jar", "a b.jar").get(0));
    }
}
