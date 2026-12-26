# Installing Argos

This package holds the Argos Core (with the Console) for Docker, and the plugins for your servers.

```
docker-compose.yml   Core and PostgreSQL
.env.example         settings; copy to .env
Caddyfile.example    HTTPS in front of the Core, with Caddy
core/                the Core and its Dockerfile
plugins/             Argos-Agent.jar (Paper), Argos-Velocity.jar, Argos-BungeeCord.jar
```

You need a Linux server with Docker and Docker Compose, a domain name for the Console, and your Minecraft
servers (Paper 1.21 or newer, behind Velocity or BungeeCord, or a single Paper server).

## 1. Start the Core

```bash
cp .env.example .env     # choose a long database password and set ARGOS_PUBLIC_URL
docker compose up -d --build
docker compose logs -f core
```

The Core listens on `127.0.0.1:8080`. Put a reverse proxy with HTTPS in front of it; with Caddy, copy
`Caddyfile.example`, put your domain in, and run Caddy. The Console is then at `https://your-domain`.

## 2. Set up Argos in the browser

Open `https://your-domain/onboarding` and enter the one-time bootstrap code. The Core prints it between two thick lines
at the end of its start output. Every start makes a new one until it is used, and this command finds the last:

```bash
docker compose logs core | grep -i bootstrap | tail -n 1
```

The setup leads you through five steps:

1. Servers: add your proxy and every game server. Each gets a token of its own, shown once together with the lines for
   its config. Section 3 says where the plugins go. The page shows each server as soon as it connects.
2. Your player: join your network, then choose yourself from the list. You become Manager.
3. Your access: choose a password, connect an authenticator app and keep the backup codes.
4. Team: decide whether staff get their role from a permission node or from the Console.
5. Rules: go through the punishments for each offence and change what does not fit.

From step 4 on you can stop at any time. Sign in again to go on, or use the hint on the overview. Before that, a restart
of the Core or a break of more than four hours asks for the bootstrap code again; your servers stay.

## 3. Install the plugins

- On the proxy: `Argos-Velocity.jar` or `Argos-BungeeCord.jar` into `plugins/`. Start it once, then put the lines from
  the setup into `plugins/argos/config.properties` (`plugins/Argos/config.properties` on BungeeCord).
- On every game server: `Argos-Agent.jar` into `plugins/`. Start it once, then put that server's lines into
  `plugins/Argos/config.yml`. Give it the name your proxy uses for it.
- A single Paper server without proxy also sets `standalone: true` in its `config.yml`.

Restart the servers. The setup and the Core's log show each one connecting.

Guard the proxy's token (or that of a standalone server) like the keys of the Core: whoever connects with it gets the
key behind the hashed IP addresses.

Argos stores no IP addresses, but your servers write them into their own logs. To stop that, set
`enable-player-address-logging = false` in `velocity.toml` and `log-ips=false` in every `server.properties`.
BungeeCord logs them too; let nobody else read its logs, and delete old ones.

## 4. Let your staff in

Staff with a role type `/console setup` in game, open the link, choose a password and connect an authenticator app. A
Manager then approves their account in the Console. Give them `argos.console.access` on the proxy, which checks it, and
on the game servers, where they type the command; operators have it.

## Without the browser

Servers and the first Manager can also be set up on the command line. Each token is printed once:

```bash
docker compose run --rm core --add-server=proxy --role=gateway
docker compose run --rm core --add-server=lobby --role=agent
docker compose run --rm core --set-role=YourName --role=manager     # once you have joined
```

Put the Core's address (`wss://your-domain/agent`) and the token into each plugin's config. Then type `/console setup`
in game, open the link and enter the bootstrap code during the setup.

## Appeals

Set `ARGOS_APPEALS=true` in `.env` and run `docker compose up -d` again. Banned players then appeal on
`https://your-domain/appeal`, and muted players with `/appeal` in game. The ban screen points to the page by itself,
unless `appeal` in the proxy's config names another place.

To make sure that nobody appeals for someone else, the page asks for a code that only stands on the player's own ban
screen. They get it by joining once more, and it works once, for 15 minutes. After that their browser stays signed in
to the page for 30 days, so they can read the answer.

- The code proves something only where Mojang checks the login, so the proxy needs `online-mode = true` (a standalone
  server `online-mode=true` in `server.properties`). Without it the ban screen shows no code, and the log says why; name
  another place to appeal in `appeal` then. Bedrock players who join through Floodgate get a code as well.
- Someone who is only kept out by the IP ban of another account gets no code. Only the banned account can appeal.
- Update the plugin on the proxy together with the Core. An older plugin shows no code.

## GeoIP

For country, provider and VPN use of your players' connections, create a free account on
[maxmind.com](https://www.maxmind.com/en/geolite2/signup) and a license key there. Put the account ID and the key into
`.env` as `ARGOS_MAXMIND_ACCOUNT_ID` and `ARGOS_MAXMIND_LICENSE_KEY` and run `docker compose up -d` again. The Core
downloads the databases and keeps them current; Administer, Status in the Console shows their date. Addresses are looked
up on your server, never sent to MaxMind.

## Monitoring

Health and Prometheus metrics are on port 8081 inside the Core's container. To scrape the metrics from Prometheus
in another container, set `ARGOS_MANAGEMENT_ADDRESS=0.0.0.0` and `ARGOS_MANAGEMENT_TOKEN` (from
`openssl rand -hex 32`) in `.env`, and give Prometheus the token as a bearer token. Never publish port 8081.

## Updating

Back up the database first (see below): an older Core does not work with the database of a newer one. Then replace
`core/argos-core.jar` and the plugin jars with those of the new release, and run:

```bash
docker compose up -d --build
```

## Backups

Back up the database (`docker compose exec postgres pg_dump -U argos argos > argos.sql`) and, apart from it, the
`core-data` volume with the IP hash key and the Console key. Without those keys, stored IP hashes no longer match
and every staff member has to set up their Console account again: delete the old accounts with
`docker compose run --rm core --reset-console=Name`. Never keep both backups in one place; together they give away
players' addresses and the staff's two-factor secrets.

Backups from before Console password hashes were encrypted still hold them unencrypted. Delete those you no longer
need.
