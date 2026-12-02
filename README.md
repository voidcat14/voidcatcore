# VoidcatCore 0.1.0

Java 25 Maven project for Voidcat SMP. This first build is a **foundation preview**, not a complete replacement for the full handoff spec.

## Implemented in this preview
- SQLite database with persistent homes, warps and player rank assignments.
- `/spawn`, `/setspawn`, `/sethome`, `/home`, `/delhome`, `/setwarp`, `/warp`, `/delwarp`, `/tpa`, `/tpaccept`, `/rank`.
- Configurable home limits and rank definitions.
- Prepared SQL statements and a shaded SQLite JDBC driver.

## Not implemented yet
Moderation, claims, block/container logging and rollback, kits command, chat/TAB integration, economy, MySQL, teleport-delay/cooldown enforcement, online rank permission synchronization, full migration/importers, comprehensive tests. Do not uninstall existing plugins based on this preview.

## Build
Requires JDK 25 and Maven 3.9+:
`mvn clean package`
Output: `target/VoidcatCore-0.1.0.jar`

## Compatibility target
The Maven dependency targets `org.bxteam.divinemc:divinemc-api:26.3.build.11`, matching the server's DivineMC 26.3 build 11. Java 25 is configured as the compiler release. The project has not yet been compiled or smoke-tested; do not install it on the live server until a JDK 25 Maven build succeeds and a test-server startup passes.

## Install safely
Do not install over a live server. Keep existing plugins enabled until every corresponding VoidcatCore module is complete and tested. Back up plugin data and world data first.
