/*
 * discord_jni.c — Discord Rich Presence bridge for DEVIL Launcher.
 *
 * JNI layer behind net.kdt.pojavlaunch.discord.DiscordRPC. It drives the
 * Discord partner SDK (cdiscord.h / libdiscord_partner_sdk.so, consumed as a
 * Prefab package through find_package(discord_partner_sdk)):
 *
 *   nativeInit(appId)          creates a Discord_Client, sets the application
 *                              id, connects, and starts a background thread
 *                              that pumps Discord_RunCallbacks() every 500 ms
 *   nativeUpdatePresence(...)  publishes a "Playing" activity (details, state,
 *                              large image, elapsed start timestamp)
 *   nativeClearPresence()      clears the current activity
 *   nativeShutdown()           stops the callback loop and destroys the client
 *
 * One client lives per Android process: the launcher process (:launcher)
 * shows the idle menu presence, the game process (:game) shows the live
 * Minecraft session — each process initializes its own bridge through
 * DiscordRPC.init().
 */

#include <jni.h>
#include <pthread.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>
#include <android/log.h>

#include "cdiscord.h"

#define TAG "DiscordJNI"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO,  TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

/* Callback pump interval, per spec: Discord_RunCallbacks() every 500 ms. */
#define DISCORD_CALLBACK_INTERVAL_US (500 * 1000)

static Discord_Client* s_client = NULL;
static volatile int    s_running = 0;
static pthread_t       s_callback_thread;
static int             s_thread_valid = 0;

/* ── Background callback loop ────────────────────────────────────────────── */

static void* discord_callback_loop(void* arg) {
    (void) arg;
    while (s_running) {
        Discord_RunCallbacks();
        usleep(DISCORD_CALLBACK_INTERVAL_US);
    }
    return NULL;
}

/* ── Helpers ─────────────────────────────────────────────────────────────── */

/* Copy a jstring into a NUL-terminated heap string (NULL stays NULL).
 * The SDK copies string contents into the activity on set, so the caller
 * keeps ownership of this buffer and may free() it right after the call. */
static char* jstring_dup(JNIEnv* env, jstring value) {
    if (value == NULL) return NULL;
    const char* utf = (*env)->GetStringUTFChars(env, value, NULL);
    if (utf == NULL) return NULL;
    char* copy = strdup(utf);
    (*env)->ReleaseStringUTFChars(env, value, utf);
    return copy;
}

static Discord_String discord_string(char* text) {
    Discord_String s;
    s.ptr = (uint8_t*) text;
    s.size = strlen(text);
    return s;
}

/* ── JNI exports ─────────────────────────────────────────────────────────── */

/*
 * Class:     net_kdt_pojavlaunch_discord_DiscordRPC
 * Method:    nativeInit
 * Signature: (J)V
 */
JNIEXPORT void JNICALL
Java_net_kdt_pojavlaunch_discord_DiscordRPC_nativeInit(JNIEnv* env, jclass clazz, jlong appId) {
    (void) env;
    (void) clazz;

    if (s_client != NULL) {
        /* Already initialized for this process — keep the existing loop. */
        return;
    }

    Discord_Client* client = (Discord_Client*) calloc(1, sizeof(Discord_Client));
    if (client == NULL) {
        LOGE("nativeInit: out of memory");
        return;
    }

    Discord_Client_Init(client);
    Discord_Client_SetApplicationId(client, (uint64_t) appId);
    /* Kick off the connection to the Discord client. Rich presence updates
     * fail with ClientNotReady until the client has connected. */
    Discord_Client_Connect(client);
    s_client = client;

    s_running = 1;
    if (pthread_create(&s_callback_thread, NULL, discord_callback_loop, NULL) == 0) {
        s_thread_valid = 1;
    } else {
        s_running = 0;
        s_thread_valid = 0;
        LOGE("nativeInit: failed to start callback thread");
    }

    LOGI("Discord RPC initialized (appId=%lld, callback loop=%s)",
         (long long) appId, s_thread_valid ? "500ms" : "stopped");
}

/*
 * Class:     net_kdt_pojavlaunch_discord_DiscordRPC
 * Method:    nativeUpdatePresence
 * Signature: (Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;J)V
 */
