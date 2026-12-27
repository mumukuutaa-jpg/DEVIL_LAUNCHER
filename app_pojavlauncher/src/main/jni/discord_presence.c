/**
 * Discord Rich Presence bridge for Devil Launcher Pro.
 *
 * The Discord Social SDK ships as an AAR whose Java side is only the Android
 * transport plumbing (binder client, authentication activity, foreground
 * service). The actual Rich Presence API is C-only, so this file is a thin
 * JNI shell around a handful of Discord_* symbols.
 *
 * The SDK library itself is loaded by Java (DiscordSocialSdkInit) before this
 * library is loaded, because the SDK's JNI_OnLoad needs a live JavaVM and it
 * looks up its transport classes by name. We therefore only dlopen() it to
 * resolve symbols - we never load it cold.
 *
 * Everything is best-effort: a missing symbol, a missing Discord app or an SDK
 * that refuses to connect is logged and swallowed. Rich Presence must never be
 * able to crash the launcher.
 */

#include <jni.h>
#include <dlfcn.h>
#include <pthread.h>
#include <stdint.h>
#include <stdbool.h>
#include <stdatomic.h>
#include <time.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>
#include <android/log.h>

#define LOG_TAG "DiscordPresence"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)

/* ── Minimal re-declaration of the SDK types we touch ────────────────────────
 * Deliberately not including cdiscord.h: the header lives at the repository
 * root and every struct we use is either { void* opaque; } or {ptr,size}. */

typedef struct { uint8_t *ptr; size_t size; } DString;

typedef struct { void *opaque; } DClient;
typedef struct { void *opaque; } DActivity;
typedef struct { void *opaque; } DActivityAssets;
typedef struct { void *opaque; } DActivityTimestamps;
typedef struct { void *opaque; } DActivityButton;

/* Enum values from cdiscord.h (stable ABI). */
enum { ACTIVITY_TYPE_PLAYING = 0 };
enum { PLATFORM_ANDROID = 16 };

/* ── Symbol table ─────────────────────────────────────────────────────────── */

static void *s_lib;

static void (*p_SetFreeThreaded)(void);
static void (*p_RunCallbacks)(void);
static void (*p_Client_Init)(DClient *);
static void (*p_Client_Drop)(DClient *);
static void (*p_Client_SetApplicationId)(DClient *, uint64_t);
static void (*p_Client_UpdateRichPresence)(DClient *, DActivity *, void (*)(void *, void *), void (*)(void *), void *);
static void (*p_Client_ClearRichPresence)(DClient *);
static bool (*p_ClientResult_Successful)(void *);
static int32_t (*p_ClientResult_ErrorCode)(void *);
static void (*p_Activity_Init)(DActivity *);
static void (*p_Activity_Drop)(DActivity *);
static void (*p_Activity_SetName)(DActivity *, DString);
static void (*p_Activity_SetType)(DActivity *, int);
static void (*p_Activity_SetDetails)(DActivity *, DString *);
static void (*p_Activity_SetState)(DActivity *, DString *);
static void (*p_Activity_SetAssets)(DActivity *, DActivityAssets *);
static void (*p_Activity_SetTimestamps)(DActivity *, DActivityTimestamps *);
static void (*p_Activity_SetSupportedPlatforms)(DActivity *, int);
/* Optional on older SDKs: absence must not disable the existing presence. */
static void (*p_Button_Init)(DActivityButton *);
static void (*p_Button_Drop)(DActivityButton *);
static void (*p_Button_SetLabel)(DActivityButton *, DString);
static void (*p_Button_SetUrl)(DActivityButton *, DString);
static void (*p_Activity_AddButton)(DActivity *, const DActivityButton *);
static void (*p_Assets_Init)(DActivityAssets *);
static void (*p_Assets_Drop)(DActivityAssets *);
static void (*p_Assets_SetLargeImage)(DActivityAssets *, DString *);
static void (*p_Assets_SetLargeText)(DActivityAssets *, DString *);
static void (*p_Timestamps_Init)(DActivityTimestamps *);
static void (*p_Timestamps_Drop)(DActivityTimestamps *);
static void (*p_Timestamps_SetStart)(DActivityTimestamps *, uint64_t);

