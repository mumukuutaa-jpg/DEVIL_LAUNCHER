package net.kdt.pojavlaunch.tasks;


import static net.kdt.pojavlaunch.Architecture.archAsString;
import static net.kdt.pojavlaunch.Architecture.archAsStringAndroid;
import static net.kdt.pojavlaunch.Architecture.getDeviceArchitecture;
import static net.kdt.pojavlaunch.PojavApplication.sExecutorService;

import android.content.Context;
import android.content.res.AssetManager;
import android.util.Log;

import com.kdt.mcgui.ProgressLayout;

import net.kdt.pojavlaunch.Architecture;
import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.multirt.MultiRTUtils;

import org.apache.commons.io.FileUtils;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.CompletableFuture;

public class AsyncAssetManager {

    private AsyncAssetManager(){}

    /**
     * Attempt to install the java 8 runtime, if necessary
     * @param am App context
     */
    public static void unpackRuntime(AssetManager am) {
        /* Check if JRE is included */
        String rt_version = null;
        String current_rt_version = MultiRTUtils.readInternalRuntimeVersion("Internal");
        try {
            rt_version = Tools.read(am.open("components/jre/version"));
        } catch (IOException e) {
            Log.e("JREAuto", "JRE was not included on this APK.", e);
        }
        String exactJREName = MultiRTUtils.getExactJreName(8);
        if(current_rt_version == null && exactJREName != null && !exactJREName.equals("Internal")/*this clause is for when the internal runtime is goofed*/) return;
        if(rt_version == null) return;
        if(rt_version.equals(current_rt_version)) return;

        // Install the runtime in an async manner, hope for the best
        String finalRt_version = rt_version;
        sExecutorService.execute(() -> {

            try {
                MultiRTUtils.installRuntimeNamedBinpack(
                        am.open("components/jre/universal.tar.xz"),
                        am.open("components/jre/bin-" + archAsString(Tools.DEVICE_ARCHITECTURE) + ".tar.xz"),
                        "Internal", finalRt_version);
                MultiRTUtils.postPrepare("Internal");
            }catch (IOException e) {
                Log.e("JREAuto", "Internal JRE unpack failed", e);
            }
        });
    }

    /** Unpack single files, with no regard to version tracking */
    public static void unpackSingleFiles(Context ctx){
        ProgressLayout.setProgress(ProgressLayout.EXTRACT_SINGLE_FILES, 0);
        sExecutorService.execute(() -> {
            try {
                // Minecraft owns options.txt and its graphics defaults. Never seed
                // launcher-chosen render/FPS/VSync/quality values into a new profile.
                File defaultCtrlFile = new File(Tools.CTRLMAP_PATH, "default.json");
                boolean overwriteDefaultCtrl = !defaultCtrlFile.exists();
                if (!overwriteDefaultCtrl) {
                    try {
                        String existing = Tools.read(defaultCtrlFile);
                        // Upgrade untouched legacy default layout (had the old "login " macro key)
                        // to Devil Launcher Pro's ergonomic touch controls once, preserving user layouts.
                        if (existing != null && existing.contains("\"name\": \"login \"")) {
                            overwriteDefaultCtrl = true;
                        }
                    } catch (IOException ignored) {}
                }
                Tools.copyAssetFile(ctx, "default.json", Tools.CTRLMAP_PATH, overwriteDefaultCtrl);

                Tools.copyAssetFile(ctx, "launcher_profiles.json", Tools.DIR_GAME_NEW, false);
                Tools.copyAssetFile(ctx,"resolv.conf",Tools.DIR_DATA, false);
            } catch (IOException e) {
                Log.e("AsyncAssetManager", "Failed to unpack critical components !");
            }
            ProgressLayout.clearProgress(ProgressLayout.EXTRACT_SINGLE_FILES);
        });
    }

