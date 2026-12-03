# VoidcatProxy

Velocity companion for VoidcatCore. It owns the network-wide moderation store and enforces mutes and bans at the proxy layer, so punishments apply regardless of which backend a player joins.

## Commands

- `/vcmute <online-player> <10m|2h|1d|perm> <reason>`
- `/vcunmute <online-player>`
- `/vcban <online-player> [reason]`
- `/vcunban <online-player|uuid>`
- `/vcproxy`

Commands require the Velocity permission `voidcatproxy.moderation`. Targets must be online when creating or removing a punishment so their UUID can be resolved. Bans are checked during proxy login; mutes are checked for every proxy chat event.

## Install

1. Build with JDK 25 and Maven: `mvn -f proxy/pom.xml clean package`.
2. Put `proxy/target/VoidcatProxy-0.1.0.jar` in the Velocity proxy's `plugins/` folder.
3. Restart the Velocity proxy.
4. Grant trusted moderators `voidcatproxy.moderation` using your Velocity permission setup.
5. Keep VoidcatCore installed on Paper backend servers.

The proxy plugin stores data in its own `plugins/voidcatproxy/moderation.db`. Back up this file. Do not copy it while the proxy is running.

## Backend auto-detection

VoidcatCore checks Paper's `config/paper-global.yml` for `proxies.velocity.enabled: true`. When detected, it switches its moderation commands to proxy mode and tells staff to use the Velocity commands above. This avoids accidentally creating backend-only mutes or bans.

This is a proxy-owned SQLite database, not a shared backend database. Install one VoidcatProxy instance on the Velocity proxy that all backend servers use.
