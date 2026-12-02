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

IP addresses are stored only pseudonymised. The Core keeps keyed hashes (HMAC-SHA256) of the address and its
subnet; the key lives in `data/ip-hash.key` next to the Core and on the login servers (proxy, or a standalone server),
never in the database. Without the key, a hash says nothing about the address. With it, an address can be worked out
again, since there are only about four billion IPv4 addresses, so under the GDPR the hashes are still personal data.
Guard the key like a password. A second key, `data/console.key`, encrypts the staff's two-factor secrets. Back up
both, apart from the database.

To replace a leaked IP hash key, stop the Core, delete `data/ip-hash.key` and start it again; it creates a new one and
sends it to the login servers. Hashes stored before no longer match anything, so IP bans and matches between accounts
start over.

## Cases and the Console

Reports, security bans and anticheat flags land in one case per player. Each case has a **risk** (flags, reports
weighted by the reporter's track record, earlier punishments, a new account, VPN) and an **urgency** (a security
ban grows more urgent every hour, and every case gains a little each day it waits). The queue sorts by both, and
the Console shows every point of the score with its reason. When flags alone push a player's risk past a
threshold, Argos opens a case by itself.

Whoever takes a case closes it with a verdict: justified (with reasons from the punishment catalogue), unjustified
or unclear. Each level of a catalogue reason names its own punishment, so a reason can start with a warning and
end with a ban. Any verdict ends a security ban; a justified one replaces it with the punishment. The players who
reported the case then hear in game that their report led to action, at once or when they next join, without the
punishment (on by default in the verdict window; the text is `notice.report-justified`). Whoever decided can change
the verdict for five minutes. A case put on hold says what it waits for and is back in progress after
at most two weeks.

To follow up what a player did, the player file and each case have an **Activity** tab. It lists the player's
sessions, each with the game servers they went to and how much they wrote, ran and did, and opens into a log of
that visit: server changes, chat, commands, deaths and kills, game mode changes, teleports, dropped items, flags
and reports, in order. *Around this moment*, next to any entry or report, shows what everyone on that server wrote
and did a few minutes before and after, and who was there; opening it is recorded in the audit log. The tab *Team
activity* lists what the staff did about the player: notes, cases, verdicts, punishments and roles. Who only looked
at the score or the connections is shown to those who may read the audit log.

Accounts that played from the same internet connection are **linked**, by the hashed address. A connection that only
a few accounts used links them strongly; one that up to ten used (a shared flat, a school) links them less, and a VPN
or a connection of more accounts only weakly. More than twenty accounts on one connection, such as a Geyser server
without real addresses, link nobody. A strong link to an account that is banned now adds *Linked to a banned account*
to the risk score, and the Panoptes condition of the same name lets a join rule open a case. Argos brings such a rule
along in test mode. The tab *Linked accounts* in the player file shows them, with the permission `players.links`;
every look is recorded in the audit log. Family and friends share connections too, so a link alone proves nothing.
Links come from sessions, so a banned account whose last session is older than the session retention (90 days) is
not linked any more.

Which game events the Agent records is set under `record` in its `config.yml`; chat and commands are always
recorded.

Staff working a case can add **screenshots and clips** to it, in the tab *Evidence*. A screenshot is a PNG, JPEG or
GIF of at most 10 MB and 12 megapixels; the Core reads only its pixels and stores a fresh PNG or JPEG of them, so
nothing hidden in the uploaded file (metadata, scripts, a second file appended to the picture) is kept, and serves it
as a picture that cannot run anything. A clip is a link to YouTube, Twitch, Streamable or Medal; the Core keeps only
the video's ID and builds the link anew, and the video loads from the platform only when someone clicks to play it.
A case holds at most 30 of them; whoever added one, or may hand cases to others, can remove it while the case is
open.

