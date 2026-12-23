# Shadow Daggers — Purpur 1.21.11

A custom SMP plugin featuring the Shadow Daggers and the Void Overlord world boss.

## Target
- Minecraft: 1.21.11
- Server: Purpur (Paper API compatible)
- Java: 21
- Build: Maven

## Gameplay
- Two unique daggers are required: main-hand **Кинжал Теней I** and off-hand **Кинжал Теней II**.
- The paired weapon is disabled if either hand does not contain its matching dagger.
- Each valid hit deals 10 damage points (5 hearts); every fourth hit applies Weakness.
- Right-click activates **Разлом Теней**: blink behind the nearest living target within 10 blocks, deal 4 damage points (2 hearts), then grant 2 seconds of invisibility. Cooldown: 35 seconds.
- The pair is owner-bound on first use and cannot be dropped. Death does not remove it from the owner.
- The Void Overlord is anchored to an admin-set spawn point with a 35-block leash.
- Boss stats: 800 HP and 12 attack damage.
- Boss abilities: Shadow Rift area attack, three temporary shade minions, resistance pulse, and an enraged phase below 25% health.
- Boss respawns 60 minutes after death and drops one pair of daggers.

## Build
Requires JDK 21 and Maven. Run: mvn clean package
The plugin jar will be in target/.

GitHub Actions also builds the plugin and packages the resource pack as an artifact.

## Setup
1. Build with Java 21 and Maven.
2. Put the jar in plugins/ and start the server once.
3. Set the boss location with /shadowboss setspawn.
4. Spawn it with /shadowboss spawn.
5. Package the contents of resource-pack/ as a zip and upload it to a direct-download host.
6. Set that direct-download URL in the server's resource-pack settings.
7. /shadowdaggers give <player> is an admin/testing command; normal acquisition is from the boss.

## Commands
- /shadowboss setspawn — set the anchor at the command user's current block.
- /shadowboss spawn — spawn the boss at the anchor.
- /shadowboss remove — remove the active boss.
- /shadowboss reload — reload config.
- /shadowdaggers give <player> — admin test pair.
- /shadowdaggers reload — reload config.

## Models and credits
The resource pack contains custom 3D JSON geometry in resource-pack/assets/shadow/models/. Third-party Blockbench model references and license notes are listed in assets/CREDITS.md. The external model download endpoints were not accessible during import, so the bundled models are original project geometry rather than copies of those downloads.

## Limitations in this first build
- The boss model is a static 3D item-display model; the server-side invisible Wither Skeleton supplies the hitbox and AI. Animated Blockbench rigs require an entity-model runtime such as ModelEngine or a custom display-entity animation system.
- The plugin currently does not host or auto-send the resource pack; configure a direct-download URL on the server.
- Run a real Purpur 1.21.11 test before production use.
