package net.kdt.pojavlaunch.servers;

import android.view.View;
import android.widget.TextView;
import net.kdt.pojavlaunch.UiMotion;

/** Renders the already-pinged featured server data; starts no network work or listeners. */
public final class SmpStatusCard {
    private SmpStatusCard() { }
    public static void bind(ServerEntry entry, TextView players, TextView ping) {
        if (entry.online && entry.playersOnline >= 0) {
            players.setVisibility(View.VISIBLE);
            UiMotion.countUp(players, entry.playersOnline, 750, "● ", " online");
        } else players.setVisibility(View.GONE);
        if (entry.online && entry.pingMs >= 0) {
            ping.setText(entry.pingMs + " ms");
            ping.setTextColor(entry.pingMs < 120 ? 0xFFB6F5C6 : entry.pingMs < 260 ? 0xFFFFE28A : 0xFFFFB3B3);
        } else {
            ping.setText(entry.lastPingEpoch > 0 ? "Offline" : "Connecting…");
            ping.setTextColor(0xFFFFD166);
        }
    }
}
