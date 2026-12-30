# Startup spotlight and intro sound

On normal app-icon launches, `StartupIntroActivity` presents a roughly three-second,
non-tap-skippable spotlight sequence; Back is ignored while the intro is visible.
Notification and profile shortcuts retain their existing routing. If the activity
is backgrounded it cancels pending animation/audio and finishes; this avoids
surprise sound while the app is no longer visible. The existing `pref_intro_enabled`
setting can disable the intro entirely.

The black canvas, static layered white/crimson spotlight, animated launcher logo,
and impact sweep are drawn with lightweight Android views/property transforms;
there is no video or frame sequence. `sfx_thud.wav` plays on impact through the
existing `UiSoundManager`, subject to the `pref_sfx_muted` and `pref_sfx_volume`
settings. The click dispatcher, click hooks and click sample were removed. No
button click or welcome chime is played by the launcher sound code.

Relevant files: `intro/StartupIntroActivity.java`, `intro/SpotlightView.java`,
`res/layout/activity_startup_intro.xml`, `res/drawable/intro_light_sweep.xml`,
`sound/UiSoundManager.java`, and `res/raw/sfx_thud.wav`. Playback and appearance
still require device testing; system animation settings and sound loading can
change what is visible/audible.
