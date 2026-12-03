# VoidcatCore

VoidcatCore is the modular Paper/DivineMC plugin for Voidcat SMP. The plugin version is managed in `pom.xml`; the build workflow produces a versioned JAR and GitHub release.

## Implemented modules

### Core utilities
- SQLite persistence for player homes, warps, rank assignments, economy, kit cooldowns, and mute records.
- `/spawn`, `/setspawn`, `/sethome`, `/home`, `/delhome`, `/setwarp`, `/warp`, `/delwarp`, `/tpa`, and `/tpaccept`.
- Configurable home limits and rank definitions.

### Economy, kits, and moderation
- `/balance`, `/pay`, and admin `/eco` commands.
- Configured `/kit` command with per-kit cooldowns.
- `/mute`, `/unmute`, `/kick`, `/ban`, and `/unban`.

### Gameplay and presentation
- Teleport warm-up, cancel-on-movement, and combat tagging/cooldown.
- Configurable spawn-radius protection for block breaking, block placing, and explosions.
- Adventure/MiniMessage chat formatting, join/leave messages, player-list names and header/footer.
- One-player sleep, configurable starter items on first join, and custom death messages.

### Integrated Void Anti Cheat
- VAC detection logic ported from [void-anticheat](https://github.com/voidcat14/void-anticheat) into `AntiCheatService`.
- Speed/unusual vertical movement, reach, autoclicker heuristics, and optional scaffold heuristic.
- `/vac` administration and staff alerts.
- Advisory mode only: no automatic punishments. The standalone VoidAntiCheat JAR should not be installed alongside VoidcatCore because both provide the `/vac` command and overlapping checks.

## Still planned / needs further engineering

- Claims and container/block logging with rollback, or integrations that use CoreProtect rather than duplicating its database.
- MySQL support and robust async database access/migrations.
- More complete rank-to-LuckPerms permission synchronization.
- Broader test coverage and staged live-server verification.
- Additional anti-cheat checks and careful tuning against the exact server build.

## Build

Requires JDK 25 and Maven 3.9+:

```bash
mvn clean package
```

The output filename follows the version in `pom.xml`:

`target/VoidcatCore-<version>.jar`

GitHub Actions also names its downloadable build artifact `VoidcatCore-<version>` and attaches the JAR to the GitHub Release.

## Compatibility target

The Maven dependency targets `org.bxteam.divinemc:divinemc-api:26.3.build.11`, matching the intended DivineMC 26.3 build 11 target. Java 25 is configured as the compiler release. Verify each build and test it on a staging server before installing it on the live server.

## Existing plugins

Keep LuckPerms, CoreProtect, spark, and other existing plugins installed while VoidcatCore is being tested. Integrate with them where appropriate; do not remove replacements until functionality, permissions, data migration, and rollback have been verified.

## Install safely

Do not install over a live server without a verified backup. Back up plugin data and world data first, check who is online, and test on a staging server whenever possible.
