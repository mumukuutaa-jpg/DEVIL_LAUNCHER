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

/* Enum values from cdiscord.h (stable ABI). */
enum { ACTIVITY_TYPE_PLAYING = 0 };
enum { PLATFORM_ANDROID = 16 };
enum { CLIENT_STATUS_DISCONNECTED = 0, CLIENT_STATUS_CONNECTING = 1,
       CLIENT_STATUS_CONNECTED = 2, CLIENT_STATUS_READY = 3 };

/* ── Symbol table ─────────────────────────────────────────────────────────── */

static void *s_lib;

static void (*p_SetFreeThreaded)(void);
static void (*p_RunCallbacks)(void);
static void (*p_Client_Init)(DClient *);
static void (*p_Client_Drop)(DClient *);
static void (*p_Client_SetApplicationId)(DClient *, uint64_t);
static void (*p_Client_Connect)(DClient *);
static void (*p_Client_Disconnect)(DClient *);
static int  (*p_Client_GetStatus)(DClient *);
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
    RESOLVE(p_Client_Connect, "Discord_Client_Connect");
    RESOLVE(p_Client_Disconnect, "Discord_Client_Disconnect");
    RESOLVE(p_Client_GetStatus, "Discord_Client_GetStatus");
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
    return 1;
}

/* ── State ────────────────────────────────────────────────────────────────── */

static pthread_mutex_t s_lock = PTHREAD_MUTEX_INITIALIZER;
static pthread_t s_tick_thread;
static volatile int s_tick_running;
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

static void noop_free(void *ptr) {
    (void) ptr;
}

static void on_presence_updated(void *result, void *user_data) {
    (void) user_data;
    if (result != NULL && p_ClientResult_Successful(result)) {
        LOGI("rich presence update accepted");
    } else {
        LOGW("rich presence update rejected (code %d)",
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

static void apply_presence_locked(void) {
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

    /* No per-update completion callback: a no-op userData free keeps the SDK
     * from ever dereferencing a NULL function pointer. */
    p_Client_UpdateRichPresence(&s_client, &s_activity, on_presence_updated, noop_free, NULL);
    s_have_presence = 1;
}

static int is_connected(int status) {
    // Reconnecting, Disconnecting and HttpWait have higher enum values too.
    return status == CLIENT_STATUS_CONNECTED || status == CLIENT_STATUS_READY;
}

static void *tick_main(void *unused) {
    (void) unused;
    int was_connected = 0;
    time_t last_connect_attempt = time(NULL);
    while (s_tick_running) {
        p_RunCallbacks();

        pthread_mutex_lock(&s_lock);
        int status = s_inited ? p_Client_GetStatus(&s_client) : CLIENT_STATUS_DISCONNECTED;
        int connected = is_connected(status);
        if (connected) {
            // Discord may discard activity on disconnect; send our latest card again.
            if (!was_connected && s_have_presence && !s_pending_clear) s_pending_update = 1;
            if (s_pending_clear) {
                p_Client_ClearRichPresence(&s_client);
                free_presence_locked();
                s_have_presence = 0;
                s_pending_clear = 0;
                LOGI("rich presence cleared");
            } else if (s_pending_update) {
                apply_presence_locked();
                s_pending_update = 0;
                LOGI("rich presence submitted");
            }
        } else {
            if (was_connected && s_have_presence && !s_pending_clear) s_pending_update = 1;
            if (status == CLIENT_STATUS_DISCONNECTED && s_pending_update
                    && time(NULL) - last_connect_attempt >= 15) {
                // Retry a refused or dropped bind without spamming the Discord app.
                p_Client_Connect(&s_client);
                last_connect_attempt = time(NULL);
                LOGI("retrying Discord connection");
            }
        }
        was_connected = connected;
        pthread_mutex_unlock(&s_lock);

        usleep(500 * 1000);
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
    p_Assets_Init(&s_assets);
    p_Timestamps_Init(&s_timestamps);
    p_Client_SetApplicationId(&s_client, id);
    s_inited = 1;
    pthread_mutex_unlock(&s_lock);

    s_tick_running = 1;
    if (pthread_create(&s_tick_thread, NULL, tick_main, NULL) != 0) {
        LOGE("could not start Discord callback thread");
        s_tick_running = 0;
        return JNI_FALSE;
    }

    LOGI("Discord client initialised for app %llu", (unsigned long long) id);
    return JNI_TRUE;
}

/*
 * Connecting talks to the Discord app through the SDK's Java transport, which
 * binds a service using DiscordSocialSdkInit.getEngineActivity(). That Activity
 * is only available after the host has attached one, so connect is a separate,
 * explicitly gated step instead of part of nativeInit().
 */
JNIEXPORT void JNICALL
Java_net_kdt_pojavlaunch_discord_DiscordPresenceBridge_nativeConnect(
        JNIEnv *env, jclass clazz) {
    (void) env; (void) clazz;
    if (!s_inited) return;
    pthread_mutex_lock(&s_lock);
    if (p_Client_GetStatus(&s_client) == CLIENT_STATUS_DISCONNECTED) {
        p_Client_Connect(&s_client);
        LOGI("Discord client connecting");
    }
    pthread_mutex_unlock(&s_lock);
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
    if (s_have_presence) s_pending_clear = 1;
    pthread_mutex_unlock(&s_lock);
}

JNIEXPORT jboolean JNICALL
Java_net_kdt_pojavlaunch_discord_DiscordPresenceBridge_nativeIsReady(
        JNIEnv *env, jclass clazz) {
    (void) env; (void) clazz;
    if (!s_inited) return JNI_FALSE;
    pthread_mutex_lock(&s_lock);
    int ready = is_connected(p_Client_GetStatus(&s_client));
    pthread_mutex_unlock(&s_lock);
    return ready ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_net_kdt_pojavlaunch_discord_DiscordPresenceBridge_nativeShutdown(
        JNIEnv *env, jclass clazz) {
    (void) env; (void) clazz;
    if (!s_inited) return;

    s_tick_running = 0;
    if (s_tick_thread) {
        pthread_join(s_tick_thread, NULL);
        s_tick_thread = 0;
    }

    pthread_mutex_lock(&s_lock);
    if (s_have_presence) p_Client_ClearRichPresence(&s_client);
    p_Client_Disconnect(&s_client);
    p_Timestamps_Drop(&s_timestamps);
    p_Assets_Drop(&s_assets);
    p_Activity_Drop(&s_activity);
    p_Client_Drop(&s_client);
    free_presence_locked();
    s_have_presence = 0;
    s_inited = 0;
    pthread_mutex_unlock(&s_lock);
    LOGI("Discord client shut down");
}