The Agent also keeps a **blackbox**: the last minute of every player in memory, twenty times a second where they
were and looked, their ping, swings, what they held and wore, and the hits they gave and took; and of the mobs,
projectiles, vehicles and items near players ten times a second, and the blocks that were broken, placed or blown
up. Nothing of it leaves the server unless a check flags a player (at most once in five minutes) or someone reports
them (once in 30 seconds). Then the minute is sent to the Core with everyone who was within 48 blocks of that player
(their movements and what they wrote in the public chat) and the terrain along the whole way, also of an Elytra
flight: a corridor of chunks around the path, from below the ground to above the highest point reached. Chunks the
server unloaded meanwhile are loaded again for it, in the background on Paper. A recording is a few hundred KB, a
long flight a few MB.

In the case's *Blackbox* section, **Prepare in game** sends the recording to the server of the network the staff
member is on. That server unpacks it, makes a world of its own (`argos_replay`, deleted whenever the server starts)
and lays down the terrain around the start, while the Console shows how far it got. Then **Watch in game** takes
them in at once, paused at the start: the minute plays again with the players as they looked, the mobs, arrows and
explosions, the items lying around and flying to whoever picks them up, the blocks changing, the recorded player
outlined, and with its sounds: steps, hits, hurt and dying mobs, shots, blocks breaking, explosions, deeper in slow
motion. The hotbar is a row of heads that works like a video player: play and pause in the middle, back and forward
next to it by a jump that a right-click on either changes (0.1 s to 10 s), the speed beside those (right-click
faster, left-click slower, 0.1× to 4×) and a jump to the moment of the flag, the players at the start (go to them,
or see through their eyes), and a red X back. The action bar shows the time and the ping of the player in view at
that moment; the chat shows what the players wrote, when they wrote it, and marks each hit with its distance.
Inventory, game mode and place are kept on disk until the staff member is back, also over a disconnect or a restart.
A prepared replay waits ten minutes. The others in the replay are shown with packets to the viewer only, so it needs
PacketEvents (part of the Agent); what a server version cannot show, such as a kind of animation, is left out
instead of ending the replay. The section also lists the hits given and taken with distance and damage. Recordings
are kept as long as flags (`argos.core.retention.flags`, 90 days). Turn the blackbox off with `record.blackbox:
false` in the Agent's `config.yml`, or only the mobs, projectiles and items with `record.blackbox-entities: false`.

Each staff member sets the Console's look under *Your account → Appearance*: a theme (Argos Light or Dark, or
following the system, and palettes after Material Theme UI: Lighter, Solarized, Oceanic, Palenight, Deep Ocean,
Darker), an accent colour, and the options high contrast, compact and reduce animations. The choice is kept with
their account, so it follows them to every browser.

### Roles and permissions

Managers create roles in the Console (Manage → Roles), order them by rank and give each role permissions,
which count in the Console and in game alike: which commands work, which cases may be decided, which alerts show
up in chat. The rank matters too: a role revokes punishments only of lower ranks (unless it may revoke any),
punishes staff only below it, and hands cases only to its own rank or below. A fresh Core starts with these roles,
which are ordinary roles Managers can change, rename or delete:

| Role | Starts with |
|---|---|
| Supporter | reads cases, player files and punishments, to answer questions in support; of Panoptes only what a rule did, not the texts it caught |
| Moderator | takes cases and decides the ones they took, and sees what Panoptes caught; kicks and short mutes in game |
| Senior Moderator | also security bans, permanent and IP bans, cases with a security ban, handing cases to others, revoking punishments of lower ranks |
| Admin | also what a score is made of and country, provider and VPN use of a player's connections (both logged), revoking any punishment, the audit log |
| Manager | everything, always; the only role that manages staff, roles and Console accounts. It stays on top and cannot be changed |

