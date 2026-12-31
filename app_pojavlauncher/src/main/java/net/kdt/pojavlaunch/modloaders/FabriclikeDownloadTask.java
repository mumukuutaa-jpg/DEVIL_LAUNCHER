package net.kdt.pojavlaunch.modloaders;

import com.kdt.mcgui.ProgressLayout;

import net.kdt.pojavlaunch.R;
import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.prefs.LauncherPreferences;
import net.kdt.pojavlaunch.progresskeeper.ProgressKeeper;
import net.kdt.pojavlaunch.utils.DownloadUtils;
import net.kdt.pojavlaunch.utils.FileUtils;
import net.kdt.pojavlaunch.value.launcherprofiles.LauncherProfiles;
import net.kdt.pojavlaunch.value.launcherprofiles.MinecraftProfile;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.util.Map;

public class FabriclikeDownloadTask implements Runnable, Tools.DownloaderFeedback{
    private final ModloaderDownloadListener mModloaderDownloadListener;
    private final FabriclikeUtils mUtils;
    private final String mGameVersion;
    private final String mLoaderVersion;
    private final boolean mCreateProfile;
    private final String mProfileName;
    private final String mProfileIcon;
    private net.kdt.pojavlaunch.progresskeeper.DownloaderProgressWrapper mProgressWrapper;
    public FabriclikeDownloadTask(ModloaderDownloadListener modloaderDownloadListener, FabriclikeUtils utils, String mGameVersion, String mLoaderVersion, boolean mCreateProfile) {
        this(modloaderDownloadListener, utils, mGameVersion, mLoaderVersion, mCreateProfile, null, null);
    }

    /** Creation flow variant: the user's profile NAME and ICON are carried
     *  through verbatim — never replaced by an auto-generated label. */
    public FabriclikeDownloadTask(ModloaderDownloadListener modloaderDownloadListener, FabriclikeUtils utils, String mGameVersion, String mLoaderVersion, boolean mCreateProfile, String profileName, String profileIcon) {
        this.mModloaderDownloadListener = modloaderDownloadListener;
        this.mUtils = utils;
        this.mGameVersion = mGameVersion;
        this.mLoaderVersion = mLoaderVersion;
        this.mCreateProfile = mCreateProfile;
        this.mProfileName = profileName;
        this.mProfileIcon = profileIcon;
    }

    @Override
    public void run() {
        android.util.Log.d("FabricInstall", "STEP 5: Downloading loader");
        mProgressWrapper = new net.kdt.pojavlaunch.progresskeeper.DownloaderProgressWrapper(R.string.fabric_dl_progress, ProgressLayout.INSTALL_MODPACK);
        mProgressWrapper.extraString = mUtils.getName();
        ProgressKeeper.submitProgress(ProgressLayout.INSTALL_MODPACK, 0, R.string.fabric_dl_progress, mUtils.getName());
        try {
            runCatching();
            mModloaderDownloadListener.onDownloadFinished(null);
        } catch (Exception e) {
            android.util.Log.e("FabricInstall", "Loader installation failed", e);
            mModloaderDownloadListener.onDownloadError(e);
        } finally {
            ProgressLayout.clearProgress(ProgressLayout.INSTALL_MODPACK);
        }
    }

