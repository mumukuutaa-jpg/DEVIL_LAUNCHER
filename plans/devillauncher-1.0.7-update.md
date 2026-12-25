# DEVIL LAUNCHER PRO v1.0.7 Update

## Phases
### Phase 1: Bug Fixes (Server Persistence, Cape Apply, Server Joining)
Verified when: 
- `ServerListSync.java` persists servers across restarts.
- Capes apply successfully in-game.
- Multiplayer servers join without error.

#### Step 1.1: Server List Persistence (Size: S)
- Acceptance criteria: Servers saved in `launcher_profiles.json` persist through app restart.
- Files: `ServerListSync.java`, `ServerStore.java`, `launcher_profiles.json`

### Phase 2: Discord Rich Presence
Verified when: Discord shows correct status for Main Menu, Marketplace, Singleplayer, and Multiplayer.

### Phase 3: UI/UX Overhaul
Verified when: Launcher UI matches "matte dark & crimson" design with new navigation.

### Phase 4: In-Game Recorder
Verified when: Recordings save to `launcher/recordings`, indicator works, watermark present (removable via coins).

### Phase 5: Coins System
Verified when: Coins are earned and spent correctly for features (vanity, watermark removal, etc.).

## Decision log
| Decision | Chosen option | Why |
| --- | --- | --- |

## Always / Never
- Always: Preserve existing Firebase integrations.
- Never: Do not create or publish public GitHub Release.
