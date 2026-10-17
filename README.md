# Argos

Open-source reports, anticheat and punishments for Spigot/Paper servers and networks.

Argos collects what happens on your servers, flags suspicious players, bundles reports and flags into cases,
and ranks them by risk and urgency so your staff handles the most important ones first.

> **Status:** early development (Phase 0). Agents and Gateways connect to the Core and deliver events;
> reports, punishments and the web Console come next.

## How it fits together

| Module | What it is |
|---|---|
| `argos-agent` | Plugin for every Spigot/Paper server: data collection, later the anticheat engine |
| `argos-gateway-velocity`, `argos-gateway-bungee` | Plugin for the proxy: logins, server switches, later ban checks |
| `argos-core` | Central service (Spring Boot + PostgreSQL). The only part that talks to the database |
| `argos-protocol` | Messages between plugins and Core (JSON over WebSocket) |
| `argos-common`, `argos-gateway-common` | Code shared by the plugins, including the connection to the Core |

Agents and Gateways keep one WebSocket connection to the Core open. Each server authenticates with its own token,
sends events in batches and resends them after a reconnect until the Core acknowledges them.

## Building

Requires JDK 25 (Gradle downloads it if missing).

```bash
./gradlew build
```

Plugin jars end up in `argos-agent/build/libs/Argos-Agent-*.jar`, `argos-gateway-velocity/build/libs/Argos-Velocity-*.jar`
and `argos-gateway-bungee/build/libs/Argos-BungeeCord-*.jar`; the Core in `argos-core/build/libs/argos-core.jar`.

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
and `ARGOS_DB_PASSWORD`.

Until the Console exists, register each server on the command line. The token is printed once:

```bash
java -jar argos-core.jar --add-server=lobby --role=agent
java -jar argos-core.jar --add-server=proxy --role=gateway
```

Put the token into `plugins/Argos/config.yml` (Agent) or `plugins/argos/config.properties` (Gateway), together with
the Core's address, e.g. `wss://argos.example.com/agent`.
