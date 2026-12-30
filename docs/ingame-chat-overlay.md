# In-game chat overlay

`app_pojavlauncher/src/main/res/layout/overlay_ingame_chats.xml` is included in
`activity_basemain.xml`. Drawer IDs are `ig_chat_root`, `ig_chat_drawer`,
`ig_chat_atmosphere`, `ig_chat_filters`, `ig_chat_close`, `ig_chat_tab_global`,
`ig_chat_tab_friends`, `ig_chat_tab_groups`, `ig_chat_status`, `ig_chat_back`,
`ig_chat_mute`, `ig_chat_list`, `ig_chat_composer_row`, `ig_chat_composer` and
`ig_chat_send`. The side-by-side `ig_chat_button`, `ig_chat_unread_dot`, and
`ig_record_locked` now live in `view_ingame_menu_header.xml`, under
`igm_social_actions`. There are no floating chat or recording HUD buttons.
Recording opens a Coming Soon dialog and cannot launch a recording.

`InGameChatOverlay` owns the UI. `InGameChatManager.open()` calls
`attachActiveTab()`; tab and thread changes call `detachAllListeners()` before
attaching their new queries. `close()` calls `detachAllListeners()` immediately;
the activity closes it on pause/destroy. The Global tab uses `limitToLast(50)`;
the conversation index is capped at 30 and thread messages at 50. The 30 most
recent **keys**, not activity-sorted conversations, are shown; older chats
remain available in the main launcher. There is no background overlay unread
listener. Other existing launcher/game Firebase services are independent.

The dot represents only Friends/Groups entries observed locally while browsing
those tabs and not marked read, excluding muted chats, blocked senders, and the
user's own messages. It can be stale while closed or across devices. Real-time
closed-drawer unread requires a separately implemented and authenticated push
service or a persistent listener; neither is provided here.

The main launcher and overlay reuse the existing `FirebaseSocialManager` RTDB
and chat schemas. Existing legacy `d-...` DM IDs are checked first; new pairs
use `min(uid1,uid2) + "_" + max(uid1,uid2)`. No history is moved or deleted.
Older app versions use only the legacy ID and may create separate threads for new
pairs; concurrent old/new clients can also race. Legacy lookup failures abort
creation. Underscores in UIDs make the requested ID format potentially ambiguous;
the existing member validation rejects a mismatched pair rather than merging
conversations. A coordinated authenticated migration/ID encoding is needed to
eliminate these limitations. Groups reuse `chats/{id}/meta/members/{uid}` and
`chats/{id}/messages`. New DMs and groups are created in the main launcher.

Global sends use a 2.5-second per-social-UID device-local rate limit shared
between app processes. This is not a server-enforced abuse limit, cannot cover
other devices or modified clients, and needs an authenticated backend to enforce
it. In-game global messages use the default white name color to avoid an extra
Firebase read listener after the drawer closes.

Block/mute state is in account-scoped local SharedPreferences; it is not a
server-side block. Long-press a message to block its sender; mute a conversation
with its Mute button. Filters → Clear filters removes local blocks and mutes.
Blocked messages are hidden locally; GIFs are not decoded or played in the
overlay. `pref_gif_autoplay` controls launcher profile GIFs and wallpapers.

## Security and testing

The existing social UID is derived from a friend code, not Firebase Auth. The
checked-in RTDB rules permit public chat reads and do not authenticate writers
or enforce membership or rate limits. Treat all conversations as **not
private** until a trusted authenticated backend and restrictive rules are
implemented and separately authorized/deployed. No rules are changed here.
The deployed rules and current network service have not been verified. Test
input focus, controls overlap, surface stacking, lifecycle and FPS on devices;
check live send/read, unread behavior, legacy compatibility and errors against
an authorized test database before release.