A role can be set so that its **permanent bans need a second approval** (*Second approval* under *Ban permanently* in
Manage → Roles; on for new roles and whenever *Ban permanently* is switched on). A verdict of such a role that would ban permanently waits for another staff member of at least the
same rank who may ban permanently: the case goes to the status *Waiting for approval*, nobody has it, and nothing is
punished yet. Only staff who may approve it can take it; they open *Review verdict* and approve it, which bans as the
first one decided, or decline it with a reason, which gives the case back to them for a new verdict. The one who asked
can withdraw it until then. Staff of that role cannot ban permanently in game or with an emergency ban either.

### Roles from permission nodes

By default, roles come from permission nodes: give staff the node of their role with your permission plugin on
the proxy (or on a standalone server), e.g.

```
/lpv group mod permission set argos.role.moderator true
```

Each role shows its node under Manage → Roles; the part after `argos.role.` can be changed there. The proxy checks
every player at login, at each server switch and once a minute, and the highest role whose node someone has counts.
A lower role or none takes effect at once; a higher one waits until a Manager confirms it under Staff. Manager is
never given through a node. Whoever has a wildcard such as `*` or `argos.*` has every role node and so asks for
the highest role, which a Manager still confirms; to keep a wildcard holder to their own role nodes, set the
reserved node `argos.role.wildcard-probe` to false for them. On a standalone server the role nodes are off for operators unless
given explicitly. With LuckPerms installed, Argos also notices nodes taken away from staff who are offline and
removes their role at once.

The Console only lets in staff whose role the proxy confirmed in game within the last 24 hours; Managers can turn
this off. Under Manage → Roles, roles can instead be given out in the Console, as before. Switching to the Console
keeps everyone's role; switching to nodes checks everyone online at once and locks staff who are offline out of the
Console until they join.

Everything done in the Console that changes something lands in the audit log, as do looks at sensitive data.
Sensitive actions need a code from the authenticator app: most of them one from the last few minutes, while
locking, unlocking, approving or resetting a Console account and every change to roles need their own code each
time.

Staff can add **passkeys** under *Your account* (a fingerprint, face or PIN on their device, or a security key) and
then log in with them without a password, and use them wherever the Console asks for a code. Passkeys are bound to
the address in `ARGOS_PUBLIC_URL`, so set it before anyone adds one; after moving the Console to another address,
everyone adds theirs again.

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

   Register each game server under the name the proxy gives it: the name in `velocity.toml` under `[servers]`, or in
   BungeeCord's `config.yml` under `servers:` (case does not matter). Argos matches the two by name. A game server may
   only act for players the proxy sees on it, so with a different name, staff commands there are refused; blackbox
   replays need the same names too.

2. Put the Core's address (e.g. `wss://argos.example.com/agent`) and the token into
   `plugins/argos/config.properties` on the proxy and `plugins/Argos/config.yml` on each game server.
   A single server without proxy sets `standalone: true` in its `config.yml`. Whether a server is standalone is
   fixed by the first connection with its token; to change it, replace the token. Each server needs a token of its
   own: when a second server connects with the same token, the first one is disconnected and stays so.

   Use `wss://` through your reverse proxy. Unencrypted `ws://` only works to the same machine (localhost); for
   another machine it needs `core.allow-insecure: true`, since the token and players' addresses would cross the
   network readable.
3. Give the first staff member the role Manager once they have joined. Manager is the one role that never comes
   from a permission node:

   ```bash
   java -jar argos-core.jar --set-role=Steve --role=manager
   ```

4. Set `ARGOS_PUBLIC_URL` to the address staff open the Console at (e.g. `https://argos.example.com`). Put the
   Core behind a reverse proxy with HTTPS; login cookies are only marked secure when this address starts with
   `https`. The Core takes the visitor's address from `X-Forwarded-For` when the request comes from a private or
   loopback address, where the reverse proxy usually is; if yours is elsewhere, set
   `SERVER_TOMCAT_REMOTEIP_INTERNAL_PROXIES` to a pattern of its address. Otherwise the login throttle counts all
   visitors as one.
