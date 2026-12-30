package net.kdt.pojavlaunch.ingamechat;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.Query;
import com.google.firebase.database.ValueEventListener;
import net.kdt.pojavlaunch.remote.FirebaseChatManager;
import net.kdt.pojavlaunch.remote.FirebaseGlobalChatManager;
import net.kdt.pojavlaunch.remote.FirebaseSocialManager;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** One active tab or thread at a time. No Firebase subscriptions while closed. */
public final class InGameChatManager {
    public enum Tab { GLOBAL, FRIENDS, GROUPS }
    public interface Listener {
        void onConversations(@NonNull List<Conversation> conversations);
        void onMessages(@NonNull List<Message> messages);
        void onStatus(@NonNull String message);
        void onUnreadChanged(boolean unread);
    }
    public static final class Conversation {
        public String id, title, otherUid, lastSenderUid;
        public boolean group;
        public long lastAt;
    }
    public static final class Message {
        public String uid, name, text;
        public Message(String uid, String name, String text) { this.uid=uid; this.name=name; this.text=text; }
        @Override public String toString() {
            return FirebaseSocialManager.displayNameWithoutTag(name) + ": " + text;
        }
    }
    private final FirebaseSocialManager.Identity self;
    private final SharedPreferences prefs;
    private final Listener listener;
    private final Map<Query, ValueEventListener> listeners = new HashMap<>();
    private final Map<String, Query> metaQueries = new HashMap<>();
    private final Map<String, Conversation> chats = new HashMap<>();
    private Tab tab = Tab.GLOBAL;
    private Conversation selected;
    private boolean open;
    private boolean threadVerified, threadMessagesLoaded;
    private long threadLastAt;
    private DataSnapshot pendingMessages;
    private int generation;

    public InGameChatManager(Context context, FirebaseSocialManager.Identity self, Listener listener) {
        this.self=self; this.listener=listener;
        prefs=context.getApplicationContext().getSharedPreferences("ingame_chat_" + self.uid, Context.MODE_PRIVATE);
    }
    public Tab getTab() { return tab; }
    @Nullable public Conversation getSelected() { return selected; }
    public boolean isOpen() { return open; }
    public void open() { if (!open) { open=true; attachActiveTab(); } }
    public void selectTab(Tab newTab) { tab=newTab; selected=null; if (open) attachActiveTab(); }
    public void selectConversation(Conversation chat) {
        if (!open || chat == null) return;
        selected=chat;
        attachActiveTab();
    }
    public void showConversations() { selected=null; if (open) attachActiveTab(); }
    public void close() { open=false; detachAllListeners(); }

