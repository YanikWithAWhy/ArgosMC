# Argos

Open-source reports, anticheat and punishments for Spigot/Paper servers and networks.

Argos collects what happens on your servers, flags suspicious players, bundles reports and flags into cases,
and ranks them by risk and urgency so your staff handles the most important ones first.

> **Status:** early development (Phase 3). Staff work through cases in the web Console and punish with the
> verdict of a case. In game they keep immediate measures (security ban, kick, mute up to an hour); `/punish`
> works there only in emergency mode. Argos' own anticheat checks run in silent mode until their false alarm
> rate is known.

## How it fits together

| Module | What it is |
|---|---|
| `argos-agent` | Plugin for every Spigot/Paper server (1.21 and 26.x): commands, reports, mutes, data collection, own anticheat checks, flags from Grim and Vulcan |
| `argos-gateway-velocity`, `argos-gateway-bungee` | Plugin for the proxy: turns banned players away, records sessions |
| `argos-core` | Central service (Spring Boot + PostgreSQL). The only part that talks to the database; serves the Console |
| `argos-console` | The web Console for staff (React), built into the Core |
| `argos-protocol` | Messages between plugins and Core (JSON over WebSocket) |
| `argos-api` | For other plugins: report flags of your own checks to Argos |
| `argos-common`, `argos-gateway-common` | Code shared by the plugins: Core connection, ban cache, messages |

Agents and Gateways keep one WebSocket connection to the Core open, authenticated with a token per server. They
send events, ask the Core to punish or report, and the Core pushes bans, mutes and staff alerts back. Proxies keep
a copy of all active bans, so logins are still checked while the Core is down.

IP addresses are never stored. The Core keeps keyed hashes of the address and its subnet; the key lives in
`data/ip-hash.key` next to the Core, never in the database. A second key, `data/console.key`, encrypts the staff's
two-factor secrets. Back up both, apart from the database.

## Cases and the Console

Reports, security bans and anticheat flags land in one case per player. Each case has a **risk** (flags, reports
weighted by the reporter's track record, earlier punishments, a new account, VPN) and an **urgency** (a security
ban grows more urgent every hour, and every case gains a little each day it waits). The queue sorts by both, and
the Console shows every point of the score with its reason. When flags alone push a player's risk past a
threshold, Argos opens a case by itself.

Whoever takes a case closes it with a verdict: justified (with reasons from the punishment catalogue), unjustified
or unclear. Each level of a catalogue reason names its own punishment, so a reason can start with a warning and
end with a ban. Any verdict ends a security ban; a justified one replaces it with the punishment. Whoever decided
can change the verdict for five minutes. A case put on hold says what it waits for and is back in progress after
at most two weeks.

### Roles and permissions

Managers create roles in the Console (Manage → Roles), order them by rank and give each role permissions,
which count in the Console and in game alike: which commands work, which cases may be decided, which alerts show
up in chat. The rank matters too: a role revokes punishments only of lower ranks (unless it may revoke any),
punishes staff only below it, and hands cases only to its own rank or below. A fresh Core starts with these roles,
which are ordinary roles Managers can change, rename or delete:

| Role | Starts with |
|---|---|
| Supporter | reads cases, player files and punishments, to answer questions in support |
| Moderator | takes cases and decides the ones they took; kicks and short mutes in game |
| Senior Moderator | also security bans, permanent and IP bans, cases with a security ban, handing cases to others, revoking punishments of lower ranks |
| Admin | also what a score is made of and country, provider and VPN use of a player's connections (both logged), revoking any punishment, the audit log |
| Manager | everything, always; the only role that manages staff, roles and Console accounts. It stays on top and cannot be changed |

Everything done in the Console that changes something lands in the audit log, as do looks at sensitive data.
Sensitive actions need a code from the authenticator app: most of them one from the last few minutes, while
locking, unlocking, approving or resetting a Console account and every change to roles need their own code each
time.

Each catalogue reason has a small icon, which staff see when they pick reasons for a verdict; Managers choose it
when they edit the catalogue.

## Building

Requires JDK 25 (Gradle downloads it if missing) and Node.js 22 or newer for the Console.

```bash
./gradlew build
```