5. The Manager runs `/console setup` in game, opens the link, chooses a password and connects an
   authenticator app. The Core prints a one-time **bootstrap code** to its log while no Manager has a Console
   account; entering it during setup activates the account at once. Every later account waits for a Manager
   to approve it in the Console. The setup link ends up in the player's client log; it works once and for ten
   minutes. If you collect the Core's logs centrally, note that the bootstrap code is printed there until it is used.

Instead of a code from the authenticator app, staff who are online can confirm a login in game: the Console shows a
four-digit number, and they type it with `/console confirm <number>`; `/console deny` cancels the login. Each staff
member gets at most three such prompts in 15 minutes, and a wrong number counts as a failed login. Turn this off with
`argos.core.console.in-game-confirmation: false` on networks in offline mode, where anyone can join under a staff
member's name.

Staff need the permission `argos.console.access` (ops have it), or the Core locks their Console account: a permission
plugin can take Console access away, never give it. The proxy checks it at login and at every server switch, with that
server as the permission plugin's context, so give the node in the proxy's permission plugin. Game servers behind a
proxy do not report it, so a compromised game server cannot lock anyone out; a standalone server checks it itself.
`/console` is a command of the game server, so whoever types it needs the node there as well.
Manager is never locked this way, since that role never comes from a node either. Set `console.access-check=false` in
the proxy's `config.properties` (or `console-access-check: false` on a standalone server) if its permission plugin
does not hand out the node.

## Commands

| Command | Who | What |
|---|---|---|
| `/report <player>` | everyone | report a player; a book asks for the category and an optional description |
| `/appeal [why]` | muted players | appeal the mute, or see the answer; only while appeals are on |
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

All texts are English and can be changed per key in a `messages.properties` in the plugin folder. Every line Argos writes in the chat starts with `[Argos]`; set `prefix` there to change it, e.g. to
your server's name.
Set `appeal` in the proxy's `config.properties` (or in `config.yml` on a standalone server) to a Discord invite or
website, and the ban screen tells banned players where to appeal; with appeals on in the Core, it points to the
Core's appeal page unless `appeal` is set.

## Appeals

With `ARGOS_APPEALS=true` (`argos.core.appeals.enabled`), banned and muted players can appeal. Banned players use the
appeal page under the Console's address, `/appeal`, with their name and the ban ID from the ban screen; with the same
two they come back later to read the staff's answer. The ban screen points to the page by itself, unless the proxy's config
sets `appeal` to another place. Muted players can also use `/appeal <why>` in game, and `/appeal` alone to see the
answer. Security bans end with the staff's review and are not appealed.

Every ban or mute can be appealed once. Staff see appeals under *Appeals* in the Console; answering them needs the
permission `appeals.decide`, which roles with `punish.revoke` get. They decide in a window like a case's verdict, with
a message for the player and an optional internal note only staff read. Accepting an appeal revokes the punishment
under the usual rules for revoking, so it needs the right to revoke that punishment; turning it down leaves it in
force. Since the name and ID are all it takes, whoever knows both can read the answer; keep internal matters in the
note. The appeal page allows 15 requests per address in 15 minutes.

## Status page

*Manage → Status* shows whether the Core, its database and every server are well: memory and processor of the Core,
how fast the database answers and how busy its connections are, which servers are connected and for how long, the
events each sent per minute over the last hour, and the warnings and errors the Core logged since it started, with
hints such as a proxy that is not connected or a Console without HTTPS. It needs the permission `status.view`, which
Admins have from the start. Everything on it is kept in memory and starts over when the Core restarts.

## The bell

The bell in the Console's bar collects news for each staff member: a case someone gave them or took over from them,
new reports and notes on their cases, verdicts on cases they follow (*Follow* on any case), a verdict waiting for
their review, the answer to their own verdict that waited for approval, a ban wave that carried out their verdict, new
appeals (with `appeals.decide`) and Console access requests (with `staff.manage`). Nobody hears of what they did
themselves, news about cases needs `cases.view`, and news is kept for 90 days. The count is asked for every half
minute; a click on news opens what it is about.