    /** Cancels every query, including bounded per-chat metadata subscriptions. */
    public void detachAllListeners() {
        generation++;
        for (Map.Entry<Query, ValueEventListener> entry : new HashMap<>(listeners).entrySet())
            entry.getKey().removeEventListener(entry.getValue());
        listeners.clear(); metaQueries.clear(); chats.clear();
        threadVerified=false; threadMessagesLoaded=false; threadLastAt=0; pendingMessages=null;
    }
    /** Called only while open; switching tabs/threads first detaches the previous listeners. */
    public void attachActiveTab() {
        detachAllListeners();
        if (!open) return;
        final int token=generation;
        if (tab == Tab.GLOBAL) {
            listener.onStatus("Global chat · last 50 messages");
            Query q=FirebaseSocialManager.db().getReference("global_chat/messages").limitToLast(50);
            listen(q, token, snapshot -> publishMessages(snapshot, true));
        } else if (selected != null) {
            final Conversation conversation=selected;
            listener.onStatus(conversation.title + " · text and emoji only");
            Query meta=FirebaseSocialManager.db().getReference("chats").child(conversation.id).child("meta");
            listen(meta, token, snapshot -> {
                Conversation current=parseConversation(conversation.id, snapshot);
                if (current == null || current.group != conversation.group) {
                    selected=null; attachActiveTab(); listener.onStatus("Chat unavailable or membership removed.");
                } else {
                    selected=current;
                    threadVerified=true;
                    if (pendingMessages != null) {
                        DataSnapshot pending=pendingMessages; pendingMessages=null;
                        publishMessages(pending, false);
                    }
                    if (threadMessagesLoaded) markRead(current, threadLastAt);
                }
            });
            Query messages=FirebaseSocialManager.db().getReference("chats").child(conversation.id).child("messages").limitToLast(50);
            listen(messages, token, snapshot -> {
                threadMessagesLoaded=true;
                threadLastAt=0;
                for (DataSnapshot child:snapshot.getChildren()) threadLastAt=Math.max(threadLastAt,num(child,"createdAt"));
                if (threadVerified) { publishMessages(snapshot, false); markRead(selected, threadLastAt); }
                else pendingMessages=snapshot;
            });
        } else {
            listener.onStatus(tab == Tab.FRIENDS ? "Choose an existing DM" : "Choose an existing group");
            Query index=FirebaseSocialManager.db().getReference("userChats").child(self.uid).limitToLast(30);
            listen(index, token, snapshot -> syncIndex(snapshot, token));
        }
    }
    private interface SnapshotConsumer { void accept(DataSnapshot snapshot); }
    private void listen(Query q, int token, SnapshotConsumer consumer) {
        ValueEventListener value = new ValueEventListener() {
            @Override public void onDataChange(@NonNull DataSnapshot snapshot) {
                if (open && token == generation) consumer.accept(snapshot);
            }
            @Override public void onCancelled(@NonNull DatabaseError error) {
                if (open && token == generation) {
                    detachAllListeners();
                    listener.onStatus("Chat unavailable: " + error.getMessage());
                }
            }
        };
        listeners.put(q, value); q.addValueEventListener(value);
    }
    private void syncIndex(DataSnapshot snapshot, int token) {
        Set<String> ids=new HashSet<>();
        for (DataSnapshot child:snapshot.getChildren())
            if (Boolean.TRUE.equals(child.getValue()) && child.getKey()!=null) ids.add(child.getKey());
        for (String id:new HashSet<>(metaQueries.keySet())) {
            if (!ids.contains(id)) {
                Query q=metaQueries.remove(id); ValueEventListener l=listeners.remove(q);
                if (l!=null) q.removeEventListener(l); chats.remove(id); forgetUnread(id);
            }
        }
        for (String id:ids) if (!metaQueries.containsKey(id)) {
            Query q=FirebaseSocialManager.db().getReference("chats").child(id).child("meta");
            metaQueries.put(id,q);
            listen(q,token,meta -> {
                Conversation c=parseConversation(id,meta);
                if (c == null) { chats.remove(id); forgetUnread(id); }
                else if (c.group != (tab == Tab.GROUPS)) chats.remove(id);
                else { chats.put(id,c); observeUnread(c); }
                publishConversations();
            });
        }
        publishConversations();
    }
    @Nullable private Conversation parseConversation(String id, DataSnapshot meta) {
        if (!meta.exists() || !meta.child("members").child(self.uid).exists()) return null;
        String type=str(meta,"type");
        if (!"direct".equals(type) && !"group".equals(type)) return null;
        Conversation c=new Conversation(); c.id=id; c.group="group".equals(type);
        c.lastAt=num(meta,"lastAt"); c.lastSenderUid=str(meta,"lastSenderUid");
        c.title=str(meta,"title"); c.otherUid="";
        if (!c.group) {
            for (DataSnapshot member:meta.child("members").getChildren()) {
                if (member.getKey()!=null && !self.uid.equals(member.getKey())) {
                    c.otherUid=member.getKey(); c.title=str(member,"displayName"); break;
                }
            }
            if (TextUtils.isEmpty(c.otherUid)) return null;
        }
        c.title=FirebaseSocialManager.displayNameWithoutTag(c.title);
        if (TextUtils.isEmpty(c.title)) c.title=c.group ? "Group" : "Friend";
        return c;
    }
    private void publishConversations() {
        List<Conversation> out=new ArrayList<>(chats.values());
        Collections.sort(out,(a,b)->Long.compare(b.lastAt,a.lastAt));
        listener.onConversations(out);
    }
    private void publishMessages(DataSnapshot snapshot, boolean global) {
        List<Message> out=new ArrayList<>();
        for (DataSnapshot child:snapshot.getChildren()) {
            String uid=str(child,"senderUid"); if (global && uid.isEmpty()) uid=str(child,"uid");
            String text=str(child,"text");
            if (!text.isEmpty() && !isBlocked(uid)) {
                String name=str(child,"senderName"); if (name.isEmpty()) name="Player";
                out.add(new Message(uid,name,text));
            }
        }
        listener.onMessages(out);
    }
    public void send(String text, FirebaseGlobalChatManager.SimpleCallback callback) {
        if (!open || TextUtils.isEmpty(text == null ? "" : text.trim())) { callback.onError("Type a message first."); return; }
        if (tab==Tab.GLOBAL) { FirebaseGlobalChatManager.sendMessageInGame(self,text,callback); return; }
        if (selected==null) { callback.onError("Select a conversation first."); return; }
        if (!threadVerified) { callback.onError("Waiting to verify chat membership."); return; }
        if (!selected.group && isBlocked(selected.otherUid)) { callback.onError("Unblock this friend before sending."); return; }
        FirebaseChatManager.sendMessage(self,selected.id,text,new SendCallback(callback));
    }

