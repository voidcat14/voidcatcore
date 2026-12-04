# VoidcatCore

## A note about AI assistance and kindness

Some or much of the code in this project was created with AI assistance. I am still learning programming and do not know every language or tool used here yet. Using AI is part of how I am learning and building these projects.

Please be respectful. Do not mock, harass, or send hate because I use AI or because I am still learning. Helpful feedback, bug reports, code reviews, and respectful contributions are welcome. I appreciate people helping me improve.

AI-assisted code is reviewed and tested as part of development. I check changes and run available builds or tests where possible. Testing is ongoing and may not cover every feature, device, or platform, so please check the project’s build status and report anything that needs attention. I am learning from the process and improving the project as I go.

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

## Velocity proxy companion

This repository also contains a separate Velocity plugin in `proxy/` called **VoidcatProxy**. Install it on the Velocity proxy, and keep VoidcatCore on each Paper backend.

- Proxy commands: `/vcmute <online-player> <10m|2h|1d|perm> <reason>`, `/vcunmute <online-player>`, `/vcban <online-player> [reason]`, and `/vcunban <online-player|uuid>`.
- The proxy enforces mutes during network chat and bans during login, independent of the backend server.
- VoidcatCore detects `proxies.velocity.enabled: true` in Paper's `config/paper-global.yml` (or legacy BungeeCord forwarding) and directs moderation commands to the proxy version.
- Proxy punishments are stored in the Velocity proxy's `plugins/voidcatproxy/moderation.db`; back up that file.
- Players must be online when a new mute/ban is created so the proxy can resolve their UUID. The proxy and backend plugins are separate JARs.

See [proxy/README.md](proxy/README.md) for setup details.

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
