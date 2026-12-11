/*
 * discord_jni.c — Discord Rich Presence bridge for DEVIL Launcher.
 *
 * The Android Social SDK connects asynchronously. Presence is therefore kept
 * as the latest requested state and sent from the callback-pump thread only
 * after Discord_Client_Status_Ready is reached. This avoids losing the first
 * launcher/game update to ClientNotReady during startup or reconnection.
 */

#include <jni.h>
#include <pthread.h>
#include <stdint.h>
#include <stdbool.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include <unistd.h>
#include <android/log.h>

#include "cdiscord.h"

#define TAG "DiscordJNI"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO,  TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN,  TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

#define DISCORD_CALLBACK_INTERVAL_US (500 * 1000)
#define PRESENCE_RETRY_DELAY_MS 2000

typedef struct PresenceAttempt {
    uint64_t generation;
} PresenceAttempt;

static pthread_mutex_t s_state_lock = PTHREAD_MUTEX_INITIALIZER;
static Discord_Client* s_client = NULL;
static bool s_running = false;
static bool s_thread_valid = false;
static pthread_t s_callback_thread;

/* Latest request survives connection failures so it can be replayed on Ready. */
static char* s_latest_details = NULL;
static char* s_latest_state = NULL;
static char* s_latest_image_key = NULL;
static char* s_latest_image_text = NULL;
static int64_t s_latest_start_timestamp = 0;
static bool s_latest_is_clear = false;
static bool s_presence_pending = false;
static uint64_t s_presence_generation = 0;
static int64_t s_retry_after_ms = 0;

static int64_t monotonic_time_ms(void) {
    struct timespec ts;
    if (clock_gettime(CLOCK_MONOTONIC, &ts) != 0) return 0;
    return ((int64_t) ts.tv_sec * 1000) + (ts.tv_nsec / 1000000);
}

static void free_latest_presence_locked(void) {
    free(s_latest_details);
    free(s_latest_state);
    free(s_latest_image_key);
    free(s_latest_image_text);
    s_latest_details = NULL;
    s_latest_state = NULL;
    s_latest_image_key = NULL;
    s_latest_image_text = NULL;
}

/* ── SDK callbacks ──────────────────────────────────────────────────────── */

static void on_client_status_changed(Discord_Client_Status status,
                                     Discord_Client_Error error,
                                     int32_t error_detail,
                                     void* user_data) {
    (void) user_data;
    LOGI("Discord client status=%d error=%d detail=%d",
         (int) status, (int) error, (int) error_detail);

    if (status == Discord_Client_Status_Ready) {
        pthread_mutex_lock(&s_state_lock);
        if (s_client != NULL && s_presence_generation > 0) {
            s_presence_pending = true;
            s_retry_after_ms = 0;
        }
        pthread_mutex_unlock(&s_state_lock);
    }
}

static void on_presence_updated(Discord_ClientResult* result, void* user_data) {
    PresenceAttempt* attempt = (PresenceAttempt*) user_data;
    bool succeeded = result != NULL && Discord_ClientResult_Successful(result);
    if (succeeded) {
        LOGI("Discord Rich Presence update succeeded");
        return;
    }

    int type = result != NULL ? (int) Discord_ClientResult_Type(result) : -1;
    int code = result != NULL ? Discord_ClientResult_ErrorCode(result) : -1;
    LOGW("Discord Rich Presence update failed (type=%d code=%d); will retry",
         type, code);

    pthread_mutex_lock(&s_state_lock);
    if (attempt != NULL && attempt->generation == s_presence_generation && s_client != NULL) {
        s_presence_pending = true;
        s_retry_after_ms = monotonic_time_ms() + PRESENCE_RETRY_DELAY_MS;
    }
    pthread_mutex_unlock(&s_state_lock);
}

static void free_presence_attempt(void* user_data) {
    free(user_data);
}

/* Copy a Java string into a NUL-terminated heap string (NULL stays NULL). */
static char* jstring_dup(JNIEnv* env, jstring value) {
    if (value == NULL) return NULL;
    const char* utf = (*env)->GetStringUTFChars(env, value, NULL);
    if (utf == NULL) return NULL;
    char* copy = strdup(utf);
    (*env)->ReleaseStringUTFChars(env, value, utf);
    return copy;
}

static Discord_String discord_string(char* text) {
    Discord_String value;
    value.ptr = (uint8_t*) text;
    value.size = strlen(text);
    return value;
}