    /** A pending Firebase write must not retain the manager and activity while offline. */
    private static final class SendCallback implements FirebaseSocialManager.SimpleCallback {
        private final FirebaseGlobalChatManager.SimpleCallback callback;
        SendCallback(FirebaseGlobalChatManager.SimpleCallback callback) { this.callback=callback; }
        @Override public void onSuccess() { callback.onSuccess(); }
        @Override public void onError(@NonNull String error) { callback.onError(error); }
    }
    public boolean isBlocked(String uid) { return uid!=null && !uid.isEmpty() && prefs.getBoolean("block_"+uid,false); }
    public boolean isMuted(String id) { return prefs.getBoolean("mute_"+id,false); }
    public void setBlocked(String uid, boolean blocked) {
        if (uid==null || uid.isEmpty() || uid.equals(self.uid)) return;
        prefs.edit().putBoolean("block_"+uid,blocked).apply();
        listener.onUnreadChanged(hasUnread());
        if (open) attachActiveTab();
    }
    public void setMuted(String id, boolean muted) {
        if (id==null || id.isEmpty()) return;
        prefs.edit().putBoolean("mute_"+id,muted).apply();
        listener.onUnreadChanged(hasUnread());
    }
    public void clearFilters() {
        SharedPreferences.Editor e=prefs.edit();
        for (String key:prefs.getAll().keySet()) if (key.startsWith("block_") || key.startsWith("mute_")) e.remove(key);
        e.apply(); if (open) attachActiveTab(); listener.onUnreadChanged(hasUnread());
    }
    private void observeUnread(Conversation c) {
        prefs.edit().putLong("latest_"+c.id,c.lastAt).putString("sender_"+c.id,c.lastSenderUid).apply();
        listener.onUnreadChanged(hasUnread());
    }
    private void markRead(Conversation c, long loadedAt) {
        long readAt=Math.min(c.lastAt, loadedAt);
        if (readAt>prefs.getLong("seen_"+c.id,0L)) prefs.edit().putLong("seen_"+c.id,readAt).apply();
        listener.onUnreadChanged(hasUnread());
    }
    private void forgetUnread(String id) {
        prefs.edit().remove("latest_"+id).remove("seen_"+id).remove("sender_"+id).apply();
        listener.onUnreadChanged(hasUnread());
    }
    /** A local cache, not a live or cross-device unread service. */
    public boolean hasUnread() {
        for (Map.Entry<String, ?> entry:prefs.getAll().entrySet()) {
            String key=entry.getKey(); if (!key.startsWith("latest_") || !(entry.getValue() instanceof Long)) continue;
            String id=key.substring(7); String sender=prefs.getString("sender_"+id,"");
            if (!TextUtils.isEmpty(sender) && !isMuted(id) && !isBlocked(sender) && !self.uid.equals(sender)
                    && (Long)entry.getValue()>prefs.getLong("seen_"+id,0L)) return true;
        }
        return false;
    }
    private static String str(DataSnapshot s,String key) { Object v=s.child(key).getValue(); return v==null ? "" : String.valueOf(v); }
    private static long num(DataSnapshot s,String key) { Object v=s.child(key).getValue(); return v instanceof Number ? ((Number)v).longValue() : 0L; }
}
