# Argos
 
**Reports, anticheat, punishments and case management for Minecraft networks.**
 
Argos turns everything that points at a rule break on your network (player reports, anticheat flags, chat filter hits) into
**cases** that staff work through in a web **Console**. A central service, the **Core**, collects what the plugins on your
proxy and game servers see, scores how likely a player cheated and how urgent it is, and enforces the verdicts across the
whole network. Every staff action is checked against roles that live in the Core, and every one of them lands in an audit log.
 
> Version `0.1.0-SNAPSHOT` · wire protocol version 4
 
---
 
## Contents
 
- [Features](#features)
- [Architecture](#architecture)
- [Requirements](#requirements)
- [Installation](#installation)
- [Configuration](#configuration)
- [Commands and permissions](#commands-and-permissions)
- [Roles](#roles)
- [Integrations and API](#integrations-and-api)
- [Security and privacy](#security-and-privacy)
- [Development](#development)
- [Project layout](#project-layout)
- [License](#license)
---
 
## Features
 
### Cases instead of loose reports
- **One open case per player**, bundling all reports, anticheat flags and a security ban against them. Several reports add up.
- **Risk score (0–100) and urgency**, with every point traced back to the factor that caused it: anticheat flags (weighted by
  severity and confidence, halved every two days, discounted for high ping), account age, reports (weighted by how reliable
  the reporter was before), earlier punishments, links to banned accounts, VPN use and a long clean history.
  Urgency grows with security bans, fresh flags while online and the age of the case.
- **Priorities P1 to P4** sort the queue. Argos opens a case by itself once anticheat flags push the risk over a threshold (35 by default).
- **Workflow:** take a case, hand it over, put it on hold, give a verdict (*justified*, *unjustified*, *unclear*). The decider can
  correct a verdict within a short window; reopening takes its punishments back.
- **Second approval:** per role, permanent bans can wait until a second staff member approves them.
- **Ban waves:** verdicts for chosen reasons are carried out together at a random minute within a time window, so cheaters
  cannot tell which cheat gave them away.
- **Reporter feedback:** players who reported a case hear in game when their report led to action.
- **Evidence:** screenshots (re-encoded on upload, see below) and clip links (YouTube, Twitch, Streamable, Medal), staff
  notes, and marked moments in a player's activity.
- **Context view:** everything that happened on a server around a moment (chat, commands, joins, deaths, flags, reports), so
  staff see who started an argument.
### Punishments
- **Catalogue with escalation levels:** each reason has levels, e.g. *Hacking* goes 30 days, 90 days, permanent. Every repeat
  offence moves one level further. Ships with a starter catalogue (hacking, unfair mods, bug abuse, griefing, teaming,
  names/skins, ban evasion, insults, spam, provocation, advertising, hate speech, warning) that Managers can change.
- **Types:** warning, kick, mute, ban, IP ban and **security ban** (locks an account until its case is decided).
- **Verdicts happen in the Console.** In game, staff have the immediate measures `/securityban`, `/kick` and `/mute` (up to
  one hour). `/punish` only works in game while the **emergency mode** is on (ends by itself after 24 hours) or where the
  operator allows it in the proxy's config.
- **Works without the Core:** proxies and servers keep a copy of all active bans and mutes and enforce them on their own,
  across restarts, even while the Core is unreachable.
- **Appeals** (optional): banned players appeal on a public page of the Console, muted players with `/appeal` in game. The
  ban screen shows a one-time code for the page, so only whoever can log in with an account can appeal for it.
### Own anticheat
Packet-based checks via PacketEvents, with lag compensation through transaction pings:
 
| Category | Checks |
|---|---|
| Packets | BadPitch, SelfHit, SameSlot, DoubleSprint |
| Inventory | ClosedInventory, InventoryAttack, ChestStealer, AutoArmor |
| Timer | Timer, Blink |
| Building | FastPlace, FastBreak, Nuker, ScaffoldAim, HiddenFace |
| X-ray | XRay (hidden ore veins found with too little digging) |
| Combat | Reach, Hitbox, AutoClicker (CPS and pattern), Criticals |
| Kill aura | MultiAura, NoSwing, AimSnap |
| Movement | Fly, Speed, NoFall, Jesus, Step, NoSlow, Velocity |
 
- **Every check starts in silent mode:** its flags are stored and shown, but count for nothing. The Console's *Anticheat
  checks* page shows how often players a check flagged were later found innocent. Switch a check live once its false alarm
  rate is low enough.
- Actions per violation level: `setback`, `kick` and `suggest-security-ban`. **Argos never bans by itself.**
- Categories switch off automatically while **Grim** or **Vulcan** is installed, so nothing is flagged twice. Their flags
  flow into Argos instead.
- Bedrock players (Geyser/Floodgate) and players in creative or spectator mode are not checked.
### Blackbox and in-game replay
- Every game server keeps **the last minute of each player in memory**: movement and head rotation 20 times a second, ping,
  swings, items held and worn, hits, nearby players and their public chat, mobs, projectiles, vehicles, changed blocks
  and the terrain along the way.
- It is **only sent to the Core when a player is flagged or reported**. Nothing is sent for anyone else.
- Staff click *Prepare* in the Console and then watch the recording **in game**, in a separate replay world, with a hotbar
  that works like a video player (play/pause, skip, speed, jump to the flag, look through any player's eyes). The replay is
  shown with packets to the viewer alone, and their inventory, position and game mode are saved to disk until they return.
### Panoptes: automatic rules
A rule engine that runs **on the game server before anyone sees a message**:
 
- **Triggers:** chat, private messages, signs, books, commands, join, flag, report, kill, death, game mode change, teleport,
  punishment issued or lifted.
- **Conditions:** word lists, contains, regex, links, caps, repeats, flood, length, counts across the network, time of day,
  playtime, first join, earlier punishments, open reports, banned alts, permissions, staff, server, world, game mode, and
  combinations with *all*/*any*/*not*.
- **Actions:** warn, censor, block, shadow (only the sender sees it), message, slow mode, notify staff, open a case, punish
  from the catalogue, kick, mute (up to one hour), run a console command, save a blackbox recording, reset the count, stop.
- Word lists in 25 languages (LDNOOBW), your own lists, uploads or lists from a URL that refresh daily. Text is normalised
  against the usual tricks (accents, digits for letters, look-alike letters from other alphabets, spaced or stretched letters).
- New rules start in **test mode** and only record what they would have done. Five starter rules (bad words, repeated
  messages, writing too fast, caps, links from new players) are included.
### Console
A web app for staff, served by the Core itself:
 
- **Case queue** with a preview beside it, and case pages with reports, flags, activity, evidence, blackbox data, notes,
  history and the verdict panel
- **Player files** with everything a player did on one **trace**: a timeline with a lane each for visits, chat, game,
  anticheat, reports and staff, to zoom into and filter; also punishments, notes, linked accounts and (for permitted
  roles) country, provider and VPN use of their connections
- **Punishments**, **appeals** and an **inbox** for news about one's own and followed cases
- **Audit log** to search by person, player, action, case, time and text
- **Detect and automate:** anticheat checks, Panoptes rules, ban waves, emergency mode, Discord
- **Administer:** punishment catalogue, team and access, roles, servers and tokens, status page
- **Search** for cases, players and ban IDs from everywhere with `Ctrl K`
- Dark and light themes, accent colours, higher contrast, compact rows and less motion, saved with the account
- Accounts with password plus TOTP, backup codes, **passkeys (WebAuthn)**, or confirming the login in game
### Operations
- **Discord webhooks** for critical cases, second approvals, security bans, appeals, Panoptes, ban waves, emergency mode and
  lost servers
- **Health checks and Prometheus metrics** on a separate management port
- **Status page** with connected servers, events per minute and the Core's last warnings and errors
- **Data retention** with monthly partitions for the large tables
---
 
## Architecture
 
```mermaid
flowchart LR
    subgraph network["Minecraft network"]
        proxy["Argos Gateway<br/>Velocity or BungeeCord"]
        lobby["Argos Agent<br/>Paper or Spigot"]
        game["Argos Agent<br/>Paper or Spigot"]
    end
    core["Argos Core<br/>Spring Boot, Java 25"]
    db[("PostgreSQL")]
    console["Argos Console<br/>staff web app"]
 
    proxy -- "WebSocket /agent" --> core
    lobby -- "WebSocket /agent" --> core
    game -- "WebSocket /agent" --> core
    core --- db
    console -- "HTTPS /api" --> core
```
 
| Component | Runs on | Job |
|---|---|---|
| **Core** | Its own server (Docker) | Stores everything in PostgreSQL, scores risk, runs the case workflow, enforces every permission, serves the Console and its API |
| **Gateway** | Velocity or BungeeCord | Checks logins against bans (also by IP), reports sessions and server switches, checks staff role nodes and Console access, carries out kicks and moves |
| **Agent** | Every Spigot/Paper server | Reports, mutes, the player timeline, own anticheat, Grim/Vulcan bridges, Panoptes, blackbox and replays, staff alerts and commands |
| **Console** | Browser | Case queue, player files, administration |
 
The plugins talk to the Core over **one WebSocket each**, with JSON messages. Each server authenticates with **its own
token**. Events go out in batches and are resent until the Core confirms them; whatever is undelivered at shutdown is
written to a buffer file and sent after the next start. The Core pushes changes (punishments, staff, rules) back, plus a
regular digest so a server that missed a push catches up.
 
A **single Paper server without a proxy** works too: set `standalone: true` and the Agent also takes over the Gateway's job.
 
---
 
## Requirements
 
| | |
|---|---|
| **Core** | Linux server with Docker and Docker Compose (image: Java 25, PostgreSQL 17), a domain and a reverse proxy with HTTPS, e.g. Caddy |
| **Game servers** | Spigot or Paper **1.21 or newer** (also 26.x), Java 21+. Some client details are only available on Paper |
| **Proxy** | Velocity 4 (Java 25) or BungeeCord |
| **Optional** | LuckPerms, Floodgate/Geyser, GrimAC, Vulcan, a free MaxMind account for GeoIP |
| **Building** | A JDK for Gradle (the toolchain fetches JDK 25 by itself), Node.js 22.22+ for the Console |
 
---
 
## Installation
 
The short version is below. The full guide ships with the release as [`deploy/release/INSTALL.md`](deploy/release/INSTALL.md).
 
### 1. Build the release package
 
```bash
./gradlew releaseZip
```
 
This creates `build/release/argos-<version>.zip` with:
 
```
docker-compose.yml   Core and PostgreSQL
.env.example         settings; copy to .env
Caddyfile.example    HTTPS in front of the Core
core/                the Core and its Dockerfile
plugins/             Argos-Agent.jar, Argos-Velocity.jar, Argos-BungeeCord.jar
INSTALL.md           the full guide
```
 
### 2. Start the Core
 
```bash
cp .env.example .env          # set ARGOS_DB_PASSWORD and ARGOS_PUBLIC_URL
docker compose up -d --build
docker compose logs -f core
```
 
The Core listens on `127.0.0.1:8080` only. Put a reverse proxy with HTTPS in front of it, e.g. with `Caddyfile.example`.
The Console is then at `https://your-domain`.
 
### 3. Set up Argos in the browser
 
Open `https://your-domain/onboarding` and enter the one-time bootstrap code. The Core prints it between two thick lines
at the end of its start output, and this command finds it:
 
```bash
docker compose logs core | grep -i bootstrap | tail -n 1
```
 
The setup then leads you through five steps:
 
1. **Servers:** add your proxy and your game servers. You get each server's token with the lines for its config, and see it
   connect.
2. **Your player:** join your network and choose yourself from the list. You become Manager.
3. **Your access:** choose a password and connect an authenticator app.
4. **Team:** decide whether roles come from permission nodes or from the Console, and give your staff theirs.
5. **Rules:** go through the punishment catalogue and change what does not fit.
 
From step 4 on you can leave and go on later: sign in again, or use the hint on the overview.
 
The plugins go here; start each server once so the config is written:
 
| Where | Jar | Config |
|---|---|---|
| Velocity | `Argos-Velocity.jar` | `plugins/argos/config.properties` |
| BungeeCord | `Argos-BungeeCord.jar` | `plugins/Argos/config.properties` |
| Every game server | `Argos-Agent.jar` | `plugins/Argos/config.yml` |
 
> Add each game server under **the same name your proxy uses for it**. The Core uses that name to tell which server a
> player is on. Later you can add servers in the Console under *Administer → Servers*.
 
### 4. Let your staff in
 
Staff with a role type `/console setup` in game and open the link (needs `argos.console.access`; operators have it). A
Manager approves their accounts in the Console.
 
### Without the browser
 
The same works on the command line. Each token is shown **once**:
 
```bash
docker compose run --rm core --add-server=proxy --role=gateway
docker compose run --rm core --add-server=lobby --role=agent
docker compose run --rm core --set-role=YourName --role=manager     # after joining once
```
 
Then type `/console setup` in game, open the link and enter the bootstrap code there.
 
---
 
## Configuration
 
### Core (environment variables, `.env`)
 
| Variable | Default | Meaning |
|---|---|---|
| `ARGOS_DB_URL` | `jdbc:postgresql://localhost:5432/argos` | Database |
| `ARGOS_DB_USER` | `argos` | Database user |
| `ARGOS_DB_PASSWORD` | – | **Required.** The Core refuses to start without one or with the placeholder `change-me` |
| `ARGOS_PUBLIC_URL` | `http://localhost:8080` | Address of the Console; setup links point here, and cookies are secure when it starts with `https` |
| `ARGOS_PORT` | `8080` | Port of the Console, the API and the plugin WebSocket |
| `ARGOS_APPEALS` | `false` | Turns on appeals on `/appeal` and in game; players must be able to open `ARGOS_PUBLIC_URL` |
| `ARGOS_MAXMIND_ACCOUNT_ID`, `ARGOS_MAXMIND_LICENSE_KEY` | empty | With both set, the Core downloads the GeoLite2 databases and keeps them up to date |
| `ARGOS_GEOIP_EDITIONS` | `GeoLite2-Country,GeoLite2-ASN` | Add `GeoIP2-Anonymous-IP` if your MaxMind account includes it |
| `ARGOS_GEOIP_HOSTING_ASNS` | empty | More AS numbers that count as VPN or hosting |
| `ARGOS_MANAGEMENT_PORT` | `8081` | Health checks and Prometheus metrics |
| `ARGOS_MANAGEMENT_ADDRESS` | `127.0.0.1` | Set to `0.0.0.0` only for Prometheus in your internal network, never publish the port |
| `ARGOS_MANAGEMENT_TOKEN` | empty | Bearer token for the metrics, at least 32 characters. **Required** as soon as the management port listens beyond localhost |
 
More settings are Spring properties under `argos.core.*`, e.g. as `--argos.core.retention.events=60d` or as the
environment variable `ARGOS_CORE_RETENTION_EVENTS=60d`:
 
| Property | Default | Meaning |
|---|---|---|
| `cases.auto-open-risk` | `35` | Risk from which Argos opens a case by itself |
| `punishments.combine` | `SUM` | How durations of several reasons of the same kind add up (`SUM` or `LONGEST`) |
| `console.session-lifetime` / `console.session-idle-timeout` | `12h` / `2h` | Login lifetime |
| `console.step-up-window` | `10m` | How long a fresh code unlocks sensitive actions |
| `console.setup-link-lifetime` | `10m` | Validity of `/console setup` links |
| `console.in-game-confirmation` | `true` | Confirming Console logins in game. **Turn it off on offline-mode networks** |
| `retention.events` / `sessions` / `flags` | `30d` / `90d` / `90d` | Retention (flags also cover blackbox recordings) |
| `retention.ip-hashes` / `audit-log` | `365d` / `365d` | Retention |
 
The `core-data` volume (`/app/data`) holds the **IP hash key** and the **Console key**. Back it up separately from the database:
without it, stored IP hashes no longer match and every staff member has to set up their Console account again. Never keep both
backups in one place; together they give away players' addresses and the staff's two-factor secrets.
 
### Proxy (`config.properties`)
 
| Key | Default | Meaning |
|---|---|---|
| `core.url` | `ws://localhost:8080/agent` | Address of the Core, e.g. `wss://argos.example.com/agent` |
| `core.token` | empty | Token of this proxy |
| `core.allow-insecure` | `false` | Allow unencrypted `ws://` to another machine (only for trusted private networks) |
| `login.allow-when-core-unknown` | `true` | Let players in while no punishments are known yet (first start with the Core unreachable) |
| `punishments.in-game` | `false` | Allow `/punish` in game at any time, not only in emergency mode |
| `appeal` | empty | Another place to appeal (Discord invite, website), shown on the ban screen instead of the Core's appeal page and its code |
| `console.access-check` | `true` | Lock Console accounts of staff without `argos.console.access` |
 
`punishments.in-game` and the Console access check only count from the proxy (or a standalone server), so a game server
behind the proxy can neither switch in-game punishments on nor lock anyone out of the Console.
 
### Game server (`config.yml`)
 
| Key | Default | Meaning |
|---|---|---|
| `core.url`, `core.token`, `core.allow-insecure` | | As on the proxy |
| `standalone` | `false` | `true` on a single server without a proxy |
| `allow-when-core-unknown`, `punishments-in-game`, `console-access-check` | `true`, `false`, `true` | Standalone only, as on the proxy |
| `appeal` | empty | Standalone only, as on the proxy |
| `reports.cooldown-seconds` | `60` | Wait between two reports |
| `record.deaths`, `game-modes`, `teleports`, `item-drops` | `true` | What appears in the player timeline (chat and commands always do) |
| `record.blackbox`, `record.blackbox-entities` | `true` | Blackbox recording, with or without mobs and projectiles |
| `hidden-commands` | `login`, `register`, `2fa`, … | Commands never sent to the Core because they contain passwords |
| `muted-commands` | `msg`, `tell`, `r`, `me`, … | Commands a muted player cannot use |
 
The anticheat is configured in `plugins/Argos/checks.yml` (per check: `enabled`, `silent`, `decay`, `actions`, `options`).
In-game texts are English; a `messages.properties` in the plugin folder overrides single keys. The key `prefix`, which
stands in front of every chat line, can have a gradient: `<gradient:#8C8C8C:#FFFFFF>[&lArgos&r]</gradient>`.
 
---
 
## Commands and permissions
 
### In game
 
| Command | Who | What it does |
|---|---|---|
| `/report <player>` | Everyone | Opens a book to pick a category (hacking, chat, bug abuse, name/skin, other) and add a description |
| `/appeal [reason]` | Muted players | Appeals a mute, or shows how the appeal stands |
| `/console setup` | `argos.console.access` | One-time link to create a Console account |
| `/console confirm <number>` / `deny` | `argos.console.access` | Confirms or cancels a Console login |
| `/securityban <player> <justification>` (`/sban`) | Staff | Locks an account until its case is decided |
| `/kick <player> <justification>` | Staff | Kicks a player |
| `/mute <player> <minutes> <justification>` | Staff | Mutes for up to 60 minutes |
| `/punish <player> <reason>[,<reason>…] [-ip] <justification>` | Staff | Punishes from the catalogue; only in emergency mode or when allowed |
| `/unpunish <id> <reason>` | Staff | Revokes a punishment |
| `/history <player>` | Staff | Shows playtime, reports, open case and punishments |
| `/argos status` | Staff | Shows whether the server is connected to the Core |
| `/argos goto <player>` | Staff | Moves you to the player, across servers |
| `/argos emergency [on <justification> \| off]` | Staff | Shows or switches the emergency mode |
 
**Bukkit permissions:** `argos.staff` only makes the staff commands visible. Argos grants it itself to everyone with a staff
role, and giving it out with a permission plugin grants nothing: **the Core checks every action against its own roles.**
`argos.console.access` (default: op) is needed to use the Console. A permission plugin can take Console access away this
way, but never give it.
 
### Core command line
 
Each of these runs once and exits (with Docker: `docker compose run --rm core <option>`):
 
```bash
java -jar argos-core.jar --add-server=lobby --role=agent     # or --role=gateway; prints the token once
java -jar argos-core.jar --set-role=Steve --role=manager
java -jar argos-core.jar --remove-role=Steve
java -jar argos-core.jar --unlock-console=Steve
java -jar argos-core.jar --reset-console=Steve
```

A Manager's role cannot be taken away here, only by another Manager in the Console. If no other Manager is left, make one
first with `--set-role=<name> --role=manager`.
 
---
 
## Roles
 
Roles live in the Core. Managers create them, order them by rank and choose from 42 fine-grained permissions in
groups such as cases, notes and evidence, players, punishments, in-game alerts and administration. Ranks decide who may act
on whom: by default only a higher rank punishes staff or revokes a punishment, and cases go to the same rank or below.
These rules, the correction window and the second approval can be set per role.
 
| Default role | Rank |
|---|---|
| Supporter | 10 |
| Moderator | 20 |
| Senior Moderator | 30 |
| Admin | 40 |
| **Manager** | owner role: always has every permission, cannot be changed or deleted |
 
**Roles from permission nodes:** roles can also come from nodes such as `argos.role.moderator`, handed out with LuckPerms (or
another permission plugin) on the proxy. A lower role takes effect at once, a higher one waits until a Manager confirms it.
Whoever has a wildcard such as `*` has every role node, so they count for the highest role below Manager; the probe node
`argos.role.wildcard-probe` detects that. To leave someone with `*` out, set `argos.role.*` to `false` for them.

**Manager** never comes from a node and never goes with one. Only another Manager can take the role away, and only in the
Console. While someone is Manager, the role their nodes would give them does not count, and nobody is asked to confirm it.
Handing out roles, managing servers and tokens, and Console accounts stay with the Manager, so nobody can raise themselves.
 
---
 
## Integrations and API
 
| Integration | What Argos does with it |
|---|---|
| **PacketEvents** | Packet layer of the own checks, bundled and relocated in the Agent jar, so it does not clash with another copy |
| **GrimAC** | Grim's flags flow into Argos; overlapping own categories switch off |
| **Vulcan** | Same as Grim, read through reflection (untested against a live Vulcan installation) |
| **LuckPerms** | Role nodes of offline staff, changes heard network-wide, server context for the Console access check |
| **Floodgate / Geyser** | Recognises Bedrock players and leaves them out of the own checks |
| **MaxMind GeoLite2** | Country, provider and VPN use, looked up locally; no address is sent to MaxMind |
| **Discord** | Webhooks with per-webhook choice of events |
| **Prometheus** | Metrics on the management port, including `argos_events_received` per server |
 
### API for other plugins
 
Feed flags of your own anticheat into the risk score:
 
```java
ArgosApi argos = Bukkit.getServicesManager().load(ArgosApi.class); // null without Argos
if (argos != null) {
    argos.flag(player.getUniqueId(), "myanticheat", "Reach", violations, "3.4 blocks");
}
```
 
Add `softdepend: [Argos]` to your `plugin.yml` and compile against `argos-api` (`compileOnly`). The Agent ships the classes
itself. Argos folds the flags of one check per player over a minute. The jar is built to `argos-api/build/libs/` and is part
of the CI artifacts; it is not published to a Maven repository yet.
 
---
 
## Security and privacy
 
- **No IP addresses are stored**, only keyed hashes. That is enough to find accounts on the same connection and to enforce IP
  bans. The address is hashed and looked up once on arrival, then dropped. The key lives in a file next to the Core and in
  the memory of the login servers (the proxy, or a standalone server), never in the database.
- **Guard the IP hash key like a password.** Without it, a hash says nothing about the address. With it, an address can be
  worked out again, since there are only about four billion IPv4 addresses, so under the GDPR the hashes are still personal
  data. The token of a login server is just as sensitive: the Core sends the key to whoever connects with it.
- **Your servers' own logs** are beyond Argos. Unless told otherwise, Velocity and Paper write players' addresses into them,
  readable without any key: set `enable-player-address-logging = false` in `velocity.toml` and `log-ips=false` in every
  `server.properties`. BungeeCord logs them too; let nobody else read its logs, and delete old ones.
- **Linked accounts are hints, never proof:** how sure a link is depends on how many accounts shared the connection and
  whether it is a VPN or hosting network.
- **Viewing connection details** (country, provider, VPN) needs its own permission and a fresh code each time, and is logged.
- **Server tokens** and **Console sessions** are stored only as hashes. TOTP secrets and password hashes are
  encrypted with the Console key, which is kept outside the database too, so a database leak alone gives nobody a working
  second factor or a hash to guess passwords with.
- **Console logins:** passwords with PBKDF2-HMAC-SHA256 (600,000 iterations), a second factor always, login throttling
  (5 failures per name or 20 per address in 15 minutes), sensitive actions need a fresh code, new accounts need a Manager's
  approval. Accounts stop working when their owner loses the staff role.
- **Passwords that are easy to guess** are refused, such as a common word or name with a year behind it.
- **Browser hardening:** HttpOnly, `SameSite=Strict` and `__Host-` cookies, a custom header against cross-site requests, a
  strict Content Security Policy, no framing.
- **Uploads:** only PNG, JPEG and GIF, recognised by their bytes and written again from scratch, so metadata or anything
  hidden in the file does not survive. Clip links are rebuilt from the video ID alone.
- **Compromised game servers** can only speak for players who are actually on them; where players are comes from the proxy.
- **Unencrypted `ws://`** only works to the local machine unless explicitly allowed.
- **The Core refuses to start** without a database password, or with health/metrics reachable from outside without a token.
- **Audit log:** every staff action, append only.
- **Supply chain:** npm packages may not run install scripts, versions are pinned exactly, CI runs `npm audit`, GitHub
  Actions are pinned to commit SHAs and Dependabot updates them weekly.

### Replacing a leaked IP hash key

1. If the token of a login server may have leaked, replace it first (*Administer → Servers*). Otherwise the new key leaks the same
   way.
2. Stop the Core and delete the stored hashes. Whoever has the old key could still work out the addresses behind them, and
   those of IP bans are otherwise kept for good:

   ```sql
   BEGIN;
   UPDATE sessions SET ip_hash_id = NULL WHERE ip_hash_id IS NOT NULL;
   UPDATE punishments SET ip_hash_id = NULL WHERE ip_hash_id IS NOT NULL;
   DELETE FROM ip_hashes;
   COMMIT;
   ```

3. Delete `ip-hash.key` from the Core's data folder (the `core-data` volume) and start the Core. It creates a new key and
   sends it to the login servers.

IP bans then only keep out the banned account itself, and links between accounts start over. Older backups of the database
still hold the old hashes.

---
 
## Development
 
```bash
./gradlew build                                   # everything, including the Console and all tests
./gradlew :argos-core:build -Pargos.skipConsole=true   # the Core without Node.js
```
 
The tests start an embedded PostgreSQL, so neither Docker nor an installed database is needed.
 
Build outputs:
 
| Module | Jar |
|---|---|
| Core | `argos-core/build/libs/argos-core.jar` |
| Agent | `argos-agent/build/libs/Argos-Agent-<version>.jar` |
| Velocity | `argos-gateway-velocity/build/libs/Argos-Velocity-<version>.jar` |
| BungeeCord | `argos-gateway-bungee/build/libs/Argos-BungeeCord-<version>.jar` |
 
### Local test network
 
A complete network on your machine: Core, Velocity proxy and two Paper servers (Minecraft 26.3). Run each command in its
own terminal:
 
```bash
./gradlew acceptMinecraftEula                     # once, only if you agree to the Minecraft EULA
./gradlew :argos-core:bootTestRun                 # Core on :8080 with embedded PostgreSQL and example data
./gradlew :argos-gateway-velocity:runVelocity     # proxy on :25565, with LuckPerms
./gradlew :argos-agent:runServer                  # "lobby" on :25566
./gradlew :argos-agent:runSurvival                # "survival" on :25567
```
 
The configs come from `dev/` and are copied to `run/` (existing files are kept). The dev Core forgets everything on restart
and seeds example staff, players, cases and a sample blackbox recording. You can log into the Console as `DevAdmin`
(Manager), `SrMod_Sky`, `Mod_Mara` or `Support_Sam`; password and TOTP secret are in
`argos-core/src/test/resources/application-dev.yml`. **Use these only locally.**
 
The dev Core also writes a code for the appeal page to its output, so you can try `/appeal` as a banned example player
without joining the game.

To try the setup at `/onboarding`, start the Core without example data. The servers from `dev/` are registered already;
the bootstrap code stands between two thick lines at the end of its output:
 
```bash
./gradlew :argos-core:bootTestRun --args="--spring.profiles.active=onboarding --spring.config.additional-location=classpath:application-dev.yml"
```
 
### Console with hot reload
 
```bash
cd argos-console
npm ci
npm run dev        # http://localhost:5173, passes /api to the Core on :8080
```

Start the Core with `-Pargos.skipConsole=true` for this. It starts faster, and its links then lead to `localhost:5173`.
 
### Load test
 
```bash
./gradlew :argos-core:loadTestCore                # Core on :8090 with embedded PostgreSQL, -PcoreHeap=1g
./gradlew :argos-loadtest:run --args="--stages=500,1000 --servers=20"
```
 
The simulator plays a network in stages of growing player counts (chat, commands, flags, reports, server switches) and
measures events per second, batch latency, report round trips and Console page loads. The report lands in
`argos-loadtest/build/loadtest-report.md`.
 
### CI
 
GitHub Actions builds and tests every push to `main` and every pull request and uploads the plugin and Core jars as
artifacts.
 
---
 
## Project layout
 
```
argos-core/               Core: Spring Boot, PostgreSQL (Flyway), WebSocket, REST API, Console hosting
argos-console/            Console: React 19, Vite, Base UI, Motion, TanStack Query
argos-agent/              Agent for Spigot/Paper: reports, anticheat, Panoptes, blackbox, replays
argos-gateway-common/     Gateway logic, independent of the proxy software
argos-gateway-velocity/   Gateway for Velocity
argos-gateway-bungee/     Gateway for BungeeCord
argos-common/             Shared plugin code: Core client, punishment cache, login guard, role nodes
argos-protocol/           Messages between plugins and Core, replay format, IP hashing
argos-api/                Public API for other plugins
argos-loadtest/           Load simulator
build-logic/              Gradle conventions
deploy/                   Docker Compose, Dockerfile, Caddy example, release INSTALL.md
dev/                      Configs of the local test network
```
 
---
 
## License
 
No license has been chosen yet. Until there is one, all rights are reserved.
 