    public static void unpackComponents(Context ctx){
        ProgressLayout.setProgress(ProgressLayout.EXTRACT_COMPONENTS, 0);
        sExecutorService.execute(() -> {
            try {
                CompletableFuture<?>[] futures = new CompletableFuture<?>[]{
                        CompletableFuture.runAsync(() -> { try { unpackComponent(ctx, "caciocavallo", false); } catch (IOException e) { throw new RuntimeException(e); } }, sExecutorService),
                        CompletableFuture.runAsync(() -> { try { unpackComponent(ctx, "caciocavallo17", false); } catch (IOException e) { throw new RuntimeException(e); } }, sExecutorService),
                        CompletableFuture.runAsync(() -> { try { unpackLwjglNatives(ctx); } catch (IOException e) { throw new RuntimeException(e); } }, sExecutorService),
                        CompletableFuture.runAsync(() -> { try { unpackComponent(ctx, "lwjgl3/3.3.3", false); } catch (IOException e) { throw new RuntimeException(e); } }, sExecutorService),
                        CompletableFuture.runAsync(() -> { try { unpackComponent(ctx, "lwjgl3/3.4.1", false); } catch (IOException e) { throw new RuntimeException(e); } }, sExecutorService),
                        CompletableFuture.runAsync(() -> { try { unpackComponent(ctx, "security", true); } catch (IOException e) { throw new RuntimeException(e); } }, sExecutorService),
                        CompletableFuture.runAsync(() -> { try { unpackComponent(ctx, "arc_dns_injector", true); } catch (IOException e) { throw new RuntimeException(e); } }, sExecutorService),
                        CompletableFuture.runAsync(() -> { try { unpackComponent(ctx, "methods_injector_agent", true); } catch (IOException e) { throw new RuntimeException(e); } }, sExecutorService),
                        CompletableFuture.runAsync(() -> { try { unpackComponent(ctx, "forge_installer", true); } catch (IOException e) { throw new RuntimeException(e); } }, sExecutorService),
                        CompletableFuture.runAsync(() -> { try { unpackComponent(ctx, "authlib-injector", true); } catch (IOException e) { throw new RuntimeException(e); } }, sExecutorService),
                };
                CompletableFuture.allOf(futures).join();
            } catch (Exception e) {
                Log.e("AsyncAssetManager", "Failed to unpack components !",e );
            }
            ProgressLayout.clearProgress(ProgressLayout.EXTRACT_COMPONENTS);
        });
    }
    /**
     * Synchronously guarantees LWJGL native libraries for this device ABI are extracted
     * under {@code Tools.DIR_DATA/lwjgl-<ver>-natives/<arch>}. Safe to call from both
     * background startup unpacking and right before launching Minecraft.
     */
    public static synchronized void ensureLwjglNatives(Context ctx) throws IOException {
        unpackLwjglNatives(ctx);
    }

    /**
     * Synchronously guarantees LWJGL natives, LWJGL bridge JARs, Caciocavallo,
     * log4j security patches, and mod-compatibility agents are extracted before
     * booting Minecraft (prevents fast-launch crashes with mods when startup
     * background unpacking is still running).
     */
    public static synchronized void ensureRuntimeComponents(Context ctx) throws IOException {
        unpackLwjglNatives(ctx);
        String[] externalComponents = {"caciocavallo", "caciocavallo17", "lwjgl3/3.3.3", "lwjgl3/3.4.1"};
        for (String comp : externalComponents) {
            try {
                unpackComponent(ctx, comp, false);
            } catch (IOException e) {
                Log.w("AsyncAssetManager", "Failed to verify component " + comp, e);
            }
        }
        String[] privateComponents = {"security", "arc_dns_injector", "methods_injector_agent", "forge_installer", "authlib-injector"};
        for (String comp : privateComponents) {
            try {
                unpackComponent(ctx, comp, true);
            } catch (IOException e) {
                Log.w("AsyncAssetManager", "Failed to verify private component " + comp, e);
            }
        }
    }