*News* in the account menu, or the gear in the bell, has a switch for each kind of news, grouped into your cases,
cases you follow, second approval, ban waves, appeals and staff; a group shows only with the permissions it needs.
News about a case you have counts as your case's, even if you follow it too. The page also lists the cases you follow,
each with *Unfollow*.

## Notifications

*Manage → Notifications* sends messages to Discord channels through webhooks:

| Event           | Posted when                                                                 |
|-----------------|-----------------------------------------------------------------------------|
| Critical cases  | a case reaches the priority Critical                                        |
| Second approval | a permanent ban waits for a second person                                   |
| Security bans   | staff lock an account, in game or in the Console                            |
| New appeals     | a banned or muted player appeals                                            |
| Panoptes        | a Panoptes rule tells the staff online                                      |
| Ban waves       | a ban wave carries out the verdicts waiting for it                          |
| Emergency mode  | it goes on or off, also when its 24 hours are over                          |
| Lost servers    | a server or proxy is disconnected for over two minutes, and when it is back |

A restart within two minutes is not posted, nor is a server whose token was revoked; servers lost at the same time
share one message. Each webhook chooses which events it gets and can send a test message. Only Discord webhook
addresses are accepted, they are stored encrypted with the Console key, and the messages mention nobody, whatever a
player's name or appeal says. It needs the permission `notifications.manage`.

## Panoptes: rules that watch and act

Panoptes, named after Argos the all-seeing, runs rules on the game servers when something happens to a player. Rules
are set up in the Console under *Manage → Panoptes (Automation)* and need the permission `panoptes.manage`. A rule
waits for its triggers, then walks its blocks from top to bottom: an *if* runs what is under it when its conditions
hold and what is under *otherwise* when they do not, nested as deep as needed; every action reached is done.

```
When: chat message, private message
├─ if the text has a word of the lists and the player played less than 2 hours
│   ├─ block it
│   └─ if this is the 3rd time or more within 10 minutes
│        └─ tell staff, start the count over
└─ if the text has a link and not: has argos.panoptes.links
     └─ shadow block
```

| Triggers | |
|---|---|
| Chat, private message, sign, book, other command | before anyone sees the text |
| Joining a server | once the Core told the server what it knows about the player |
| Anticheat flag | at most once a minute per check; silent checks do not count |
| Reported | someone reported the player |
| Killing a player, dying | the detail is the victim, or the killer or cause such as `lava` |
| Game mode change, teleport | the new game mode; how the player was teleported (command, plugin or portal) |
| Punished, punishment lifted | the detail is the kind, such as `mute`; these rules cannot punish, kick or mute themselves |

| Conditions | |
|---|---|
| Text | a word of the enabled lists (also written with digits, look-alike letters, stretched or spelt out, but not inside other words), words of the rule's own, a link, a regular expression, mostly capitals, the same text again, writing too fast, a long text |
| Count and time | the n-th time the rule got here for the player within some minutes, also only for the same detail (such as three kills of the same victim within two minutes, against spawn killing); time of day and days of the week |
| Player | time played in the network, first joined, earlier punishments, open cases, linked to a banned account, staff, a permission |
| Place and event | server, world, game mode; the detail: the check of a flag, the category of a report, the name of a command, the victim of a kill, and so on |

Conditions combine with *all of* and *any of*, in groups, and each can be turned around with *not*.

| Actions | |
|---|---|
| For the text | let it through and remind the player, censor it (listed words and matches become stars), block it and tell the player why, shadow block it (only the player sees it, as if it was sent) |
| For the player | a message of your own, slowing them down (one text every few seconds for a while) |
| For staff | telling staff online (permission `alerts.panoptes`), opening a case, punishing for a reason from the catalogue, kicking, muting for up to an hour (both with a reason the player sees; never staff), saving a blackbox recording of the minute before |
| Other | running a console command on the server (`%player%`, `%uuid%`, `%server%`, `%rule%`; needs the permission `panoptes.commands`, which no role has from the start), starting the count over, stopping the rules below |

