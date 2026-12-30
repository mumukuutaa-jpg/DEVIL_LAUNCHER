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
import java.util.ArrayList;
import java.util.List;

/** Controller for the in-activity overlay; no network work until opened. */
public final class InGameChatOverlay implements InGameChatManager.Listener {
    private final Activity activity;
    private final View root, controls, drawer, badge, composerRow, back, mute;
    private final TextView status, chatButton;
    private final EditText composer;
    private final ListView list;
    private final ArrayAdapter<String> adapter;
    private final List<InGameChatManager.Conversation> conversations=new ArrayList<>();
    private final List<InGameChatManager.Message> messages=new ArrayList<>();
    private final InGameChatManager manager;

    public InGameChatOverlay(Activity activity, String profileName) {
        this.activity=activity;
        root=activity.findViewById(R.id.ig_chat_root);
        controls=activity.findViewById(R.id.ig_chat_floating_controls);
        drawer=activity.findViewById(R.id.ig_chat_drawer);
        badge=activity.findViewById(R.id.ig_chat_unread_dot);
        chatButton=activity.findViewById(R.id.ig_chat_button);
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
        chatButton.setOnClickListener(v -> open());
        activity.findViewById(R.id.ig_chat_close).setOnClickListener(v -> close());
        activity.findViewById(R.id.ig_chat_tab_global).setOnClickListener(v -> switchTab(InGameChatManager.Tab.GLOBAL));
        activity.findViewById(R.id.ig_chat_tab_friends).setOnClickListener(v -> switchTab(InGameChatManager.Tab.FRIENDS));
        activity.findViewById(R.id.ig_chat_tab_groups).setOnClickListener(v -> switchTab(InGameChatManager.Tab.GROUPS));
        back.setOnClickListener(v -> { if (manager != null) { clearList(); manager.showConversations(); updateMode(); } });
        mute.setOnClickListener(v -> {
            if (manager==null || manager.getSelected()==null) return;
            String id=manager.getSelected().id; manager.setMuted(id,!manager.isMuted(id)); updateMode();
        });
        activity.findViewById(R.id.ig_chat_filters).setOnClickListener(v -> {
            if (manager==null) return;
            new AlertDialog.Builder(activity).setTitle("Local chat filters")
                    .setMessage("Long-press a message to block its sender. Mute a conversation to suppress its unread dot. Clear all local blocks and mutes?")
                    .setNegativeButton("Cancel",null).setPositiveButton("Clear filters",(d,w)->manager.clearFilters()).show();
        });
        list.setOnItemClickListener((parent,view,position,id)->{
            if (manager!=null && manager.getTab()!=InGameChatManager.Tab.GLOBAL && manager.getSelected()==null
                    && position<conversations.size()) {
                InGameChatManager.Conversation chat=conversations.get(position);
                clearList(); manager.selectConversation(chat); updateMode();
            }
        });
        list.setOnItemLongClickListener((parent,view,position,id)->{
            if (manager==null || position>=messages.size()) return false;
            InGameChatManager.Message message=messages.get(position);
            if (message.uid.isEmpty()) return false;
            new AlertDialog.Builder(activity).setTitle("Block sender locally?")
                    .setMessage("Messages from " + FirebaseSocialManager.displayNameWithoutTag(message.name) + " will be hidden on this device.")
                    .setNegativeButton("Cancel",null).setPositiveButton("Block",(d,w)->manager.setBlocked(message.uid,true)).show();
            return true;
        });
        activity.findViewById(R.id.ig_chat_send).setOnClickListener(v -> send());
        composer.setOnEditorActionListener((v,action,event)->{
            if (action==android.view.inputmethod.EditorInfo.IME_ACTION_SEND) { send(); return true; }
            return false;
        });
        if (manager!=null) onUnreadChanged(manager.hasUnread());
    }
    public boolean isOpen() { return drawer.getVisibility()==View.VISIBLE; }
    public void open() {
        drawer.setVisibility(View.VISIBLE); controls.setVisibility(View.GONE);
        if (manager==null) { status.setText("Open Chats in the launcher first to set up your social identity."); composerRow.setVisibility(View.GONE); return; }
        clearList(); manager.open(); updateMode();
    }
    public void close() {
        if (manager!=null) manager.close();
        composer.clearFocus();
        InputMethodManager imm=(InputMethodManager)activity.getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm!=null) imm.hideSoftInputFromWindow(composer.getWindowToken(),0);
        drawer.setVisibility(View.GONE); controls.setVisibility(View.VISIBLE); clearList();
    }
    public void setEditorMode(boolean editing) { if (editing) close(); root.setVisibility(editing ? View.GONE : View.VISIBLE); }
    private void switchTab(InGameChatManager.Tab tab) {
        if (manager==null) return;
        clearList(); manager.selectTab(tab); updateMode();
    }
    private void clearList() { adapter.clear(); conversations.clear(); messages.clear(); }
    private void updateMode() {
        boolean thread=manager!=null && manager.getSelected()!=null;
        boolean canSend=manager!=null && (thread || manager.getTab()==InGameChatManager.Tab.GLOBAL);
        composerRow.setVisibility(canSend?View.VISIBLE:View.GONE);
        back.setVisibility(thread?View.VISIBLE:View.GONE); mute.setVisibility(thread?View.VISIBLE:View.GONE);
        if (thread) ((TextView)mute).setText(manager.isMuted(manager.getSelected().id)?"Unmute":"Mute");
        for (int id:new int[]{R.id.ig_chat_tab_global,R.id.ig_chat_tab_friends,R.id.ig_chat_tab_groups}) {
            TextView v=activity.findViewById(id);
            boolean chosen=(id==R.id.ig_chat_tab_global && manager.getTab()==InGameChatManager.Tab.GLOBAL)
                    || (id==R.id.ig_chat_tab_friends && manager.getTab()==InGameChatManager.Tab.FRIENDS)
                    || (id==R.id.ig_chat_tab_groups && manager.getTab()==InGameChatManager.Tab.GROUPS);
            v.setTextColor(chosen?0xFFDC143C:Color.WHITE);
        }
    }
    private void send() {
        if (manager==null) return;
        String text=composer.getText().toString();
        manager.send(text,new FirebaseGlobalChatManager.SimpleCallback() {
            @Override public void onSuccess() { if (isOpen() && composer.getText().toString().equals(text)) composer.setText(""); }
            @Override public void onError(@NonNull String error) { if (isOpen()) status.setText(error); }
        });
    }
    @Override public void onConversations(@NonNull List<InGameChatManager.Conversation> chats) {
        if (!isOpen()) return;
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
    @Override public void onUnreadChanged(boolean unread) {
        badge.setVisibility(unread?View.VISIBLE:View.GONE);
        chatButton.setContentDescription(unread ? "Chats. Friends or groups unread" : "Chats");
    }
}