#define RESOLVE(field, name)                                                   \
    do {                                                                       \
        *(void **) (&(field)) = dlsym(s_lib, name);                            \
        if ((field) == NULL) {                                                 \
            LOGE("missing SDK symbol %s", name);                               \
            return 0;                                                          \
        }                                                                      \
    } while (0)

static int resolve_symbols(void) {
    s_lib = dlopen("libdiscord_partner_sdk.so", RTLD_NOW | RTLD_NOLOAD);
    if (s_lib == NULL) {
        s_lib = dlopen("libdiscord_partner_sdk.so", RTLD_NOW);
    }
    if (s_lib == NULL) {
        LOGE("Discord SDK library not loaded: %s", dlerror());
        return 0;
    }

    RESOLVE(p_SetFreeThreaded, "Discord_SetFreeThreaded");
    RESOLVE(p_RunCallbacks, "Discord_RunCallbacks");
    RESOLVE(p_Client_Init, "Discord_Client_Init");
    RESOLVE(p_Client_Drop, "Discord_Client_Drop");
    RESOLVE(p_Client_SetApplicationId, "Discord_Client_SetApplicationId");
    RESOLVE(p_Client_UpdateRichPresence, "Discord_Client_UpdateRichPresence");
    RESOLVE(p_Client_ClearRichPresence, "Discord_Client_ClearRichPresence");
    RESOLVE(p_ClientResult_Successful, "Discord_ClientResult_Successful");
    RESOLVE(p_ClientResult_ErrorCode, "Discord_ClientResult_ErrorCode");
    RESOLVE(p_Activity_Init, "Discord_Activity_Init");
    RESOLVE(p_Activity_Drop, "Discord_Activity_Drop");
    RESOLVE(p_Activity_SetName, "Discord_Activity_SetName");
    RESOLVE(p_Activity_SetType, "Discord_Activity_SetType");
    RESOLVE(p_Activity_SetDetails, "Discord_Activity_SetDetails");
    RESOLVE(p_Activity_SetState, "Discord_Activity_SetState");
    RESOLVE(p_Activity_SetAssets, "Discord_Activity_SetAssets");
    RESOLVE(p_Activity_SetTimestamps, "Discord_Activity_SetTimestamps");
    RESOLVE(p_Activity_SetSupportedPlatforms, "Discord_Activity_SetSupportedPlatforms");
    RESOLVE(p_Assets_Init, "Discord_ActivityAssets_Init");
    RESOLVE(p_Assets_Drop, "Discord_ActivityAssets_Drop");
    RESOLVE(p_Assets_SetLargeImage, "Discord_ActivityAssets_SetLargeImage");
    RESOLVE(p_Assets_SetLargeText, "Discord_ActivityAssets_SetLargeText");
    RESOLVE(p_Timestamps_Init, "Discord_ActivityTimestamps_Init");
    RESOLVE(p_Timestamps_Drop, "Discord_ActivityTimestamps_Drop");
    RESOLVE(p_Timestamps_SetStart, "Discord_ActivityTimestamps_SetStart");
    *(void **) (&p_Button_Init) = dlsym(s_lib, "Discord_ActivityButton_Init");
    *(void **) (&p_Button_Drop) = dlsym(s_lib, "Discord_ActivityButton_Drop");
    *(void **) (&p_Button_SetLabel) = dlsym(s_lib, "Discord_ActivityButton_SetLabel");
    *(void **) (&p_Button_SetUrl) = dlsym(s_lib, "Discord_ActivityButton_SetUrl");
    *(void **) (&p_Activity_AddButton) = dlsym(s_lib, "Discord_Activity_AddButton");
    return 1;
}

/* ── State ────────────────────────────────────────────────────────────────── */

static pthread_mutex_t s_lock = PTHREAD_MUTEX_INITIALIZER;
static pthread_t s_tick_thread;
static atomic_bool s_tick_running;
static volatile int s_inited;

static DClient s_client;
static DActivity s_activity;
static DActivityAssets s_assets;
static DActivityTimestamps s_timestamps;

