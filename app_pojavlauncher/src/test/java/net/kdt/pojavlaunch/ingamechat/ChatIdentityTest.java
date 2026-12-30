package net.kdt.pojavlaunch.ingamechat;

import org.junit.Test;
import static org.junit.Assert.assertEquals;
import net.kdt.pojavlaunch.remote.FirebaseChatManager;

public class ChatIdentityTest {
    @Test public void requestedDirectIdIsOrderIndependent() {
        assertEquals("alpha_zulu", FirebaseChatManager.directChatId("zulu", "alpha"));
        assertEquals("alpha_zulu", FirebaseChatManager.directChatId("alpha", "zulu"));
    }
}
