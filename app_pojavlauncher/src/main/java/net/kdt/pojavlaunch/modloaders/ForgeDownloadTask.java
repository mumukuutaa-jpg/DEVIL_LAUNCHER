package net.kdt.pojavlaunch.modloaders;

import com.kdt.mcgui.ProgressLayout;

import net.kdt.pojavlaunch.R;
import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.progresskeeper.ProgressKeeper;
import net.kdt.pojavlaunch.utils.DownloadUtils;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.List;

public class ForgeDownloadTask implements Runnable, Tools.DownloaderFeedback {
    private String mDownloadUrl;
    private String mFullVersion;
    private String mLoaderVersion;
    private String mGameVersion;
    private final ModloaderDownloadListener mListener;
    private net.kdt.pojavlaunch.progresskeeper.DownloaderProgressWrapper mProgressWrapper;
    public ForgeDownloadTask(ModloaderDownloadListener listener, String forgeVersion) {
        this.mListener = listener;
        this.mDownloadUrl = ForgeUtils.getInstallerUrl(forgeVersion);
        this.mFullVersion = forgeVersion;
    }

    public ForgeDownloadTask(ModloaderDownloadListener listener, String gameVersion, String loaderVersion) {
        this.mListener = listener;
        this.mLoaderVersion = loaderVersion;
        this.mGameVersion = gameVersion;
    }
    @Override
    public void run() {
        try {
            if (determineDownloadUrl()) downloadForge();
        } catch (Exception e) {
            android.util.Log.e("ModloaderInstall", "Installer setup failed", e);
            mListener.onDownloadError(e);
        } finally { ProgressLayout.clearProgress(ProgressLayout.INSTALL_MODPACK); }
    }

    @Override
    public void updateProgress(int curr, int max) {
        if (mProgressWrapper != null) mProgressWrapper.updateProgress(curr, max);
    }

    private void downloadForge() {
        mProgressWrapper = new net.kdt.pojavlaunch.progresskeeper.DownloaderProgressWrapper(R.string.forge_dl_progress, ProgressLayout.INSTALL_MODPACK);
        mProgressWrapper.extraString = mFullVersion;
        ProgressKeeper.submitProgress(ProgressLayout.INSTALL_MODPACK, 0, R.string.forge_dl_progress, mFullVersion);
        File destinationFile = null;
        try {
            net.kdt.pojavlaunch.utils.FileUtils.ensureDirectory(Tools.DIR_CACHE);
            destinationFile = File.createTempFile("forge-installer-", ".jar", Tools.DIR_CACHE);
            DownloadUtils.downloadFileMonitored(mDownloadUrl, destinationFile, new byte[8192], this);
            InstallerArchive.validate(destinationFile);
            mListener.onDownloadFinished(destinationFile);
            destinationFile = null; // retained for the installer activity
        } catch (FileNotFoundException e) {
            mListener.onDataNotAvailable();
        } catch (Exception e) {
            android.util.Log.e("ModloaderInstall", "Installer download failed", e);
            mListener.onDownloadError(e);
        } finally {
            if (destinationFile != null) destinationFile.delete();
        }
    }

    public boolean determineDownloadUrl() {
        if(mDownloadUrl != null && mFullVersion != null) return true;
        ProgressKeeper.submitProgress(ProgressLayout.INSTALL_MODPACK, 0, R.string.forge_dl_searching);
        try {
            if(!findVersion()) {
                mListener.onDataNotAvailable();
                return false;
            }
        }catch (IOException e) {
            mListener.onDownloadError(e);
            return false;
        }
        return true;
    }

    public boolean findVersion() throws IOException {
        List<String> forgeVersions = ForgeUtils.downloadForgeVersions();
        if(forgeVersions == null) return false;
        String versionStart = mGameVersion+"-"+mLoaderVersion;
        for(String versionName : forgeVersions) {
            if (!versionName.equals(versionStart) && !versionName.startsWith(versionStart + "-")) continue;
            mFullVersion = versionName;
            mDownloadUrl = ForgeUtils.getInstallerUrl(mFullVersion);
            return true;
        }
        return false;
    }

}