/* Desired presence, owned by this file (strdup'd). */
static char *s_details;
static char *s_state;
static char *s_large_image;
static char *s_large_text;
static uint64_t s_start;
static int s_pending_update;
static int s_pending_clear;
static int s_have_presence;
static int s_inflight;
static int64_t s_sent_at;
static int64_t s_retry_at;
static int64_t s_refresh_at;
/* Upper bits are a generation, low bits are 0=pending, 1=success, 2=error.
 * Invalidating the generation makes late callbacks harmless after clear/close. */
static atomic_uint_fast64_t s_callback_state;
static atomic_bool s_rpc_ready;

typedef struct { uint_fast64_t generation; } PresenceCallback;

static int64_t monotonic_seconds(void) {
    struct timespec ts;
    return clock_gettime(CLOCK_MONOTONIC, &ts) == 0 ? ts.tv_sec : 0;
}

static void invalidate_callback_locked(void) {
    uint_fast64_t old = atomic_load(&s_callback_state);
    atomic_store(&s_callback_state, ((old >> 2) + 1) << 2);
    s_inflight = 0;
}

static char *dupn(const char *s) {
    if (s == NULL || s[0] == '\0') return NULL;
    size_t n = strlen(s) + 1;
    char *out = (char *) malloc(n);
    if (out != NULL) memcpy(out, s, n);
    return out;
}

static void replace(char **dst, const char *src) {
    free(*dst);
    *dst = dupn(src);
}

static DString as_string(const char *s) {
    DString out;
    out.ptr = (uint8_t *) s;
    out.size = s == NULL ? 0 : strlen(s);
    return out;
}

/* Added once to each newly initialized activity; updates reuse the same activity.
 * This avoids accumulating duplicates during retries and periodic refreshes. */
static void configure_activity_buttons(DActivity *activity) {
    if (!p_Button_Init || !p_Button_Drop || !p_Button_SetLabel || !p_Button_SetUrl || !p_Activity_AddButton) {
        LOGW("Discord SDK does not support activity buttons; continuing without them");
        return;
    }
    static const struct { const char *label; const char *url; } buttons[] = {
        {"Join Our Discord", "https://discord.gg/RCfMabhM6H"},
        {"YouTube Channel", "https://youtube.com/@OfficialDevilclient"},
    };
    for (size_t i = 0; i < sizeof(buttons) / sizeof(buttons[0]); i++) {
        DActivityButton button;
        p_Button_Init(&button);
        p_Button_SetLabel(&button, as_string(buttons[i].label));
        p_Button_SetUrl(&button, as_string(buttons[i].url));
        p_Activity_AddButton(activity, &button);
        p_Button_Drop(&button);
    }
}

static void on_presence_updated(void *result, void *user_data) {
    PresenceCallback *callback = (PresenceCallback *) user_data;
    if (callback == NULL) return;
    int success = result != NULL && p_ClientResult_Successful(result);
    uint_fast64_t expected = callback->generation << 2;
    uint_fast64_t completed = expected | (success ? 1 : 2);
    // Callback may arrive after clear, timeout, a newer update or shutdown.
    if (atomic_compare_exchange_strong(&s_callback_state, &expected, completed)) {
        if (success) LOGI("rich presence update accepted");
        else LOGW("rich presence update rejected (code %d)",
                  result != NULL ? p_ClientResult_ErrorCode(result) : -1);
    }
}

static void free_presence_locked(void) {
    free(s_details); s_details = NULL;
    free(s_state); s_state = NULL;
    free(s_large_image); s_large_image = NULL;
    free(s_large_text); s_large_text = NULL;
    s_start = 0;
}