    private void runCatching() throws IOException {
        if (mGameVersion == null || mGameVersion.trim().isEmpty()
                || mLoaderVersion == null || mLoaderVersion.trim().isEmpty())
            throw new IOException("Select both a Minecraft version and a loader version");
        String fabricJson = DownloadUtils.downloadString(mUtils.createJsonDownloadUrl(mGameVersion, mLoaderVersion));
        String versionId;
        try {
            JSONObject data = new JSONObject(fabricJson);
            versionId = data.getString("id");
            if (!versionId.matches("[A-Za-z0-9_+.-]+") || versionId.equals(".") || versionId.equals(".."))
                throw new IOException("Loader returned an invalid version ID");
            String parent = data.optString("inheritsFrom", "");
            if (!mGameVersion.equals(parent)) throw new IOException("Loader metadata targets a different Minecraft version");
        } catch (JSONException e) {
            throw new IOException("Invalid loader profile metadata", e);
        }
        File versionJsonDir = new File(Tools.DIR_HOME_VERSION, versionId);
        File versionJsonFile = new File(versionJsonDir, versionId + ".json");
        FileUtils.ensureDirectory(versionJsonDir);
        boolean existed = versionJsonFile.exists();
        String previousJson = existed ? Tools.read(versionJsonFile) : null;
        writeVersionJson(versionJsonFile, fabricJson);

        if (mCreateProfile) {
            boolean profilePersisted = false;
            try {
                synchronized (LauncherProfiles.class) {
                    LauncherProfiles.load();
                    if (LauncherProfiles.mainProfileJson == null || LauncherProfiles.mainProfileJson.profiles == null)
                        throw new IOException("Could not load launcher profiles");
                    android.content.SharedPreferences preferences = LauncherPreferences.DEFAULT_PREF;
                    if (preferences == null) {
                        android.content.Context context = net.kdt.pojavlaunch.PojavApplication.getInstance();
                        if (context == null) throw new IOException("Launcher settings are unavailable");
                        preferences = context.getSharedPreferences("devillauncher_settings", android.content.Context.MODE_PRIVATE);
                    }
                    String profileKey = LauncherProfiles.getFreeProfileKey();
                    MinecraftProfile profile = MinecraftProfile.createTemplate();
                    profile.lastVersionId = versionId;
                    profile.name = mProfileName != null && !mProfileName.trim().isEmpty()
                            ? mProfileName : mUtils.getName() + " " + mGameVersion;
                    profile.icon = mProfileIcon != null ? mProfileIcon : mUtils.getIconName();
                    profile.type = "custom";
                    profile.gameDir = "./custom_instances/" + profileKey;
                    java.text.SimpleDateFormat format = new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", java.util.Locale.US);
                    format.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
                    profile.created = profile.lastUsed = format.format(new java.util.Date());
                    LauncherProfiles.mainProfileJson.profiles.put(profileKey, profile);
                    try { LauncherProfiles.write(); }
                    catch (RuntimeException e) {
                        LauncherProfiles.mainProfileJson.profiles.remove(profileKey);
                        throw new IOException("Could not save the new launcher profile", e);
                    }
                    profilePersisted = true;
                    preferences.edit().putString(LauncherPreferences.PREF_KEY_CURRENT_PROFILE, profileKey).apply();
                }
            } catch (IOException | RuntimeException e) {
                try {
                    if (profilePersisted) {
                        android.util.Log.w("FabricInstall", "Profile was saved; retaining its version metadata");
                    } else if (existed) writeVersionJson(versionJsonFile, previousJson);
                    else if (versionJsonFile.exists() && !versionJsonFile.delete())
                        android.util.Log.w("FabricInstall", "Could not delete failed version metadata: " + versionJsonFile);
                } catch (IOException rollback) {
                    android.util.Log.e("FabricInstall", "Could not restore previous version metadata", rollback);
                    e.addSuppressed(rollback);
                }
                if (e instanceof IOException) throw (IOException) e;
                throw new IOException("Could not create the loader profile", e);
            }
        }
    }

    private static void writeVersionJson(File file, String json) throws IOException {
        android.util.AtomicFile atomic = new android.util.AtomicFile(file);
        java.io.FileOutputStream out = null;
        try {
            out = atomic.startWrite();
            out.write(json.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            atomic.finishWrite(out);
        } catch (IOException e) {
            if (out != null) atomic.failWrite(out);
            throw e;
        }
    }

    /**
     * Checks whether the given profile is associated with the specified game version.
     * Compares the resolved MC version (via inheritsFrom chain) against the target.
     */
    private boolean isProfileForGameVersion(MinecraftProfile profile, String gameVersion) {
        if (profile == null || profile.lastVersionId == null) return false;
        String pmcVer = net.kdt.pojavlaunch.utils.ProfileDetection.getMcVersion(profile);
        return pmcVer != null && pmcVer.equals(gameVersion);
    }

    @Override
    public void updateProgress(int curr, int max) {
        if (mProgressWrapper != null) mProgressWrapper.updateProgress(curr, max);
    }
}
