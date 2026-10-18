# Argos

Open-source reports, anticheat and punishments for Spigot/Paper servers and networks.

Argos collects what happens on your servers, flags suspicious players, bundles reports and flags into cases,
and ranks them by risk and urgency so your staff handles the most important ones first.

> **Status:** early development (Phase 1). Punishments, reports, sessions and staff roles work in game; the web
> Console comes next. Until then staff punish with commands, which later stay as an emergency fallback.

## How it fits together

| Module | What it is |
|---|---|
| `argos-agent` | Plugin for every Spigot/Paper server (1.21 and 26.x): commands, reports, mutes, data collection |
| `argos-gateway-velocity`, `argos-gateway-bungee` | Plugin for the proxy: turns banned players away, records sessions |
| `argos-core` | Central service (Spring Boot + PostgreSQL). The only part that talks to the database |
| `argos-protocol` | Messages between plugins and Core (JSON over WebSocket) |
| `argos-common`, `argos-gateway-common` | Code shared by the plugins: Core connection, ban cache, messages |

Agents and Gateways keep one WebSocket connection to the Core open, authenticated with a token per server. They
send events, ask the Core to punish or report, and the Core pushes bans, mutes and staff alerts back. Proxies keep
a copy of all active bans, so logins are still checked while the Core is down.

IP addresses are never stored. The Core keeps keyed hashes of the address and its subnet; the key lives in
`data/ip-hash.key` next to the Core, never in the database. Back it up separately.

## Building

Requires JDK 25 (Gradle downloads it if missing).

```bash
./gradlew build
```

Plugin jars end up in `argos-agent/build/libs/Argos-Agent-*.jar`, `argos-gateway-velocity/build/libs/Argos-Velocity-*.jar`
and `argos-gateway-bungee/build/libs/Argos-BungeeCord-*.jar`; the Core in `argos-core/build/libs/argos-core.jar`.

## Setting up

1. Run the Core (see below) and register every server. The token is printed once:

   ```bash
   java -jar argos-core.jar --add-server=proxy --role=gateway
   java -jar argos-core.jar --add-server=lobby --role=agent
   ```

2. Put the Core's address (e.g. `wss://argos.example.com/agent`) and the token into
   `plugins/argos/config.properties` on the proxy and `plugins/Argos/config.yml` on each game server.
   A single server without proxy sets `standalone: true` in its `config.yml`.
3. Give your staff their roles once they have joined. Roles live in the Core only; permission plugins cannot
   grant them:

   ```bash
   java -jar argos-core.jar --set-role=Steve --role=moderator
   java -jar argos-core.jar --remove-role=Steve
   ```

   Roles: `supporter`, `moderator`, `senior_moderator`, `admin`, `senior_admin`.

## Commands

| Command | Who | What |
|---|---|---|
| `/report <player>` | everyone | report a player; the menu asks for the category |
| `/punish <player> <reason>[,<reason>...] [-ip] <justification>` | Moderator | punish for reasons from the catalogue; permanent and IP bans need Senior Moderator |
| `/kick <player> <justification>` | Moderator | kick |
| `/mute <player> <minutes> <justification>` | Moderator | mute for up to an hour |
| `/securityban <player> <justification>` | Senior Moderator | lock the account until its case is reviewed |
| `/unpunish <id> <reason>` | one level above the issuer | revoke; your own punishment within 5 minutes |
| `/history <player>` | Supporter | punishments, reports, open case |
| `/argos [status\|goto <player>]` | Moderator | connection status; go to a player's server |

All texts are English and can be changed per key in a `messages.properties` in the plugin folder.

## Local test network

A Core, a Velocity proxy and two Paper servers (`lobby`, `survival`), each started in its own terminal.
Server files live in `run/`, which is created from the templates in `dev/` and ignored by Git.

```bash
./gradlew :argos-core:bootTestRun                # Core on :8080 with an embedded PostgreSQL (wiped on restart)
./gradlew :argos-gateway-velocity:runVelocity    # Proxy on :25565
./gradlew :argos-agent:runServer                 # lobby on :25566
./gradlew :argos-agent:runSurvival               # survival on :25567
```

Paper only starts once you accept the [Minecraft EULA](https://aka.ms/MinecraftEULA): set `eula=true` in
`run/lobby/eula.txt` and `run/survival/eula.txt` after the first start. Then connect to `localhost:25565`.

The dev tokens in `dev/` match `argos-core/src/test/resources/application-dev.yml`. Never use them on a real server.

## Running the Core

The Core needs PostgreSQL. With Docker:

```bash
cd deploy
cp .env.example .env    # then set a real password
docker compose up -d --build
```

Without Docker, run `java -jar argos-core.jar` and point it at your database with `ARGOS_DB_URL`, `ARGOS_DB_USER`
and `ARGOS_DB_PASSWORD`. Country, provider and VPN status of players stay empty until GeoIP is set up.
