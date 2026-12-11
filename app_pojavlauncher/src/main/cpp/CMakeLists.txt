# ── DEVIL Launcher native build ─────────────────────────────────────────────
# Replaces the legacy src/main/jni/Android.mk wiring (that file is kept for
# reference only — the Gradle externalNativeBuild now points here).
#
# Builds:
#   pojavexec      core runtime (GL bridges, JVM hooks, input, JRE launcher)
#   exithook       process-exit / chmod / SDL hooks (bytehook based)
#   linkerhook     driver helper hook shim
#   pojavexec_awt   AWT bridge
#   awt_headless   fake lib preloaded by JREUtils.initJavaRuntime()
#   awt_xawt       X11-less libawt_xawt for Caciocavallo
#   discord_jni    Discord Rich Presence JNI bridge (DiscordRPC.java)
#
# Prefab packages consumed from Gradle dependencies:
#   bytehook             implementation 'com.bytedance:bytehook:1.0.9'
#   discord_partner_sdk  implementation files("discord_partner_sdk.aar")

cmake_minimum_required(VERSION 3.22.1)
project(devil_launcher LANGUAGES C)

# ── Prefab (headers + prebuilt libs exported by our AAR dependencies) ───────
find_package(bytehook REQUIRED CONFIG)
find_package(discord_partner_sdk REQUIRED CONFIG)

# ndk-build parity: LOCAL_ALLOW_UNDEFINED_SYMBOLS defaults to false, so the
# legacy build reported undefined symbols at link time. Keep that safety net
# here — a missing target_link_libraries entry fails CI instead of crashing
# at dlopen time.
add_link_options(-Wl,--no-undefined)

# ndk-build parity: the old Android.mk deleted stale copies of the fake
# libawt_headless.so from jniLibs at parse time so the packaged APK only ever
# contains the freshly built one (see "delete fake libs after linked").
file(GLOB _stale_fake_libs "${CMAKE_CURRENT_SOURCE_DIR}/../jniLibs/*/libawt_headless.so")
if(_stale_fake_libs)
    file(REMOVE ${_stale_fake_libs})
endif()

set(JNI_ROOT "${CMAKE_CURRENT_SOURCE_DIR}/../jni")

# ── pojavexec ───────────────────────────────────────────────────────────────
add_library(pojavexec SHARED
    ${JNI_ROOT}/bigcoreaffinity.c
    ${JNI_ROOT}/egl_bridge.c
    ${JNI_ROOT}/ctxbridges/loader_dlopen.c
    ${JNI_ROOT}/ctxbridges/gl_bridge.c
    ${JNI_ROOT}/ctxbridges/osm_bridge.c
    ${JNI_ROOT}/ctxbridges/egl_loader.c
    ${JNI_ROOT}/ctxbridges/osmesa_loader.c
    ${JNI_ROOT}/ctxbridges/swap_interval_no_egl.c
    ${JNI_ROOT}/environ/environ.c
    ${JNI_ROOT}/jvm_hooks/emui_iterator_fix_hook.c
    ${JNI_ROOT}/jvm_hooks/java_exec_hooks.c
    ${JNI_ROOT}/jvm_hooks/lwjgl_dlopen_hook.c
    ${JNI_ROOT}/input_bridge_v3.c
    ${JNI_ROOT}/jre_launcher.c
    ${JNI_ROOT}/utils.c
    ${JNI_ROOT}/stdio_is.c
    ${JNI_ROOT}/driver_helper/nsbypass.c
)
target_include_directories(pojavexec PRIVATE ${JNI_ROOT})
target_link_libraries(pojavexec PRIVATE dl log android)
if(ANDROID_ABI STREQUAL "arm64-v8a")
    # Matches: ifeq ($(TARGET_ARCH_ABI),arm64-v8a) LOCAL_CFLAGS += -DADRENO_POSSIBLE
    target_compile_definitions(pojavexec PRIVATE ADRENO_POSSIBLE)
endif()

# ── exithook ────────────────────────────────────────────────────────────────
add_library(exithook SHARED
    ${JNI_ROOT}/native_hooks/exit_hook.c
    ${JNI_ROOT}/native_hooks/chmod_hook.c
    ${JNI_ROOT}/native_hooks/sdl_hook.c
)
target_include_directories(exithook PRIVATE ${JNI_ROOT})
target_link_libraries(exithook PRIVATE bytehook::bytehook pojavexec dl log)

# ── linkerhook (LOCAL_LDFLAGS := -z global keeps every symbol exported) ─────
add_library(linkerhook SHARED
    ${JNI_ROOT}/driver_helper/hook.c
)
target_include_directories(linkerhook PRIVATE ${JNI_ROOT})
target_link_options(linkerhook PRIVATE "-Wl,-z,global")

# ── pojavexec_awt ───────────────────────────────────────────────────────────
add_library(pojavexec_awt SHARED
    ${JNI_ROOT}/awt_bridge.c
)
target_include_directories(pojavexec_awt PRIVATE ${JNI_ROOT})

# ── awt_headless: empty "fake lib for linker" ───────────────────────────────
# The legacy Android.mk declared this module with no sources; CMake requires at
# least one, so a no-op stub keeps it a valid (and unloadable) shared object.
# JREUtils.initJavaRuntime() dlopens it before libawt_xawt.so.
add_library(awt_headless SHARED
    ${CMAKE_CURRENT_SOURCE_DIR}/awt_headless_stub.c
)

# ── awt_xawt: libawt_xawt without X11, for Caciocavallo ─────────────────────
add_library(awt_xawt SHARED
    ${JNI_ROOT}/awt_xawt/xawt_fake.c
)
target_include_directories(awt_xawt PRIVATE ${JNI_ROOT} ${JNI_ROOT}/awt_xawt)
target_link_libraries(awt_xawt PRIVATE awt_headless)

# ── discord_jni: Discord Rich Presence bridge ───────────────────────────────
# Consumes cdiscord.h + libdiscord_partner_sdk.so through the Prefab package
# shipped in discord_partner_sdk.aar (find_package above).
add_library(discord_jni SHARED
    ${CMAKE_CURRENT_SOURCE_DIR}/discord_jni.c
)
target_link_libraries(discord_jni PRIVATE discord_partner_sdk::discord_partner_sdk log)