JNIEXPORT void JNICALL
Java_net_kdt_pojavlaunch_discord_DiscordRPC_nativeUpdatePresence(
        JNIEnv* env, jclass clazz,
        jstring jDetails, jstring jState,
        jstring jLargeImageKey, jstring jLargeImageText,
        jlong startTimestamp) {
    (void) clazz;

    if (s_client == NULL) return;

    char* details     = jstring_dup(env, jDetails);
    char* state       = jstring_dup(env, jState);
    char* imageKey    = jstring_dup(env, jLargeImageKey);
    char* imageText   = jstring_dup(env, jLargeImageText);

    /*
     * The activity and its sub-objects are heap allocated and intentionally
     * never dropped here: the C++ wrapper (discordpp.h) hands the SDK objects
     * that die as soon as the setter / UpdateRichPresence returns, so the SDK
     * either copies the data on the spot or takes ownership of our shell —
     * freeing it ourselves would risk a double free, while leaking a few
     * dozen bytes per presence change (roughly five per app session) is
     * harmless.
     */
    Discord_Activity* activity = (Discord_Activity*) calloc(1, sizeof(Discord_Activity));
    if (activity != NULL) {
        Discord_Activity_Init(activity);
        /* Type = Playing, per spec. */
        Discord_Activity_SetType(activity, Discord_ActivityTypes_Playing);

        if (details != NULL && details[0] != '\0') {
            Discord_String s = discord_string(details);
            Discord_Activity_SetDetails(activity, &s);
        }
        if (state != NULL && state[0] != '\0') {
            Discord_String s = discord_string(state);
            Discord_Activity_SetState(activity, &s);
        }

        if ((imageKey != NULL && imageKey[0] != '\0') ||
            (imageText != NULL && imageText[0] != '\0')) {
            Discord_ActivityAssets* assets =
                    (Discord_ActivityAssets*) calloc(1, sizeof(Discord_ActivityAssets));
            if (assets != NULL) {
                Discord_ActivityAssets_Init(assets);
                if (imageKey != NULL && imageKey[0] != '\0') {
                    Discord_String s = discord_string(imageKey);
                    Discord_ActivityAssets_SetLargeImage(assets, &s);
                }
                if (imageText != NULL && imageText[0] != '\0') {
                    Discord_String s = discord_string(imageText);
                    Discord_ActivityAssets_SetLargeText(assets, &s);
                }
                Discord_Activity_SetAssets(activity, assets);
            }
        }

        if (startTimestamp > 0) {
            Discord_ActivityTimestamps* ts =
                    (Discord_ActivityTimestamps*) calloc(1, sizeof(Discord_ActivityTimestamps));
            if (ts != NULL) {
                Discord_ActivityTimestamps_Init(ts);
                Discord_ActivityTimestamps_SetStart(ts, (uint64_t) startTimestamp);
                Discord_Activity_SetTimestamps(activity, ts);
            }
        }

        /* Completion callback optional — presence is fire-and-forget here;
         * results (if any) are drained by the Discord_RunCallbacks() loop. */
        Discord_Client_UpdateRichPresence(s_client, activity, NULL, NULL, NULL);
    }

    free(details);
    free(state);
    free(imageKey);
    free(imageText);
}

/*
 * Class:     net_kdt_pojavlaunch_discord_DiscordRPC
 * Method:    nativeClearPresence
 * Signature: ()V
 */
JNIEXPORT void JNICALL
Java_net_kdt_pojavlaunch_discord_DiscordRPC_nativeClearPresence(JNIEnv* env, jclass clazz) {
    (void) env;
    (void) clazz;
    if (s_client == NULL) return;
    Discord_Client_ClearRichPresence(s_client);
}

/*
 * Class:     net_kdt_pojavlaunch_discord_DiscordRPC
 * Method:    nativeShutdown
 * Signature: ()V
 */
JNIEXPORT void JNICALL
Java_net_kdt_pojavlaunch_discord_DiscordRPC_nativeShutdown(JNIEnv* env, jclass clazz) {
    (void) env;
    (void) clazz;

    /* Stop the callback loop first so nothing pumps callbacks while the
     * client is being destroyed. */
    s_running = 0;
    if (s_thread_valid) {
        pthread_join(s_callback_thread, NULL);
        s_thread_valid = 0;
    }

    if (s_client != NULL) {
        Discord_Client_ClearRichPresence(s_client);
        Discord_Client_Drop(s_client);
        free(s_client);   /* Drop() releases the opaque payload, not the shell */
        s_client = NULL;
        LOGI("Discord RPC shut down");
    }
}