static void update_rich_presence(Discord_Client* client,
                                 char* details,
                                 char* state,
                                 char* image_key,
                                 char* image_text,
                                 int64_t start_timestamp,
                                 uint64_t generation) {
    Discord_Activity* activity = (Discord_Activity*) calloc(1, sizeof(Discord_Activity));
    if (activity == NULL) {
        LOGE("Could not allocate Discord activity");
        return;
    }

    Discord_Activity_Init(activity);
    Discord_Activity_SetType(activity, Discord_ActivityTypes_Playing);

    if (details != NULL && details[0] != '\0') {
        Discord_String value = discord_string(details);
        Discord_Activity_SetDetails(activity, &value);
    }
    if (state != NULL && state[0] != '\0') {
        Discord_String value = discord_string(state);
        Discord_Activity_SetState(activity, &value);
    }

    if ((image_key != NULL && image_key[0] != '\0') ||
        (image_text != NULL && image_text[0] != '\0')) {
        Discord_ActivityAssets* assets =
                (Discord_ActivityAssets*) calloc(1, sizeof(Discord_ActivityAssets));
        if (assets != NULL) {
            Discord_ActivityAssets_Init(assets);
            if (image_key != NULL && image_key[0] != '\0') {
                Discord_String value = discord_string(image_key);
                Discord_ActivityAssets_SetLargeImage(assets, &value);
            }
            if (image_text != NULL && image_text[0] != '\0') {
                Discord_String value = discord_string(image_text);
                Discord_ActivityAssets_SetLargeText(assets, &value);
            }
            Discord_Activity_SetAssets(activity, assets);
        }
    }

    if (start_timestamp > 0) {
        Discord_ActivityTimestamps* timestamps =
                (Discord_ActivityTimestamps*) calloc(1, sizeof(Discord_ActivityTimestamps));
        if (timestamps != NULL) {
            Discord_ActivityTimestamps_Init(timestamps);
            Discord_ActivityTimestamps_SetStart(timestamps, (uint64_t) start_timestamp);
            Discord_Activity_SetTimestamps(activity, timestamps);
        }
    }

    PresenceAttempt* attempt = (PresenceAttempt*) calloc(1, sizeof(PresenceAttempt));
    if (attempt == NULL) {
        LOGE("Could not allocate Discord callback state");
        /* Keep the activity alive through the asynchronous SDK request. */
        return;
    }
    attempt->generation = generation;

    /* The SDK request is asynchronous; keeping the small wrapper allocations
     * alive for the process avoids depending on ownership details in the C ABI. */
    Discord_Client_UpdateRichPresence(client, activity,
                                      on_presence_updated, free_presence_attempt, attempt);
}

/* Publish the newest request once the asynchronous client has become ready. */
static void publish_pending_presence(Discord_Client* client) {
    char* details = NULL;
    char* state = NULL;
    char* image_key = NULL;
    char* image_text = NULL;
    int64_t start_timestamp = 0;
    uint64_t generation = 0;
    bool clear = false;

    pthread_mutex_lock(&s_state_lock);
    if (s_client == NULL || !s_presence_pending || monotonic_time_ms() < s_retry_after_ms) {
        pthread_mutex_unlock(&s_state_lock);
        return;
    }

    clear = s_latest_is_clear;
    generation = s_presence_generation;
    start_timestamp = s_latest_start_timestamp;
    if (!clear) {
        details = s_latest_details != NULL ? strdup(s_latest_details) : NULL;
        state = s_latest_state != NULL ? strdup(s_latest_state) : NULL;
        image_key = s_latest_image_key != NULL ? strdup(s_latest_image_key) : NULL;
        image_text = s_latest_image_text != NULL ? strdup(s_latest_image_text) : NULL;
    }
    s_presence_pending = false;
    pthread_mutex_unlock(&s_state_lock);

    if (clear) {
        Discord_Client_ClearRichPresence(client);
        LOGI("Discord Rich Presence cleared");
    } else {
        update_rich_presence(client, details, state, image_key, image_text,
                             start_timestamp, generation);
    }

    free(details);
    free(state);
    free(image_key);
    free(image_text);
}

/* Discord requires callbacks to be pumped regularly for connection and RPC responses. */
static void* discord_callback_loop(void* arg) {
    (void) arg;
    for (;;) {
        pthread_mutex_lock(&s_state_lock);
        bool running = s_running;
        Discord_Client* client = s_client;
        pthread_mutex_unlock(&s_state_lock);

        if (!running || client == NULL) break;

        Discord_RunCallbacks();
        if (Discord_Client_GetStatus(client) == Discord_Client_Status_Ready) {
            publish_pending_presence(client);
        }
        usleep(DISCORD_CALLBACK_INTERVAL_US);
    }
    return NULL;
}

/* ── JNI entry points ───────────────────────────────────────────────────── */