Plugin jars end up in `argos-agent/build/libs/Argos-Agent-*.jar`, `argos-gateway-velocity/build/libs/Argos-Velocity-*.jar`
and `argos-gateway-bungee/build/libs/Argos-BungeeCord-*.jar`; the Core, with the Console inside, in
`argos-core/build/libs/argos-core.jar`. Add `-Pargos.skipConsole=true` to build the Core without Node.js; its API
then works without the web interface.

## Setting up

1. Run the Core (see below) and register every server. The token is printed once:

   ```bash
   java -jar argos-core.jar --add-server=proxy --role=gateway
   java -jar argos-core.jar --add-server=lobby --role=agent
   ```

   Later you can do this in the Console under Manage, Servers.

2. Put the Core's address (e.g. `wss://argos.example.com/agent`) and the token into
   `plugins/argos/config.properties` on the proxy and `plugins/Argos/config.yml` on each game server.
   A single server without proxy sets `standalone: true` in its `config.yml`.
3. Give the first staff member the role Manager once they have joined. Roles live in the Core only;
   permission plugins cannot grant them:

   ```bash
   java -jar argos-core.jar --set-role=Steve --role=manager
   ```

4. Set `ARGOS_PUBLIC_URL` to the address staff open the Console at (e.g. `https://argos.example.com`). Put the
   Core behind a reverse proxy with HTTPS; login cookies are only marked secure when this address starts with
   `https`.
5. The Manager runs `/console setup` in game, opens the link, chooses a password and connects an
   authenticator app. The Core prints a one-time **bootstrap code** to its log while no Manager has a Console
   account; entering it during setup activates the account at once. Every later account waits for a Manager
   to approve it in the Console.

Staff need the permission `argos.console.access` (ops have it) on every server they join, or the Core locks their
Console account: a permission plugin can take Console access away, never give it. Set `console-access-check: false`
in an Agent's `config.yml` on servers whose permissions you do not maintain.

## Commands

| Command | Who | What |
|---|---|---|
| `/report <player>` | everyone | report a player; a book asks for the category and an optional description |
| `/securityban <player> <justification>` | `punish.security_ban` | lock the account until its case is reviewed |
| `/kick <player> <justification>` | `punish.kick` | kick |
| `/mute <player> <minutes> <justification>` | `punish.mute` | mute for up to an hour |
| `/punish <player> <reason>[,<reason>...] [-ip] <justification>` | `punish.in_game` | only in emergency mode, see below; `-ip` needs `punish.ip` |
| `/unpunish <id> <reason>` | `punish.revoke` and a higher rank, or `punish.revoke_any` | revoke; your own punishment within 5 minutes |
| `/history <player>` | `cases.view` | punishments, reports, open case |
| `/console setup` | staff | one-time link to create your Console account |
| `/argos [status\|goto <player>]` | staff; `goto` needs `players.goto` | connection status; go to a player's server |
| `/argos emergency [on <justification>\|off]` | `emergency.switch` | switch the emergency mode, which ends by itself after 24 hours |

Punishments are verdicts of cases in the Console. While the emergency mode is on, `/punish` works in game too, e.g.
when the Console is down during a wave of cheaters. A network that does not use the Console at all can allow
`/punish` permanently with `punishments.in-game=true` in the proxy's `config.properties` (or
`punishments-in-game: true` on a standalone server); game servers behind a proxy cannot switch this on.

All texts are English and can be changed per key in a `messages.properties` in the plugin folder.
Set `appeal` in the proxy's `config.properties` (or in `config.yml` on a standalone server) to a Discord invite or
website, and the ban screen tells banned players where to appeal.

## Anticheats

### Own checks

