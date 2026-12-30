# Integration replacements

These classes are local replacements, not recovered source or new backend services.

* `PresetProfile` carries the existing Low/Medium/High values; existing RAM sanitizing and preference mirroring remain in the settings panel.
* `SmartCrashParser` delegates to the offline `CrashAnalyzer`; Copy Report copies its summary, not the complete log.
* `SmpStatusCard` renders the featured card's existing `ServerPinger` results. It does not start another ping.
* `SquadInvite` delegates to the existing **one-friend world invite**. It does not create squads, grant access, authenticate membership, or change Firebase rules. The recipient still needs the host's reachable LAN/tunnel address; existing unauthenticated service and privacy limitations apply.
* `ResumableDownloader` is used only for in-launcher update APK downloads. It requires HTTPS and stores a partial file and metadata beside the destination. It retries a partial only with the same URL fingerprint and strong ETag, validates a `206` content range and length, and restarts if the server ignores the range. Servers without a strong ETag restart instead of resuming. APK signatures are checked by Android's installer; a matching package signature is required when updating an installed app. This change does not add independent download authenticity or alter modpack downloads.

## Release channels

Settings writes `pref_release_channel` (`stable` by default, or `beta`) in `devillauncher_settings`. Both startup and the existing Firebase update UI select from the existing `/update` object. The backend can optionally publish `/update/channels/stable` and `/update/channels/beta` objects, each containing the existing fields (`latestVersion` or `version`, `downloadUrl` or `url`, optional `minVersion`, `forceUpdate` or `force`, and `changelog`/`message`). Direct `/update/stable` and `/update/beta` objects also work. Beta falls back to Stable; if neither selected object nor Stable exists, the legacy flat `/update` object is used. Selecting Beta does not publish a release, verify a backend configuration, or manufacture a Beta feed. Untagged legacy push/update data remains legacy data, not a guaranteed beta announcement. Update checks use the existing version comparison and network lifecycle. Device/backend testing is needed before relying on force updates.
