package net.kdt.pojavlaunch.playtime;

import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import net.kdt.pojavlaunch.PojavApplication;
import java.text.DateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/** Device-local foreground play history. No server, account or backup is involved. */
public class PlayTimeFragment extends Fragment {
    public static final String TAG = "PlayTimeFragment";
    private LinearLayout content;
    private int generation;

    @Nullable @Override public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup parent, @Nullable Bundle state) {
        ScrollView scroll = new ScrollView(requireContext());
        scroll.setFillViewport(true); scroll.setBackgroundColor(Color.rgb(12, 9, 11));
        content = new LinearLayout(requireContext()); content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(18),dp(16),dp(18),dp(22)); scroll.addView(content);
        return scroll;
    }

    @Override public void onResume() {
        super.onResume();
        final View current = getView();
        final int request = ++generation;
        content.removeAllViews(); content.addView(label("PLAY TIME", 20, Color.WHITE, true));
        content.addView(label("Loading play time…", 13, 0xFFB4A5A9, false));
        final android.content.Context context = requireContext().getApplicationContext();
        PojavApplication.sExecutorService.execute(() -> {
            PlayTimeStats result = null;
            try (PlayTimeStore store = new PlayTimeStore(context)) {
                result = PlayTimeStats.calculate(store.readAll(), System.currentTimeMillis(), TimeZone.getDefault());
            } catch (RuntimeException error) { android.util.Log.e(TAG, "Unable to load play time", error); }
            final PlayTimeStats stats = result;
            if (current != null) current.post(() -> {
                if (!isAdded() || getView() != current || generation != request) return;
                if (stats == null) {
                    content.removeAllViews(); content.addView(label("PLAY TIME", 20, Color.WHITE, true));
                    content.addView(label("Play time could not be loaded. Try again.", 13, 0xFFF2B7BE, false));
                } else render(stats);
            });
        });
    }
    @Override public void onDestroyView() { generation++; content = null; super.onDestroyView(); }

    private void render(PlayTimeStats s) {
        content.removeAllViews();
        TextView title=label("PLAY TIME", 20, Color.WHITE, true); content.addView(title);
        TextView subtitle=label("Your local game activity · foreground sessions", 12, 0xFFB6A7AA, false);
        marginTop(subtitle, 4); content.addView(subtitle);
        if (s.total == 0) {
            TextView empty=label("No play time yet — Press PLAY and your sessions will show up here.", 14, 0xFFE3D9DB, false);
            empty.setBackground(panel()); empty.setPadding(dp(16),dp(16),dp(16),dp(16)); marginTop(empty,16); content.addView(empty);
        }
        LinearLayout summary=row(); marginTop(summary, 16);
        addWeighted(summary, card("TOTAL PLAY TIME", duration(s.total), s.sessions + " sessions"), true);
        addWeighted(summary, card("TODAY'S PLAY TIME", duration(s.today), s.todaySessions + " sessions"), false);
        content.addView(summary);
        LinearLayout chart = new LinearLayout(requireContext()); chart.setOrientation(LinearLayout.VERTICAL);
        chart.setBackground(panel()); chart.setPadding(dp(14),dp(14),dp(14),dp(12)); marginTop(chart,12);
        chart.addView(label("THIS WEEK · MON–SUN", 12, 0xFFF2E8EA, true));
        LinearLayout bars=row(); bars.setGravity(Gravity.BOTTOM); marginTop(bars,12);
        long max=0; for (long v : s.week) max=Math.max(max,v);
        String[] names={"Mon","Tue","Wed","Thu","Fri","Sat","Sun"};
        for (int i=0;i<7;i++) {
            LinearLayout col=new LinearLayout(requireContext()); col.setOrientation(LinearLayout.VERTICAL); col.setGravity(Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);
            TextView amount=label(shortDuration(s.week[i]), 9, 0xFFB9A7AA, false); amount.setGravity(Gravity.CENTER); col.addView(amount);
            View bar=new View(requireContext()); bar.setBackground(rounded(0xFFE50927, 4));
            int h = max == 0 ? 3 : Math.max(3,(int)(72f*s.week[i]/max));
            LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(dp(18),dp(h)); bp.topMargin=dp(4); col.addView(bar,bp);
            TextView day=label(names[i], 10, 0xFFE1D4D6, false); day.setGravity(Gravity.CENTER); marginTop(day,4); col.addView(day);
            bars.addView(col,new LinearLayout.LayoutParams(0,dp(110),1));
        }
        chart.addView(bars); content.addView(chart);
        String last = s.lastPlayed > 0 ? DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(new Date(s.lastPlayed)) : "—";
        String[][] cards={{"YESTERDAY",duration(s.yesterday)}, {"LAST WEEK",duration(s.lastWeek)},
                {"THIS MONTH",duration(s.month)}, {"BEST STREAK",s.bestStreak + (s.bestStreak == 1 ? " day" : " days")},
                {"TOP DAY",orDash(s.topDay)}, {"FAVOURITE TIME",orDash(s.favouriteTime)},
                {"LAST PLAYED",last}, {"TOP PROFILE",orDash(s.topProfile)}};
        for(int i=0;i<cards.length;i+=2) {
            LinearLayout r=row(); marginTop(r,10);
            addWeighted(r,card(cards[i][0],cards[i][1],null),true);
            addWeighted(r,card(cards[i+1][0],cards[i+1][1],null),false); content.addView(r);
        }
        TextView note=label("Foreground time starts when a game frame is detected. Stored on this device; an abrupt stop may lose up to 30 seconds. Last week is the previous Monday–Sunday.", 11, 0xFF96888C, false);
        marginTop(note,14); content.addView(note);
    }
    private LinearLayout row() { LinearLayout r=new LinearLayout(requireContext()); r.setOrientation(LinearLayout.HORIZONTAL); return r; }
    private View card(String heading,String value,@Nullable String sub) {
        LinearLayout c=new LinearLayout(requireContext()); c.setOrientation(LinearLayout.VERTICAL); c.setBackground(panel());
        c.setPadding(dp(12),dp(12),dp(12),dp(12)); c.setMinimumHeight(dp(80));
        c.addView(label(heading, 10, 0xFFBFAAAE, true));
        TextView v=label(value, 16, 0xFFFFFFFF, true); marginTop(v,6); c.addView(v);
        if(sub!=null) { TextView t=label(sub,11,0xFFE69DA5,false); marginTop(t,4); c.addView(t); }
        return c;
    }
    private void addWeighted(LinearLayout parent, View child, boolean first) {
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.MATCH_PARENT,1);
        if(first)p.rightMargin=dp(5); else p.leftMargin=dp(5); parent.addView(child,p);
    }
    private TextView label(String value,int size,int color,boolean bold) {
        TextView t=new TextView(requireContext()); t.setText(value); t.setTextSize(size); t.setTextColor(color);
        if(bold)t.setTypeface(Typeface.DEFAULT,Typeface.BOLD); return t;
    }
    private GradientDrawable panel() { GradientDrawable d=rounded(0xFF1A1115,14); d.setStroke(dp(1),0xFF713139); return d; }
    private GradientDrawable rounded(int color,int radius) { GradientDrawable d=new GradientDrawable(); d.setColor(color); d.setCornerRadius(dp(radius)); return d; }
    private void marginTop(View v,int n) { LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT); p.topMargin=dp(n); v.setLayoutParams(p); }
    private int dp(int n) { return (int)(n*getResources().getDisplayMetrics().density+0.5f); }
    private static String orDash(String s) { return s == null ? "—" : s; }
    private static String duration(long ms) { long m=ms/60000; if (m == 0 && ms > 0) return Math.max(1, ms/1000) + "s"; return String.format(Locale.US,"%dh %02dm",m/60,m%60); }
    private static String shortDuration(long ms) { long m=ms/60000; return m>=60 ? String.format(Locale.US,"%dh",m/60) : m+"m"; }
}
