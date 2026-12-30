package net.kdt.pojavlaunch.ingamechat;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Color;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;
import androidx.annotation.NonNull;
import net.kdt.pojavlaunch.R;
import net.kdt.pojavlaunch.remote.FirebaseGlobalChatManager;
import net.kdt.pojavlaunch.remote.FirebaseSocialManager;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;

/** Controller for the in-activity overlay; no network work until opened. */
public final class InGameChatOverlay implements InGameChatManager.Listener {
    private final Activity activity;
    private final View root, drawer, composerRow, back, mute;
    private final net.kdt.pojavlaunch.ui.CrimsonAtmosphereView atmosphere;
    private final TextView status;
    private final EditText composer;
    private final ListView list;
    private final ArrayAdapter<String> adapter;
    private final List<InGameChatManager.Conversation> conversations=new ArrayList<>();
    private final List<InGameChatManager.Message> messages=new ArrayList<>();
    private final InGameChatManager manager;
    private AlertDialog activeDialog;
    private View menuHeader;
    private int navigationVersion;
    private String visibleThreadId;

    public InGameChatOverlay(Activity activity, String profileName) {
        this.activity=activity;
        root=activity.findViewById(R.id.ig_chat_root);
        drawer=activity.findViewById(R.id.ig_chat_drawer);
        atmosphere=activity.findViewById(R.id.ig_chat_atmosphere);
        composerRow=activity.findViewById(R.id.ig_chat_composer_row);
        back=activity.findViewById(R.id.ig_chat_back); mute=activity.findViewById(R.id.ig_chat_mute);
        status=activity.findViewById(R.id.ig_chat_status);
        composer=activity.findViewById(R.id.ig_chat_composer); list=activity.findViewById(R.id.ig_chat_list);
        FirebaseSocialManager.Identity identity=FirebaseSocialManager.existingIdentityForProfile(activity,profileName);
        manager=identity == null ? null : new InGameChatManager(activity,identity,this);
        adapter=new ArrayAdapter<String>(activity, android.R.layout.simple_list_item_1, new ArrayList<>()) {
            @NonNull @Override public View getView(int position, View convertView, @NonNull ViewGroup parent) {
                TextView row=(TextView)super.getView(position,convertView,parent);
                row.setTextColor(Color.WHITE); row.setTextSize(12); row.setPadding(8,8,8,8);
                return row;
            }
        };
        list.setAdapter(adapter);
        activity.findViewById(R.id.ig_chat_close).setOnClickListener(v -> close());
        activity.findViewById(R.id.ig_chat_tab_global).setOnClickListener(v -> switchTab(InGameChatManager.Tab.GLOBAL));
        activity.findViewById(R.id.ig_chat_tab_friends).setOnClickListener(v -> switchTab(InGameChatManager.Tab.FRIENDS));
        activity.findViewById(R.id.ig_chat_tab_groups).setOnClickListener(v -> switchTab(InGameChatManager.Tab.GROUPS));
        back.setOnClickListener(v -> { if (manager != null) { navigationVersion++; clearList(); manager.showConversations(); updateMode(); } });
        mute.setOnClickListener(v -> {
            if (manager==null || manager.getSelected()==null) return;
            String id=manager.getSelected().id; manager.setMuted(id,!manager.isMuted(id)); updateMode();
        });
        activity.findViewById(R.id.ig_chat_filters).setOnClickListener(v -> {
            if (manager==null) return;
            showDialog(new AlertDialog.Builder(activity).setTitle("Local chat filters")
                    .setMessage("Long-press a message to block its sender. Mute a conversation to suppress its unread dot. Clear all local blocks and mutes?")
                    .setNegativeButton("Cancel",null).setPositiveButton("Clear filters",(d,w)->manager.clearFilters()).create());
        });
        list.setOnItemClickListener((parent,view,position,id)->{
            if (manager!=null && manager.getTab()!=InGameChatManager.Tab.GLOBAL && manager.getSelected()==null
                    && position<conversations.size()) {
                InGameChatManager.Conversation chat=conversations.get(position);
                navigationVersion++; clearList(); manager.selectConversation(chat); updateMode();
            }
        });
        list.setOnItemLongClickListener((parent,view,position,id)->{
            if (manager==null || position>=messages.size()) return false;
            InGameChatManager.Message message=messages.get(position);
            if (message.uid.isEmpty()) return false;
            showDialog(new AlertDialog.Builder(activity).setTitle("Block sender locally?")
                    .setMessage("Messages from " + FirebaseSocialManager.displayNameWithoutTag(message.name) + " will be hidden on this device.")
                    .setNegativeButton("Cancel",null).setPositiveButton("Block",(d,w)->manager.setBlocked(message.uid,true)).create());
            return true;
        });
        activity.findViewById(R.id.ig_chat_send).setOnClickListener(v -> send());
        composer.setOnEditorActionListener((v,action,event)->{
            if (action==android.view.inputmethod.EditorInfo.IME_ACTION_SEND) { send(); return true; }
            return false;
        });
        if (manager!=null) onUnreadChanged(manager.hasUnread());
    }
    private void showDialog(AlertDialog dialog) {
        if (activeDialog != null) activeDialog.dismiss();
        activeDialog=dialog;
        dialog.setOnDismissListener(d -> { if (activeDialog == dialog) activeDialog=null; });
        dialog.show();
    }
    public boolean isOpen() { return drawer.getVisibility()==View.VISIBLE; }
    public void open() {
        navigationVersion++;
        drawer.setVisibility(View.VISIBLE); atmosphere.start();
        if (manager==null) { status.setText("Open Chats in the launcher first to set up your social identity."); composerRow.setVisibility(View.GONE); return; }
        clearList(); manager.open(); updateMode();
    }
    public void close() {
        boolean wasOpen=isOpen();
        navigationVersion++;
        if (activeDialog != null) { activeDialog.dismiss(); activeDialog=null; }
        if (manager!=null) manager.close();
        if (wasOpen) {
            composer.clearFocus();
            InputMethodManager imm=(InputMethodManager)activity.getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm!=null) imm.hideSoftInputFromWindow(composer.getWindowToken(),0);
        }
        atmosphere.stop(); drawer.setVisibility(View.GONE); clearList();
    }
    public void setEditorMode(boolean editing) { if (editing) close(); root.setVisibility(editing ? View.GONE : View.VISIBLE); }
    private void switchTab(InGameChatManager.Tab tab) {
        if (manager==null) return;
        navigationVersion++; clearList(); manager.selectTab(tab); updateMode();
    }
    private void clearList() { adapter.clear(); conversations.clear(); messages.clear(); }
    private void updateMode() {
        boolean thread=manager!=null && manager.getSelected()!=null;
        visibleThreadId=thread ? manager.getSelected().id : null;
        boolean canSend=manager!=null && (thread || manager.getTab()==InGameChatManager.Tab.GLOBAL);
        composerRow.setVisibility(canSend?View.VISIBLE:View.GONE);
        back.setVisibility(thread?View.VISIBLE:View.GONE); mute.setVisibility(thread?View.VISIBLE:View.GONE);
        if (thread) ((TextView)mute).setText(manager.isMuted(manager.getSelected().id)?"Unmute":"Mute");
        for (int id:new int[]{R.id.ig_chat_tab_global,R.id.ig_chat_tab_friends,R.id.ig_chat_tab_groups}) {
            TextView v=activity.findViewById(id);
            boolean chosen=(id==R.id.ig_chat_tab_global && manager.getTab()==InGameChatManager.Tab.GLOBAL)
                    || (id==R.id.ig_chat_tab_friends && manager.getTab()==InGameChatManager.Tab.FRIENDS)
                    || (id==R.id.ig_chat_tab_groups && manager.getTab()==InGameChatManager.Tab.GROUPS);
            v.setTextColor(chosen?Color.WHITE:0xFFB6B6BC);
            v.setBackgroundResource(chosen ? R.drawable.ingame_chat_tab_selected : android.R.color.transparent);
        }
    }
    private void send() {
        if (manager==null) return;
        String text=composer.getText().toString();
        manager.send(text, new SendResult(this, navigationVersion, text));
    }

    /** Offline RTDB writes can remain pending; never retain a destroyed Activity. */
    private static final class SendResult implements FirebaseGlobalChatManager.SimpleCallback {
        private final WeakReference<InGameChatOverlay> overlay;
        private final int version;
        private final String text;
        SendResult(InGameChatOverlay overlay, int version, String text) {
            this.overlay=new WeakReference<>(overlay); this.version=version; this.text=text;
        }
        private InGameChatOverlay current() {
            InGameChatOverlay value=overlay.get();
            return value != null && value.isOpen() && value.navigationVersion == version ? value : null;
        }
        @Override public void onSuccess() {
            InGameChatOverlay value=current();
            if (value != null && value.composer.getText().toString().equals(text)) value.composer.setText("");
        }
        @Override public void onError(@NonNull String error) {
            InGameChatOverlay value=current();
            if (value != null) value.status.setText(error);
        }
    }
    @Override public void onConversations(@NonNull List<InGameChatManager.Conversation> chats) {
        if (!isOpen()) return;
        // Membership can disappear while a thread is open; reset thread controls too.
        if (manager.getSelected()==null && visibleThreadId!=null) {
            navigationVersion++;
            updateMode();
        }
        conversations.clear(); conversations.addAll(chats); messages.clear(); adapter.clear();
        for (InGameChatManager.Conversation c:chats) adapter.add((manager.isMuted(c.id)?"🔕 ":"")+c.title);
        if (chats.isEmpty()) status.setText("No conversations yet. Create one in launcher Chats.");
    }
    @Override public void onMessages(@NonNull List<InGameChatManager.Message> items) {
        if (!isOpen()) return;
        messages.clear(); messages.addAll(items); conversations.clear(); adapter.clear();
        for (InGameChatManager.Message m:items) adapter.add(m.toString());
        if (!items.isEmpty()) list.setSelection(items.size()-1);
    }
    @Override public void onStatus(@NonNull String message) { if (isOpen()) status.setText(message); }
    public void setMenuHeader(View header) { menuHeader = header; refreshBadge(); }
    public void refreshBadge() { onUnreadChanged(manager != null && manager.hasUnread()); }
    @Override public void onUnreadChanged(boolean unread) {
        View badge=menuHeader == null ? null : menuHeader.findViewById(R.id.ig_chat_unread_dot);
        View chatButton=menuHeader == null ? null : menuHeader.findViewById(R.id.ig_chat_button);
        if (badge != null) badge.setVisibility(unread?View.VISIBLE:View.GONE);
        if (chatButton != null) chatButton.setContentDescription(unread ? "Chats. Friends or groups unread" : "Chats");
    }
}
