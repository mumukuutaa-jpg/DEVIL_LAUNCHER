package net.kdt.pojavlaunch;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import net.kdt.pojavlaunch.prefs.LauncherPreferences;
import net.kdt.pojavlaunch.tasks.AsyncAssetManager;

public class TestStorageActivity extends Activity {
    private final int REQUEST_STORAGE_REQUEST_CODE = 1;
    private static final int REQUEST_INTRO = 2;
    private static final String STATE_WAITING_INTRO = "waiting_intro";
    private boolean waitingIntro;
    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        waitingIntro = savedInstanceState != null && savedInstanceState.getBoolean(STATE_WAITING_INTRO);
        Intent source = getIntent();
        if (savedInstanceState == null && source != null && Intent.ACTION_MAIN.equals(source.getAction())
                && source.hasCategory(Intent.CATEGORY_LAUNCHER)
                && net.kdt.pojavlaunch.intro.StartupIntroActivity.isEnabled(this)) {
            waitingIntro = true;
            startActivityForResult(new Intent(this, net.kdt.pojavlaunch.intro.StartupIntroActivity.class), REQUEST_INTRO);
            overridePendingTransition(0, 0);
        } else if (!waitingIntro) continueStartup();
    }

    private void continueStartup() {
        if(Build.VERSION.SDK_INT >= 23 && Build.VERSION.SDK_INT < 29 && !isStorageAllowed(this)) requestStoragePermission();
        else exit();
    }

    @Override protected void onSaveInstanceState(@NonNull Bundle outState) {
        outState.putBoolean(STATE_WAITING_INTRO, waitingIntro);
        super.onSaveInstanceState(outState);
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_INTRO && waitingIntro) {
            waitingIntro = false;
            continueStartup();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if(requestCode == REQUEST_STORAGE_REQUEST_CODE) {
            if (grantResults.length >= 2
                    && grantResults[0] == PackageManager.PERMISSION_GRANTED
                    && grantResults[1] == PackageManager.PERMISSION_GRANTED) {
                exit();
            } else {
                Toast.makeText(this, R.string.toast_permission_denied, Toast.LENGTH_LONG).show();
                requestStoragePermission();
            }
        }
    }

    public static boolean isStorageAllowed(Context context) {
        //Getting the permission status
        int result1 = ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE);
        int result2 = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE);


        //If permission is granted returning true
        return result1 == PackageManager.PERMISSION_GRANTED &&
                result2 == PackageManager.PERMISSION_GRANTED;
    }

    private void requestStoragePermission() {

        ActivityCompat.requestPermissions(this, new String[]{
                Manifest.permission.WRITE_EXTERNAL_STORAGE, Manifest.permission.READ_EXTERNAL_STORAGE}, REQUEST_STORAGE_REQUEST_CODE);
    }

    private void exit() {
        if(!Tools.checkStorageRoot(this)) {
            startActivity(new Intent(this, MissingStorageActivity.class));
            return;
        }
        //Initialize constants (implicitly) and preferences after we confirm that we have storage.
        LauncherPreferences.loadPreferences(this);
        AsyncAssetManager.unpackComponents(this);
        AsyncAssetManager.unpackSingleFiles(this);

        Intent intent =  new Intent(this, LauncherActivity.class);
        // Notification taps go through storage setup before opening the target screen.
        Intent source = getIntent();
        if (source != null) {
            String destination = source.getStringExtra(net.kdt.pojavlaunch.notifications.SocialNotifications.EXTRA_DESTINATION);
            String chat = source.getStringExtra(net.kdt.pojavlaunch.notifications.SocialNotifications.EXTRA_CHAT);
            if (net.kdt.pojavlaunch.notifications.SocialNotifications.DEST_INBOX.equals(destination)) {
                intent.putExtra(net.kdt.pojavlaunch.notifications.SocialNotifications.EXTRA_DESTINATION, destination);
            } else if (net.kdt.pojavlaunch.notifications.SocialNotifications.DEST_CHAT.equals(destination)
                    && chat != null && chat.matches("[A-Za-z0-9_-]{1,256}")) {
                intent.putExtra(net.kdt.pojavlaunch.notifications.SocialNotifications.EXTRA_DESTINATION, destination);
                intent.putExtra(net.kdt.pojavlaunch.notifications.SocialNotifications.EXTRA_CHAT, chat);
            }
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(intent);
        finish();
    }
}
