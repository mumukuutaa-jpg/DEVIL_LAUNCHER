# v1.0.8 startup intro and UI sounds

The skippable 2,000 ms intro is shown for normal app-icon launches before the
storage-permission/startup route. Notification and profile-shortcut routes are
not delayed. A tap or Back skips it; leaving the activity cancels pending audio.
The window and intro background are black (`#000000`), with crimson `#DC143C`
and white accents. Property animations use hardware acceleration; no video is
included. Hardware/system animation settings and device timing can affect the
visual experience.

## Files and identifiers

- `app_pojavlauncher/src/main/java/net/kdt/pojavlaunch/intro/StartupIntroActivity.java`
- `app_pojavlauncher/src/main/res/layout/activity_startup_intro.xml`: `intro_root`,
  `intro_logo`, `intro_sweep`, `intro_skip_hint`.
- `app_pojavlauncher/src/main/res/drawable/intro_light_sweep.xml`
- `app_pojavlauncher/src/main/res/values/styles.xml`: `StartupIntroTheme`.
- `app_pojavlauncher/src/main/java/net/kdt/pojavlaunch/sound/UiSoundManager.java`
- `app_pojavlauncher/src/main/java/net/kdt/pojavlaunch/sound/LauncherClickSound.java`:
  existing launcher window tap dispatch uses the same pool; it does not run in
  the game process.
- `app_pojavlauncher/src/main/res/values/ids_sfx.xml`: `ui_sfx_attached`.
- `app_pojavlauncher/src/main/res/raw/sfx_click.wav` and `sfx_thud.wav`: tiny,
  synthesized PCM placeholders that can be replaced with licensed WAVs.
- `app_pojavlauncher/src/main/AndroidManifest.xml` registers the intro activity;
  `TestStorageActivity.java` routes standard launcher entries through it.

Settings are in `devillauncher_settings`: boolean `pref_intro_enabled` (default
true), boolean `pref_sfx_muted` (default false), float `pref_sfx_volume` (default
0.45, clamped 0–1). The previous `button_click_sounds` choice is migrated to the
new mute preference on first use. Settings → Extras exposes all three.

For explicit views, including buttons in a standalone dialog:

```java
UiSoundManager.getInstance(context).attachClickSfx(buttonA, buttonB);
```

Call on the UI thread after installing the click listener. The helper preserves
`OnClickListener` but **replaces any existing `OnTouchListener`**; do not use it
on a view with custom touch handling. A tag prevents duplicate sounds through the
launcher-window dispatcher. General dialog/popup coverage is not automatic;
attach the helper to their buttons explicitly. The sound pool asynchronously
loads short samples and drops an effect if it is not ready rather than playing a
delayed thud after skipping. Volume follows Android's UI/sonification stream;
no audio focus is requested. Device testing is still required.
