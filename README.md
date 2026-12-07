<div align="center">

<img src="assets/readme/logo.png" alt="Devil Launcher Pro" width="144">

# DEVIL LAUNCHER PRO

**Minecraft: Java Edition on Android — fast, fierce, and rebuilt in a custom Crimson & Obsidian UI.**

<br>

<a href="https://github.com/mumukuutaa-jpg/DEVIL_LAUNCHER/releases/latest"><img src="https://img.shields.io/github/v/release/mumukuutaa-jpg/DEVIL_LAUNCHER?style=for-the-badge&label=Latest&color=E50914" alt="Latest release"></a>
&nbsp;
<a href="https://github.com/mumukuutaa-jpg/DEVIL_LAUNCHER/releases"><img src="https://img.shields.io/github/downloads/mumukuutaa-jpg/DEVIL_LAUNCHER/total?style=for-the-badge&color=9E0611" alt="Downloads"></a>
&nbsp;
<img src="https://img.shields.io/badge/Android-5.0%2B-E50914?style=for-the-badge&logo=android&logoColor=white" alt="Android 5.0+">
&nbsp;
<img src="https://img.shields.io/badge/License-LGPL--3.0-1B0F14?style=for-the-badge" alt="License">

<br><br>

<a href="https://github.com/mumukuutaa-jpg/DEVIL_LAUNCHER/releases/latest"><img src="https://img.shields.io/badge/Download%20APK-DEVIL--LAUNCHR--1.0.0-E50914?style=for-the-badge&logo=github&logoColor=white" alt="Download APK"></a>
&nbsp;
<a href="https://discord.gg/26MA9a2Xk"><img src="https://img.shields.io/badge/Discord-Join%20Server-5865F2?style=for-the-badge&logo=discord&logoColor=white" alt="Discord"></a>
&nbsp;
<a href="https://youtube.com/@thedevilops?si=OeEJIRCyLzbN1UJa"><img src="https://img.shields.io/badge/YouTube-%40thedevilops-FF0000?style=for-the-badge&logo=youtube&logoColor=white" alt="YouTube"></a>
&nbsp;
<a href="https://github.com/mumukuutaa-jpg/DEVIL_LAUNCHER/issues"><img src="https://img.shields.io/badge/Issues-Report%20a%20Bug-1B0F14?style=for-the-badge&logo=github&logoColor=white" alt="Issues"></a>

</div>

---

## What is Devil Launcher Pro?

**Devil Launcher Pro** is a custom-themed, rebranded **Minecraft: Java Edition** launcher for Android phones and tablets — forked from CS Launcher Plus (built on the PojavLauncher / Amethyst lineage). Play versions from early alphas to modern **26.x** snapshots with Forge, NeoForge, Fabric, Quilt, OptiFine, shaders, resource packs, and modpacks from Modrinth and CurseForge.

> You need your own Minecraft: Java Edition account to play online. Devil Launcher Pro is not affiliated with Mojang Studios or Microsoft and ships none of their code or assets.

---

## Highlights & Crimson Edition GUI

- **Custom Devil Launcher Pro Identity** — New beveled crimson/black **D** brand mark across launcher icons (`mdpi`–`xxxhdpi`), adaptive icons, monochrome notification silhouette, splash/opening stage, About hero, and animated boot console (`CsBlockLogoView`).
- **Crimson & Obsidian Design System** — Redesigned dark obsidian surfaces (`#090608` / `#120A0D` / `#1B0F14`) paired with scarlet-crimson accents (`#E50914` / `#FF2A3B`), subtle glass rim highlights, and high-contrast typography across the home stage, settings deck, profile editor, dialogs, seekbars, and interactive tutorial overlays.
- **Upgraded Home Stage** — Top-left brand pill featuring `DEVIL LAUNCHER` + glowing `PRO` badge and `CRIMSON EDITION` live indicator, floating glass vertical dock with crimson active marker bar, wider instance cards with visible version metadata, crimson-accented download/specs cards, and a signature **Devil Crimson** animated launch capsule (`PremiumPlayButtonView`) with scarlet shimmer, launch wave, ember burst particles, and high-contrast obsidian-and-crimson stop mode.
- **Full Mod & Loader Support** — Forge, NeoForge, Fabric, Quilt, OptiFine, plus built-in Modrinth and CurseForge content browsing for mods, modpacks, shaders, and resource packs.
- **Multiple Renderers & Controls** — Holy GL4ES, LTW, MobileGlues / CSGE, Zink, and Virgl renderers, custom cursor studio, and touch controls / keybinds.
- **Accounts & Profiles** — Local, Microsoft, Ely.by, and custom Yggdrasil accounts; per-profile Java runtime / RAM specs, animated profile backgrounds, custom icons, and home-screen shortcuts.
- **Crash Post-Mortem & Live Console** — Built-in animated boot console, log sharing, and crash analysis.

---

## Build from Source

1. Open the project in Android Studio or build with Gradle (`compileSdk 34`, `minSdk 21`):
   ```bash
   ./gradlew :app_pojavlauncher:assembleRelease
   ```
   The release APK is written to `app_pojavlauncher/build/outputs/apk/release/DEVIL-LAUNCHR-1.0.0.apk`.
2. `google-services.json` is optional — if omitted, the Gradle `google-services` plugin is automatically skipped. Add your own `app_pojavlauncher/google-services.json` and release keystore properties to enable Firebase push notifications and custom signing.
3. Community links live in `app_pojavlauncher/src/main/java/net/kdt/pojavlaunch/CsLinks.java`:
   - **Discord:** <https://discord.gg/26MA9a2Xk>
   - **YouTube:** <https://youtube.com/@thedevilops?si=OeEJIRCyLzbN1UJa>

**Requirements**

| Requirement | Java Engine |
|:--|:--|
| Android | 5.0+ (API 21+) |
| CPU | arm64, arm32, x86_64 |
| RAM | 2 GB minimum (4 GB+ recommended for mods / 1.17+) |
| Storage | ~1 GB + game files |

---

## Compatibility & Privacy

- **Game versions:** rd-132211 → 26.x snapshots.
- **Mod loaders:** Forge, NeoForge, Fabric, Quilt, OptiFine.
- **Account data removal:** See [`dataremoval.md`](dataremoval.md).
- **Servers:** Third-party launchers/clients may be disallowed by some servers' rules — check before joining.

---

## License & Upstream Credits

Devil Launcher Pro is free software licensed under the **GNU LGPL v3** (see [`LICENSE`](LICENSE) and [`NOTICE`](NOTICE)).

It is a fork of **CS Launcher Plus** by **Craft Studio**, built upon the **[PojavLauncher](https://github.com/PojavLauncherTeam/PojavLauncher)** family and **[Amethyst](https://github.com/AngelAuraMC/Amethyst-Android)**. All bundled upstream components, authors, and open-source licenses are preserved in `NOTICE` and accessible in-app under **About › Legal › Open source notices** (including OpenJDK, LWJGL, GLFW / SDL3, Holy GL4ES, Mesa/Zink, LTW, MobileGlues, and authlib-injector).

Minecraft is a trademark of Mojang Synergies AB / Microsoft.
