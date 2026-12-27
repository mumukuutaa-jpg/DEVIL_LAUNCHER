/* Host-side regression test: no Discord app or authenticated SDK session required. */
#include <assert.h>
#include <stdio.h>
#include "../../main/jni/discord_presence.c"

typedef struct { char label[64]; char url[128]; } TestButton;
static TestButton temporary_button, added_buttons[2];
static int button_count, button_drops;
static void button_init(DActivityButton *button) {
    memset(&temporary_button, 0, sizeof(temporary_button));
    button->opaque = &temporary_button;
}
static void button_drop(DActivityButton *button) { (void) button; button_drops++; }
static void button_label(DActivityButton *button, DString value) {
    TestButton *b = (TestButton *) button->opaque;
    assert(value.size < sizeof(b->label)); memcpy(b->label, value.ptr, value.size); b->label[value.size] = 0;
}
static void button_url(DActivityButton *button, DString value) {
    TestButton *b = (TestButton *) button->opaque;
    assert(value.size < sizeof(b->url)); memcpy(b->url, value.ptr, value.size); b->url[value.size] = 0;
}
static void add_button(DActivity *activity, const DActivityButton *button) {
    (void) activity; assert(button_count < 2); added_buttons[button_count++] = *(TestButton *) button->opaque;
}
static int calls, clears;
static void (*saved_cb)(void *, void *);
static void (*saved_free)(void *);
static void *saved_data;
static void set_name(DActivity *a, DString b) {(void)a; (void)b;}
static void set_int(DActivity *a, int b) {(void)a; (void)b;}
static void set_string(DActivity *a, DString *b) {(void)a; (void)b;}
static void set_assets(DActivity *a, DActivityAssets *b) {(void)a; (void)b;}
static void set_times(DActivity *a, DActivityTimestamps *b) {(void)a; (void)b;}
static void asset_string(DActivityAssets *a, DString *b) {(void)a; (void)b;}
static void set_start(DActivityTimestamps *a, uint64_t b) {(void)a; (void)b;}
static bool result_success(void *result) {return *(int *)result != 0;}
static int32_t result_code(void *result) {(void)result; return 42;}
static void mock_clear(DClient *client) {(void)client; clears++;}
static void mock_update(DClient *client, DActivity *activity, void (*cb)(void *,void *),
                        void (*free_fn)(void *), void *data) {
    (void)client; (void)activity;
    assert(saved_cb == NULL); calls++;
    saved_cb = cb; saved_free = free_fn; saved_data = data;
}
static void reply(int success) {
    assert(saved_cb != NULL);
    void (*cb)(void *,void *) = saved_cb; void (*free_fn)(void *) = saved_free;
    void *data = saved_data;
    saved_cb = NULL; saved_free = NULL; saved_data = NULL;
    cb(&success, data); free_fn(data);
}
int main(void) {
    /* Missing optional symbols must leave the existing presence usable. */
    configure_activity_buttons(&s_activity); assert(button_count == 0);
    p_Button_Init = button_init; p_Button_Drop = button_drop;
    p_Button_SetLabel = button_label; p_Button_SetUrl = button_url; p_Activity_AddButton = add_button;
    configure_activity_buttons(&s_activity);
    assert(button_count == 2 && button_drops == 2);
    assert(strcmp(added_buttons[0].label, "Join Our Discord") == 0);
    assert(strcmp(added_buttons[0].url, "https://discord.gg/RCfMabhM6H") == 0);
    assert(strcmp(added_buttons[1].label, "YouTube Channel") == 0);
    assert(strcmp(added_buttons[1].url, "https://youtube.com/@OfficialDevilclient") == 0);
    p_Activity_SetName = set_name; p_Activity_SetType = set_int;
    p_Activity_SetSupportedPlatforms = set_int; p_Activity_SetDetails = set_string;
    p_Activity_SetState = set_string; p_Activity_SetAssets = set_assets;
    p_Activity_SetTimestamps = set_times; p_Assets_SetLargeImage = asset_string;
    p_Assets_SetLargeText = asset_string; p_Timestamps_SetStart = set_start;
    p_Client_UpdateRichPresence = mock_update; p_Client_ClearRichPresence = mock_clear;
    p_ClientResult_Successful = result_success; p_ClientResult_ErrorCode = result_code;
    s_details = dupn("Playing Minecraft"); s_state = dupn("Vanilla");
    s_pending_update = 1;
    /* Sending must not depend on authenticated Client.GetStatus/Connect. */
    tick_locked(1); assert(calls == 1 && s_inflight);
    reply(0); tick_locked(2); assert(!atomic_load(&s_rpc_ready));
    tick_locked(16); assert(calls == 1);
    tick_locked(17); assert(calls == 2);
    reply(1); tick_locked(18); assert(atomic_load(&s_rpc_ready));
    tick_locked(137); assert(calls == 2);
    tick_locked(138); assert(calls == 3); /* Recover from a restarted Discord app. */
    s_pending_clear = 1; tick_locked(139); assert(clears == 1);
    assert(!atomic_load(&s_rpc_ready));
    reply(1); tick_locked(140); assert(!atomic_load(&s_rpc_ready) && calls == 3);
    assert(!s_pending_update && s_details == NULL);

    // A newer card received while an older update is in flight is not lost.
    s_details = dupn("new game"); s_pending_update = 1; s_retry_at = 0;
    tick_locked(141); assert(calls == 4);
    s_pending_update = 1;
    reply(0); tick_locked(142); assert(calls == 5);
    reply(1); tick_locked(143); assert(atomic_load(&s_rpc_ready));
    s_pending_clear = 1; tick_locked(144);
    assert(button_count == 2); /* retry/refresh never append duplicates */
    puts("Discord RPC buttons, retry, refresh and stale callback tests passed");
    return 0;
}