static int apply_presence_locked(int64_t now) {
    PresenceCallback *callback = (PresenceCallback *) malloc(sizeof(*callback));
    if (callback == NULL) return 0;
    uint_fast64_t prior = atomic_load(&s_callback_state);
    callback->generation = (prior >> 2) + 1;
    atomic_store(&s_callback_state, callback->generation << 2);
    s_inflight = 1;
    s_sent_at = now;
    DString name = as_string("Minecraft");
    DString details = as_string(s_details);
    DString state = as_string(s_state);
    DString image = as_string(s_large_image);
    DString image_text = as_string(s_large_text);

    p_Activity_SetName(&s_activity, name);
    p_Activity_SetType(&s_activity, ACTIVITY_TYPE_PLAYING);
    p_Activity_SetSupportedPlatforms(&s_activity, PLATFORM_ANDROID);
    p_Activity_SetDetails(&s_activity, s_details ? &details : NULL);
    p_Activity_SetState(&s_activity, s_state ? &state : NULL);

    if (s_large_image != NULL) {
        p_Assets_SetLargeImage(&s_assets, &image);
        if (s_large_text != NULL) p_Assets_SetLargeText(&s_assets, &image_text);
        p_Activity_SetAssets(&s_activity, &s_assets);
    } else {
        p_Activity_SetAssets(&s_activity, NULL);
    }

    if (s_start > 0) {
        p_Timestamps_SetStart(&s_timestamps, s_start);
        p_Activity_SetTimestamps(&s_activity, &s_timestamps);
    } else {
        p_Activity_SetTimestamps(&s_activity, NULL);
    }

    // Unauthenticated Android RPC: UpdateRichPresence connects to the local
    // Discord app itself. Client.Connect/GetStatus are for authenticated sessions.
    p_Client_UpdateRichPresence(&s_client, &s_activity, on_presence_updated, free, callback);
    s_have_presence = 1;
    return 1;
}

/* Called with s_lock held. Time is monotonic, in seconds. */
static void tick_locked(int64_t now) {
    if (s_pending_clear) {
        invalidate_callback_locked();
        p_Client_ClearRichPresence(&s_client);
        free_presence_locked();
        s_pending_clear = s_pending_update = s_have_presence = 0;
        s_retry_at = s_refresh_at = 0;
        atomic_store(&s_rpc_ready, false);
        return;
    }
    if (s_inflight) {
        unsigned result = atomic_load(&s_callback_state) & 3;
        if (result == 1) {
            s_inflight = 0;
            s_refresh_at = now + 120;
            atomic_store(&s_rpc_ready, true);
        } else if (result == 2 || now - s_sent_at >= 15) {
            invalidate_callback_locked();
            atomic_store(&s_rpc_ready, false);
            if (!s_pending_update) {
                s_pending_update = 1;
                s_retry_at = now + 15;
            }
        }
    }
    if (!s_inflight && s_have_presence && !s_pending_update
            && s_refresh_at > 0 && now >= s_refresh_at) {
        s_pending_update = 1;
        s_retry_at = 0;
    }
    if (!s_inflight && s_pending_update && now >= s_retry_at) {
        if (apply_presence_locked(now)) {
            s_pending_update = 0;
        } else {
            s_retry_at = now + 15;
            LOGW("could not allocate presence callback");
        }
    }
}

static void *tick_main(void *unused) {
    (void) unused;
    while (atomic_load(&s_tick_running)) {
        p_RunCallbacks();
        pthread_mutex_lock(&s_lock);
        if (s_inited) tick_locked(monotonic_seconds());
        pthread_mutex_unlock(&s_lock);
        usleep(100 * 1000);
    }
    return NULL;
}

/* ── JNI ──────────────────────────────────────────────────────────────────── */