When several rules decide about one text, the strongest wins: remind, censor, block, shadow block. The count follows
a player through the network: the Core tells the other game servers of each hit, and the server a player joins gets
the hits that still count.

A rule in development mode, as every new one starts, only records what it would have done; the Console lists what every rule
did, so a rule can be checked before it acts. A punishment escalates like any other, comes from "Panoptes" and has a
case of its own that is closed with the verdict at once, so the player's history says why and nobody finds it in the
queue. Staff are never punished automatically.

The word lists for 25 languages come from
[List of Dirty, Naughty, Obscene, and Otherwise Bad Words](https://github.com/LDNOOBW/List-of-Dirty-Naughty-Obscene-and-Otherwise-Bad-Words)
(CC BY 4.0); German, English, Spanish, French, Italian, Dutch, Polish, Portuguese, Russian, Turkish and Czech are on
from the start. The Core loads them from GitHub after starting and once a day. More lists can be added by link or as a
text file, and own words typed in. The lists are rough; check what they catch in development mode first.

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
| combat | Reach, Hitbox, AutoClickerCps, AutoClickerPattern, Criticals (hits after hops no jump makes) |
| kill-aura | MultiAura (two targets in one tick), NoSwing (attacks without swinging), AimSnap (head turned onto the target within the tick of the hit) |
| movement | Fly, Speed, NoFall, Jesus, Step, NoSlow (full speed while using an item), Velocity (ignores knockback): plain limits, no physics simulation |

Reach, Hitbox, Timer and the inventory checks are lag compensated: the Agent pings every player each tick and
judges them by the world their client had seen. Bedrock players and players in creative or spectator mode are not
checked.

Every check starts in **silent mode**: its flags show up in the Console, marked as silent, but count for nothing.
They raise no risk, open no case, alert nobody and set off no action. The Console's page *Manage → Anticheat
checks* shows for each check how the cases of the players it flagged were decided; an unjustified verdict counts
as a false alarm. A justified verdict confirms a check only when it punished for a reason the catalogue marks as
cheating (by default Hacking and Unfair modifications); a player punished for insults says nothing about Reach. The
cases can come from anywhere: reports, Grim or Vulcan, security bans, or a case a moderator opened. For a check that
seldom meets a case, the page lists the players it flagged whom no case judges, each with a button for a review case. Once a check has at least 10 decided cases and at most 5 % false alarms, the page says it is
ready, and you switch it on in `plugins/Argos/checks.yml` (`silent: false`). There you can also set what happens
at which violation level: `setback`, `kick` or `suggest-security-ban`, which asks staff with the permission
`punish.security_ban` to look at the player. Argos never bans by itself. Categories switch themselves off while
an anticheat named under `off-with` is installed; packets, timer and movement do so for Grim and Vulcan by default.

The movement checks use generous limits and exempt anything unusual for a while: flying allowed, elytra, riptide,
vehicles, levitation, slow falling, climbing, liquids, cobwebs, slime, ice, knockback and teleports. They catch
blatant cheats; for subtle ones, Grim's simulation of the game's physics is the better tool.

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

## Installation package

`./gradlew releaseZip` packs everything an operator needs into `build/release/argos-<version>.zip`: the Core with a
Dockerfile and a Docker Compose file for it and PostgreSQL, a `.env.example`, a `Caddyfile.example` for HTTPS, the
three plugin jars, and `INSTALL.md` with the steps from an empty server to the first Console login.

## Running the Core

The Core needs PostgreSQL. With Docker:

```bash
cd deploy
cp .env.example .env    # then set a real password and ARGOS_PUBLIC_URL
docker compose up -d --build
```

Without Docker, run `java -jar argos-core.jar` and point it at your database with `ARGOS_DB_URL`, `ARGOS_DB_USER`
and `ARGOS_DB_PASSWORD`. The Core does not start without a database password, or with the placeholder from
`.env.example`. Country, provider and VPN use of players stay unknown until GeoIP is set up (below).

Docker Compose publishes the Core on `127.0.0.1:8080` only, for the reverse proxy on the same machine.

The Core reports its health and metrics on a second port, `8081`, bound to `127.0.0.1` (`ARGOS_MANAGEMENT_PORT`,
`ARGOS_MANAGEMENT_ADDRESS`), never on the Console's port: `/actuator/health` (with `/liveness` and `/readiness`
for orchestrators) and `/actuator/prometheus` for Prometheus, with the usual JVM, HTTP and database metrics and
Argos' own (`argos_servers_connected`, `argos_players_online`, `argos_cases_open` by priority, `argos_cases_unassigned`,
`argos_appeals_open`, `argos_security_bans`, `argos_emergency_active`, `argos_events_received_total` by server).
The root of the port, `http://localhost:8081/`, links to both. Docker Compose uses the health endpoint for its
health check.