The Agent brings its own checks, built on [PacketEvents](https://github.com/retrooper/packetevents) (shipped inside
the jar under Argos' package, so it clashes with nothing):

| Category | Checks |
|---|---|
| packets | BadPitch, SelfHit, SameSlot, DoubleSprint: packets a vanilla client never sends |
| inventory | ClosedInventory, InventoryAttack, ChestStealer, AutoArmor |
| timer | Timer (game faster than 20 ticks per second), Blink (movement held back) |
| building | FastPlace, FastBreak, Nuker, ScaffoldAim, HiddenFace |
| xray | XRay: hidden veins of rare ores found with too little digging |
| combat | Reach, Hitbox, AutoClickerCps, AutoClickerPattern |

Reach, Hitbox, Timer and the inventory checks are lag compensated: the Agent pings every player each tick and
judges them by the world their client had seen. Bedrock players and players in creative or spectator mode are not
checked.

Every check starts in **silent mode**: its flags show up in the Console, marked as silent, but count for nothing.
They raise no risk, open no case, alert nobody and set off no action. The Console's page *Manage → Anticheat
checks* shows for each check how the cases of the players it flagged were decided; an unjustified verdict counts
as a false alarm. Once a check has at least 10 decided cases and at most 5 % false alarms, the page says it is
ready, and you switch it on in `plugins/Argos/checks.yml` (`silent: false`). There you can also set what happens
at which violation level: `setback`, `kick` or `suggest-security-ban`, which asks staff with the permission
`punish.security_ban` to look at the player. Argos never bans by itself. Categories switch themselves off while
an anticheat named under `off-with` is installed; packets and timer do so for Grim and Vulcan by default.

### Other anticheats

The Agent reads the flags of [Grim](https://github.com/GrimAnticheat/Grim) (plugin `GrimAC`, API 1.6) and Vulcan
when they are installed. Flags of one check are folded together per minute and weighed into the player's risk;
high ping lowers their weight. The Vulcan bridge is written against Vulcan's documented flag event but has not
been tried on a server yet.

Other plugins report their own checks through `argos-api`:

```java
ArgosApi argos = Bukkit.getServicesManager().load(ArgosApi.class); // null without Argos
if (argos != null) {
    argos.flag(player.getUniqueId(), "myanticheat", "Reach", violations, "3.4 blocks");
}
```

## Local test network

A Core, a Velocity proxy and two Paper servers (`lobby`, `survival`), each started in its own terminal.
Server files live in `run/`, which is created from the templates in `dev/` and ignored by Git.

```bash
./gradlew :argos-core:bootTestRun                # Core and Console on :8080, embedded PostgreSQL (wiped on restart)
./gradlew :argos-gateway-velocity:runVelocity    # Proxy on :25565
./gradlew :argos-agent:runServer                 # lobby on :25566
./gradlew :argos-agent:runSurvival               # survival on :25567
```

The Core fills its empty database with example players, flags, reports and cases, and creates Console accounts
for `DevAdmin` (Manager), `SrMod_Sky` (Senior Moderator), `Mod_Mara` (Moderator) and `Support_Sam`
(Supporter). Their password and TOTP secret are in `argos-core/src/test/resources/application-dev.yml`; add the
secret to an authenticator app and open `http://localhost:8080`.

To work on the Console with instant reloads, keep the Core running and start Vite, which passes API calls on to
the Core:

```bash
cd argos-console
npm ci
npm run dev                                      # http://localhost:5173
```

Paper only starts once you accept the [Minecraft EULA](https://aka.ms/MinecraftEULA). If you agree to it, run
this once before starting the servers; it writes `eula=true` into `run/lobby/eula.txt` and `run/survival/eula.txt`:

```bash
./gradlew acceptMinecraftEula
```

Then connect to `localhost:25565`.

The dev tokens in `dev/` and the dev logins match `argos-core/src/test/resources/application-dev.yml`. Never use
them on a real server.

## Load test

`argos-loadtest` plays a whole network against a Core: a proxy and any number of game servers, each with its own
connection, and players who join, chat, run commands, get flagged, report each other, switch servers and leave.
It raises the player count in stages and measures how fast the Core stores events, whether the plugins' queues
back up, and how fast reports, the dashboard and the case list answer.

```bash
./gradlew :argos-core:loadTestCore      # terminal 1: Core on port 8090, embedded database, 1 GB heap
./gradlew :argos-loadtest:run           # terminal 2: stages of 250 to 8000 players, 2 minutes each
```

Options go after `--args`, e.g. `--args="--stages=1000,4000 --servers=40 --stage-seconds=60"`; see `Scenario`
for the rates per player. The report lands in `argos-loadtest/build/loadtest-report.md`. The load test profile
registers its servers and a Console account with fixed credentials (`application-loadtest.yml`); it is meant
for this local test only.

## Running the Core

The Core needs PostgreSQL. With Docker:

```bash
cd deploy
cp .env.example .env    # then set a real password and ARGOS_PUBLIC_URL
docker compose up -d --build
```

Without Docker, run `java -jar argos-core.jar` and point it at your database with `ARGOS_DB_URL`, `ARGOS_DB_USER`
and `ARGOS_DB_PASSWORD`. Country, provider and VPN status of players stay empty until GeoIP is set up.