JNIEXPORT jboolean JNICALL
Java_net_kdt_pojavlaunch_discord_DiscordRPC_nativeInit(JNIEnv* env, jclass clazz, jlong app_id) {
    (void) env;
    (void) clazz;
    if (app_id <= 0) {
        LOGE("nativeInit: invalid Discord application id");
        return JNI_FALSE;
    }

    pthread_mutex_lock(&s_state_lock);
    if (s_client != NULL) {
        pthread_mutex_unlock(&s_state_lock);
        return JNI_TRUE;
    }
    pthread_mutex_unlock(&s_state_lock);

    Discord_Client* client = (Discord_Client*) calloc(1, sizeof(Discord_Client));
    if (client == NULL) {
        LOGE("nativeInit: out of memory");
        return JNI_FALSE;
    }

    Discord_Client_Init(client);
    Discord_Client_SetApplicationId(client, (uint64_t) app_id);
    Discord_Client_SetStatusChangedCallback(client, on_client_status_changed, NULL, NULL);

    pthread_mutex_lock(&s_state_lock);
    s_client = client;
    s_running = true;
    s_thread_valid = false;
    pthread_mutex_unlock(&s_state_lock);

    /* Connect starts an asynchronous handshake; the pump below delivers Ready. */
    Discord_Client_Connect(client);
    if (pthread_create(&s_callback_thread, NULL, discord_callback_loop, NULL) != 0) {
        LOGE("nativeInit: failed to start callback thread");
        pthread_mutex_lock(&s_state_lock);
        s_running = false;
        s_client = NULL;
        pthread_mutex_unlock(&s_state_lock);
        Discord_Client_Disconnect(client);
        Discord_Client_Drop(client);
        free(client);
        return JNI_FALSE;
    }

    pthread_mutex_lock(&s_state_lock);
    s_thread_valid = true;
    pthread_mutex_unlock(&s_state_lock);
    LOGI("Discord RPC initialized (appId=%lld)", (long long) app_id);
    return JNI_TRUE;
}

JNIEXPORT void JNICALL
Java_net_kdt_pojavlaunch_discord_DiscordRPC_nativeUpdatePresence(
        JNIEnv* env, jclass clazz,
        jstring j_details, jstring j_state,
        jstring j_image_key, jstring j_image_text,
        jlong start_timestamp) {
    (void) clazz;

    char* details = jstring_dup(env, j_details);
    char* state = jstring_dup(env, j_state);
    char* image_key = jstring_dup(env, j_image_key);
    char* image_text = jstring_dup(env, j_image_text);

    pthread_mutex_lock(&s_state_lock);
    if (s_client == NULL || !s_running) {
        pthread_mutex_unlock(&s_state_lock);
        free(details);
        free(state);
        free(image_key);
        free(image_text);
        return;
    }

    free_latest_presence_locked();
    s_latest_details = details;
    s_latest_state = state;
    s_latest_image_key = image_key;
    s_latest_image_text = image_text;
    s_latest_start_timestamp = (int64_t) start_timestamp;
    s_latest_is_clear = false;
    s_presence_generation++;
    s_presence_pending = true;
    s_retry_after_ms = 0;
    pthread_mutex_unlock(&s_state_lock);
}

JNIEXPORT void JNICALL
Java_net_kdt_pojavlaunch_discord_DiscordRPC_nativeClearPresence(JNIEnv* env, jclass clazz) {
    (void) env;
    (void) clazz;

    pthread_mutex_lock(&s_state_lock);
    if (s_client != NULL && s_running) {
        free_latest_presence_locked();
        s_latest_start_timestamp = 0;
        s_latest_is_clear = true;
        s_presence_generation++;
        s_presence_pending = true;
        s_retry_after_ms = 0;
    }
    pthread_mutex_unlock(&s_state_lock);
}

JNIEXPORT void JNICALL
Java_net_kdt_pojavlaunch_discord_DiscordRPC_nativeShutdown(JNIEnv* env, jclass clazz) {
    (void) env;
    (void) clazz;

    pthread_mutex_lock(&s_state_lock);
    s_running = false;
    bool join_thread = s_thread_valid;
    pthread_t thread = s_callback_thread;
    pthread_mutex_unlock(&s_state_lock);

    if (join_thread) pthread_join(thread, NULL);

    pthread_mutex_lock(&s_state_lock);
    Discord_Client* client = s_client;
    s_client = NULL;
    s_thread_valid = false;
    s_presence_pending = false;
    s_latest_is_clear = false;
    s_latest_start_timestamp = 0;
    free_latest_presence_locked();
    pthread_mutex_unlock(&s_state_lock);

    if (client != NULL) {
        if (Discord_Client_GetStatus(client) == Discord_Client_Status_Ready) {
            Discord_Client_ClearRichPresence(client);
        }
        Discord_Client_Disconnect(client);
        Discord_Client_Drop(client);
        free(client);
        LOGI("Discord RPC shut down");
    }
}
