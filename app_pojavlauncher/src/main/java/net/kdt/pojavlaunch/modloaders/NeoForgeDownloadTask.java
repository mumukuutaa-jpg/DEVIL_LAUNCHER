package net.kdt.pojavlaunch.modloaders;

import androidx.annotation.NonNull;

import com.kdt.mcgui.ProgressLayout;

import net.kdt.pojavlaunch.R;
import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.fragments.NeoForgeInstallFragment;
import net.kdt.pojavlaunch.progresskeeper.ProgressKeeper;
import net.kdt.pojavlaunch.utils.DownloadUtils;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.List;

public class NeoForgeDownloadTask implements Runnable, Tools.DownloaderFeedback {
    private final String mDownloadUrl;
    private final String mLoaderVersion;

    private final ModloaderDownloadListener mListener;
    private net.kdt.pojavlaunch.progresskeeper.DownloaderProgressWrapper mProgressWrapper;

    public NeoForgeDownloadTask(ModloaderDownloadListener listener, @NonNull String loaderVersion) {
        this.mListener = listener;
        this.mDownloadUrl = String.format(NEOFORGE_INSTALLER_URL, loaderVersion);
        this.mLoaderVersion = loaderVersion;
    }

    private static final String NEOFORGE_INSTALLER_URL = "https://maven.neoforged.net/releases/net/neoforged/neoforge/%1$s/neoforge-%1$s-installer.jar";

    @Override
    public void run() {
        try {
            if (determineDownloadUrl()) downloadNeoForge();
        } catch (Exception e) {
            android.util.Log.e("ModloaderInstall", "Installer setup failed", e);
            mListener.onDownloadError(e);
        } finally { ProgressLayout.clearProgress(ProgressLayout.INSTALL_MODPACK); }
    }

    @Override
    public void updateProgress(int curr, int max) {
        if (mProgressWrapper != null) mProgressWrapper.updateProgress(curr, max);
    }

    private void downloadNeoForge() {
        mProgressWrapper = new net.kdt.pojavlaunch.progresskeeper.DownloaderProgressWrapper(R.string.forge_dl_progress, ProgressLayout.INSTALL_MODPACK);
        mProgressWrapper.extraString = mLoaderVersion;
        ProgressKeeper.submitProgress(ProgressLayout.INSTALL_MODPACK, 0, R.string.forge_dl_progress, mLoaderVersion);
        File destinationFile = null;
        try {
            net.kdt.pojavlaunch.utils.FileUtils.ensureDirectory(Tools.DIR_CACHE);
            destinationFile = File.createTempFile("neoforge-installer-", ".jar", Tools.DIR_CACHE);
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
        ProgressKeeper.submitProgress(ProgressLayout.INSTALL_MODPACK, 0, R.string.neoforge_dl_searching);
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
        List<String> neoforgeVersions = NeoForgeInstallFragment.downloadNeoForgeVersions();
        if(neoforgeVersions == null) return false;
        for(String versionName : neoforgeVersions) {
            if(!versionName.equals(mLoaderVersion)) continue;
            return true;
        }
        return false;
    }

}
