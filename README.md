# Shadow Daggers — Purpur 1.21.11

A custom SMP plugin featuring the Shadow Daggers and the Void Overlord world boss.

## Target
- Minecraft: 1.21.11
- Server: Purpur (Paper API compatible)
- Java: 21
- Build: Maven

## Current design
- Two unique daggers are required: one in the main hand and one in the offhand.
- The paired weapon is disabled if either hand does not contain its matching dagger.
- Right-click activates **Shadow Rift**: blink behind the nearest valid target within 10 blocks, deal 4 damage (2 hearts), then grant 2 seconds of invisibility. Cooldown: 35 seconds.
- The Void Overlord is anchored to an admin-set spawn point with a 35-block leash.
- The boss has 800 HP, four attack patterns, a boss bar, and a 60-minute respawn delay.
- Boss reward is a one-time paired dagger drop per boss defeat.

## Build
```bash
mvn clean package
```
The plugin jar will be in `target/`.

## Setup
1. Build with Java 21 and Maven.
2. Put the jar in `plugins/` and start the server once.
3. Set the boss location with `/shadowboss setspawn`.
4. Spawn it with `/shadowboss spawn`.
5. Give paired daggers with `/shadowdaggers give <player>` (admin/testing command).

## Resource pack / model credits
The repository will include custom resource-pack models. Third-party model references and required attribution are recorded in `assets/CREDITS.md`.
