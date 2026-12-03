# VoidcatCore

The plugin version is managed in `pom.xml`. Maven automatically applies that version to the plugin JAR filename and the Minecraft plugin metadata, so changing the Maven version updates the build output consistently.

## Implemented
- SQLite database with persistent homes, warps and player rank assignments.
- `/spawn`, `/setspawn`, `/sethome`, `/home`, `/delhome`, `/setwarp`, `/warp`, `/delwarp`, `/tpa`, `/tpaccept`, `/rank`.
- Configurable home limits and rank definitions.
- Prepared SQL statements and a shaded SQLite JDBC driver.

## Not implemented yet
Moderation, claims, block/container logging and rollback, kits command, chat/TAB integration, economy, MySQL, teleport-delay/cooldown enforcement, online rank permission synchronization, full migration/importers, comprehensive tests. Do not uninstall existing plugins based on this preview.

## Build
Requires JDK 25 and Maven 3.9+:

```bash
mvn clean package
```

The output filename follows the version in `pom.xml`:

`target/VoidcatCore-<version>.jar`

GitHub Actions also names its downloadable build artifact `VoidcatCore-<version>` and attaches the versioned JAR to the GitHub Release.

## Compatibility target
The Maven dependency targets `org.bxteam.divinemc:divinemc-api:26.3.build.11`, matching the intended DivineMC 26.3 build 11 target. Java 25 is configured as the compiler release. Verify each build and test it on a staging server before installing it on the live server.

## Install safely
Do not install over a live server. Keep existing plugins enabled until every corresponding VoidcatCore module is complete and tested. Back up plugin data and world data first.
