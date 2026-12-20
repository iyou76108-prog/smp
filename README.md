# Shadow Daggers — Purpur 1.21.11

Plugin and resource pack for a paired legendary weapon and an anchored open-world boss.

## Target
- Purpur 1.21.11
- Java 21
- Maven / Paper API compatible

## Current implementation
- Both daggers are required: main-hand dagger I + off-hand dagger II. Any other combination disables the special hit damage and active ability.
- Daggers are owner-bound, cannot be dropped, cannot be used by another player, and are restored to the owner after death.
- Right-click activates **Shadow Rift**: teleport behind the nearest living target within 10 blocks, deal 4 hearts of damage, then grant 2 seconds of invisibility. Cooldown: 35 seconds.
- The Void Overlord is an invisible Wither Skeleton hitbox with a centered 3D ItemDisplay visual; the visual is re-created if it is missing.
- The Time Archivist is a separate golden clockwork boss. Defeating it always drops the Chronomancer sword.
- Boss: 800 HP, 12 attack damage, boss bar, shadow rift/darkness/minion attacks, enrage at 25% HP, 60-minute respawn.
- Defeating the boss drops both daggers, bound to the killer.

## Build
```bash
mvn package
```
Jar: `target/ShadowDaggers-1.0.0.jar`.

## Setup
1. Build with Java 21.
2. Copy the jar from `target/` to the server's `plugins/` folder.
3. Zip the contents of `resource-pack/` and configure that zip as the server resource pack.
4. Restart the server.
5. Set the boss location: `/shadowboss setspawn`.
6. Spawn the boss: `/shadowboss spawn`.

## Commands
- `/shadowdaggers give <player>`
- `/shadowboss setspawn`
- `/shadowboss spawn`
- `/shadowboss remove`
- `/shadowboss reload`
- `/timeboss setspawn`
- `/timeboss spawn`
- `/timeboss remove`

## Chronomancer
- Right-click creates a 20-block-wide golden particle dome for 12 seconds: Speed II + Jump Boost II for the owner, Slowness II + Poison I for other players inside.
- Every third hit applies a short Slowness effect and temporal particles.
- The wielder has a 14% chance to evade a damaging hit completely.
- Dome cooldown: 90 seconds by default.

## Resource pack / model credits
- Editable dagger source reference: [Young Kitsune Dagger by FrenchKrab](https://github.com/FrenchKrab/mc-blockbench-models), CC BY 4.0. Included under `assets/models/source/`.
- Visual reference for the boss: [Soulfire (Boss) by @polyjo](https://blockbenchworkshop.com/model/polyjo/soulfire-boss), CC BY 4.0. The original download endpoint was not available to the build environment; the in-game boss silhouette in `resource-pack/assets/smp/models/entity/void_overlord.json` is hand-authored for this pack.
- Full attribution and changes: `assets/CREDITS.md`.

## Client model format
The pack uses the 1.21.11 item-definition format (resource-pack format 75) and numeric `minecraft:custom_model_data` values 1001–1003.