    private static synchronized void unpackLwjglNatives(Context ctx) throws IOException {
        AssetManager am = ctx.getAssets();
        String rootDir = Tools.DIR_DATA;
        String sArch = archAsStringAndroid(getDeviceArchitecture());

        String[] lwjglVersions = {"3.3.3", "3.4.1"};
        for (String lwjglVer : lwjglVersions) {
            String pathToLwjglNatives = String.format("lwjgl-%s-natives/", lwjglVer) + sArch;
            File nativesTargetDir = new File(rootDir, pathToLwjglNatives);
            // Dedicated version marker inside the private natives dir so we never race with
            // unpackComponent("lwjgl3/" + lwjglVer) deleting/writing the external jar folder.
            File versionFile = new File(nativesTargetDir, ".version");

            String expectedVersion = null;
            try (InputStream is = am.open("components/lwjgl3/" + lwjglVer + "/version")) {
                expectedVersion = Tools.read(is);
            }

            boolean shouldUpdate = true;
            if (expectedVersion != null && versionFile.isFile()) {
                try (FileInputStream fis = new FileInputStream(versionFile)) {
                    String installedVersion = Tools.read(fis);
                    if (expectedVersion.equals(installedVersion)) {
                        shouldUpdate = false;
                    }
                }
            }

            // Validate that essential .so files actually exist and are non-empty.
            if (!shouldUpdate) {
                File sentinelLwjgl = new File(nativesTargetDir, "liblwjgl.so");
                File sentinelFreetype = new File(nativesTargetDir, "libfreetype.so");
                if (!nativesTargetDir.isDirectory()
                        || !sentinelLwjgl.isFile() || sentinelLwjgl.length() == 0
                        || !sentinelFreetype.isFile() || sentinelFreetype.length() == 0) {
                    Log.w("UnpackLwjgl", lwjglVer + " natives directory is missing or corrupt, forcing re-extraction...");
                    shouldUpdate = true;
                }
            }

            if (shouldUpdate) {
                Log.i("UnpackLwjgl", lwjglVer + " natives missing or outdated, unpacking for " + sArch + "...");
                String[] fileList = am.list("components/" + pathToLwjglNatives);
                if (fileList == null || fileList.length == 0) {
                    Log.e("UnpackLwjgl", "APK is missing asset directory components/" + pathToLwjglNatives);
                    continue;
                }
                int copiedCount = 0;
                for (String fileName : fileList) {
                    if (fileName == null || fileName.isEmpty()) continue;
                    Tools.copyAssetFile(ctx, "components/" + pathToLwjglNatives + "/" + fileName,
                            nativesTargetDir.getAbsolutePath(), true);
                    File outFile = new File(nativesTargetDir, fileName);
                    if (outFile.isFile()) {
                        outFile.setReadable(true, false);
                        if (fileName.endsWith(".so")) {
                            outFile.setExecutable(true, false);
                        }
                        copiedCount++;
                    }
                }
                if (copiedCount > 0 && expectedVersion != null) {
                    try {
                        FileUtils.writeStringToFile(versionFile, expectedVersion, "UTF-8");
                    } catch (IOException e) {
                        Log.w("UnpackLwjgl", "Failed to write version marker for " + lwjglVer, e);
                    }
                }
            } else {
                Log.i("UnpackLwjgl", lwjglVer + " natives up-to-date (" + sArch + ").");
            }
        }
    }

    private static void unpackComponent(Context ctx, String component, boolean privateDirectory) throws IOException {
        AssetManager am = ctx.getAssets();
        String rootDir = privateDirectory ? Tools.DIR_DATA : Tools.DIR_GAME_HOME;

        File versionFile = new File(rootDir + "/" + component + "/version");
        try (InputStream is = am.open("components/" + component + "/version")) {
            if (!versionFile.exists()) {
                if (versionFile.getParentFile().exists() && versionFile.getParentFile().isDirectory()) {
                    FileUtils.deleteDirectory(versionFile.getParentFile());
                }
                versionFile.getParentFile().mkdir();

                Log.i("UnpackPrep", component + ": Pack was installed manually, or does not exist, unpacking new...");
                String[] fileList = am.list("components/" + component);
                for (String s : fileList) {
                    Tools.copyAssetFile(ctx, "components/" + component + "/" + s, rootDir + "/" + component, true);
                }
            } else {
                try (FileInputStream fis = new FileInputStream(versionFile)) {
                    String release1 = Tools.read(is);
                    String release2 = Tools.read(fis);
                    if (!release1.equals(release2)) {
                        if (versionFile.getParentFile().exists() && versionFile.getParentFile().isDirectory()) {
                            FileUtils.deleteDirectory(versionFile.getParentFile());
                        }
                        versionFile.getParentFile().mkdir();

                        String[] fileList = am.list("components/" + component);
                        for (String fileName : fileList) {
                            Tools.copyAssetFile(ctx, "components/" + component + "/" + fileName, rootDir + "/" + component, true);
                        }
                    } else {
                        Log.i("UnpackPrep", component + ": Pack is up-to-date with the launcher, continuing...");
                    }
                }
            }
        }
    }
}