To scrape the metrics from another container or machine, set `ARGOS_MANAGEMENT_ADDRESS=0.0.0.0` and
`ARGOS_MANAGEMENT_TOKEN` to a long random token (`openssl rand -hex 32`, at least 32 characters), and allow only
your Prometheus to reach the port. Everything on the port but the index page and the health checks then wants the
token. The Core does not start when the port listens beyond `127.0.0.1` without a token, or when health and metrics
would share the Console's port. Prometheus sends the token like this:

```yaml
scrape_configs:
  - job_name: argos
    metrics_path: /actuator/prometheus
    authorization:
      credentials_file: /etc/prometheus/argos-token
    static_configs:
      - targets: ["core:8081"]
```

If no Manager can log in any more, e.g. after every Manager's account was locked, unlock or delete an account from
the command line:

```bash
java -jar argos-core.jar --unlock-console=Steve
java -jar argos-core.jar --reset-console=Steve   # deletes the account; set up a new one with /console setup
```

On the very first start, before the proxy has ever talked to the Core, `login.allow-when-core-unknown=true` lets
players in while the Core is unreachable, since no bans are known yet. After that, the proxy keeps a copy of all bans
on disk and checks against it.

### GeoIP

With a free MaxMind account, the Console shows country, provider and VPN use of a player's connections, and a VPN
adds to the player's risk. Create a license key on [maxmind.com](https://www.maxmind.com/en/geolite2/signup) and set
`ARGOS_MAXMIND_ACCOUNT_ID` and `ARGOS_MAXMIND_LICENSE_KEY` (with Docker in `.env`). The Core then downloads the
GeoLite2 Country and ASN databases into `data/geoip`, checks them against MaxMind's SHA-256 sums and replaces them
every three days. Addresses are looked up on this machine; none is sent to MaxMind. Instead of the key, you can put
`.mmdb` files into `data/geoip` yourself, e.g. with MaxMind's `geoipupdate`; the status page warns once one is more
than 30 days old.

The free databases do not know VPNs. Argos counts a connection as VPN when it comes from the network of a large
hosting or VPN provider (AWS, Hetzner, OVH, M247, NordVPN and others, see `HostingNetworks`); add more AS numbers
with `ARGOS_GEOIP_HOSTING_ASNS=12345,67890`. With MaxMind's paid Anonymous IP database, set
`ARGOS_GEOIP_EDITIONS=GeoLite2-Country,GeoLite2-ASN,GeoIP2-Anonymous-IP`, and VPNs, proxies and Tor are recognised
on any network.

Country and provider are looked up when a player connects; addresses seen before get them with their next session.