JNIEXPORT jboolean JNICALL
Java_net_kdt_pojavlaunch_discord_DiscordPresenceBridge_nativeInit(
        JNIEnv *env, jclass clazz, jstring j_app_id, jstring j_version) {
    (void) clazz; (void) j_version;
    if (s_inited) return JNI_TRUE;

    if (!resolve_symbols()) return JNI_FALSE;

    const char *app_id = (*env)->GetStringUTFChars(env, j_app_id, NULL);
    if (app_id == NULL) return JNI_FALSE;
    uint64_t id = strtoull(app_id, NULL, 10);
    (*env)->ReleaseStringUTFChars(env, j_app_id, app_id);
    if (id == 0) {
        LOGE("Discord application id is not a number");
        return JNI_FALSE;
    }

    pthread_mutex_lock(&s_lock);
    p_SetFreeThreaded();
    p_Client_Init(&s_client);
    p_Activity_Init(&s_activity);
    configure_activity_buttons(&s_activity);
    p_Assets_Init(&s_assets);
    p_Timestamps_Init(&s_timestamps);
    p_Client_SetApplicationId(&s_client, id);
    s_inited = 1;
    pthread_mutex_unlock(&s_lock);

    atomic_store(&s_tick_running, true);
    if (pthread_create(&s_tick_thread, NULL, tick_main, NULL) != 0) {
        LOGE("could not start Discord callback thread");
        atomic_store(&s_tick_running, false);
        pthread_mutex_lock(&s_lock);
        p_Timestamps_Drop(&s_timestamps);
        p_Assets_Drop(&s_assets);
        p_Activity_Drop(&s_activity);
        p_Client_Drop(&s_client);
        s_inited = 0;
        pthread_mutex_unlock(&s_lock);
        return JNI_FALSE;
    }

    LOGI("Discord client initialised for app %llu", (unsigned long long) id);
    return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL
Java_net_kdt_pojavlaunch_discord_DiscordPresenceBridge_nativeSetPresence(
        JNIEnv *env, jclass clazz, jstring j_details, jstring j_state,
        jstring j_large_image, jstring j_large_text, jlong j_start) {
    (void) clazz;
    if (!s_inited) return JNI_FALSE;

    const char *details = j_details ? (*env)->GetStringUTFChars(env, j_details, NULL) : NULL;
    const char *state = j_state ? (*env)->GetStringUTFChars(env, j_state, NULL) : NULL;
    const char *image = j_large_image ? (*env)->GetStringUTFChars(env, j_large_image, NULL) : NULL;
    const char *image_text = j_large_text ? (*env)->GetStringUTFChars(env, j_large_text, NULL) : NULL;

    pthread_mutex_lock(&s_lock);
    replace(&s_details, details);
    replace(&s_state, state);
    replace(&s_large_image, image);
    replace(&s_large_text, image_text);
    s_start = j_start > 0 ? (uint64_t) j_start : 0;
    s_pending_update = 1;
    s_pending_clear = 0;
    s_retry_at = 0;
    pthread_mutex_unlock(&s_lock);

    if (details) (*env)->ReleaseStringUTFChars(env, j_details, details);
    if (state) (*env)->ReleaseStringUTFChars(env, j_state, state);
    if (image) (*env)->ReleaseStringUTFChars(env, j_large_image, image);
    if (image_text) (*env)->ReleaseStringUTFChars(env, j_large_text, image_text);
    return JNI_TRUE;
}

JNIEXPORT void JNICALL
Java_net_kdt_pojavlaunch_discord_DiscordPresenceBridge_nativeClear(
        JNIEnv *env, jclass clazz) {
    (void) env; (void) clazz;
    if (!s_inited) return;
    pthread_mutex_lock(&s_lock);
    s_pending_update = 0;
    s_pending_clear = 1;
    pthread_mutex_unlock(&s_lock);
}

JNIEXPORT jboolean JNICALL
Java_net_kdt_pojavlaunch_discord_DiscordPresenceBridge_nativeIsReady(
        JNIEnv *env, jclass clazz) {
    (void) env; (void) clazz;
    if (!s_inited) return JNI_FALSE;
    return atomic_load(&s_rpc_ready) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_net_kdt_pojavlaunch_discord_DiscordPresenceBridge_nativeShutdown(
        JNIEnv *env, jclass clazz) {
    (void) env; (void) clazz;
    if (!s_inited) return;

    atomic_store(&s_tick_running, false);
    if (s_tick_thread) {
        pthread_join(s_tick_thread, NULL);
        s_tick_thread = 0;
    }

    pthread_mutex_lock(&s_lock);
    invalidate_callback_locked();
    if (s_have_presence) p_Client_ClearRichPresence(&s_client);
    p_Timestamps_Drop(&s_timestamps);
    p_Assets_Drop(&s_assets);
    p_Activity_Drop(&s_activity);
    p_Client_Drop(&s_client);
    free_presence_locked();
    s_have_presence = s_pending_update = s_pending_clear = 0;
    s_retry_at = s_refresh_at = 0;
    atomic_store(&s_rpc_ready, false);
    s_inited = 0;
    pthread_mutex_unlock(&s_lock);
    LOGI("Discord client shut down");
}
