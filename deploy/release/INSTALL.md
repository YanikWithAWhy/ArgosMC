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

## 2. Register your servers

Each proxy and each game server gets a token of its own. The token is printed once:

```bash
docker compose run --rm core --add-server=proxy --role=gateway
docker compose run --rm core --add-server=lobby --role=agent
```

Later you can do this in the Console under Manage, Servers.

## 3. Install the plugins

- On the proxy: `Argos-Velocity.jar` or `Argos-BungeeCord.jar` into `plugins/`. Start it once, then put the Core's
  address (`wss://your-domain/agent`) and the proxy's token into `plugins/argos/config.properties`.
- On every game server: `Argos-Agent.jar` into `plugins/`. Start it once, then put the address and that server's
  token into `plugins/Argos/config.yml`.
- A single Paper server without proxy also sets `standalone: true` in its `config.yml`.

Restart the servers. The Core's log shows each one connecting.

Guard the proxy's token (or that of a standalone server) like the keys of the Core: whoever connects with it gets the
key behind the hashed IP addresses.

Argos stores no IP addresses, but your servers write them into their own logs. To stop that, set
`enable-player-address-logging = false` in `velocity.toml` and `log-ips=false` in every `server.properties`.
BungeeCord logs them too; let nobody else read its logs, and delete old ones.

## 4. Set up the first Console account

1. Give yourself the role Manager, once you have joined:

   ```bash
   docker compose run --rm core --set-role=YourName --role=manager
   ```

2. Type `/console setup` in game, open the link, choose a password and connect an authenticator app. The command needs
   the permission `argos.console.access` on the game server you are on; operators have it.
3. During setup, enter the one-time bootstrap code from the Core's log. Every start of the Core makes a new one until
   it is used, so take the last:

   ```bash
   docker compose logs core | grep -i bootstrap | tail -n 1
   ```

Your staff then use `/console setup` too; a Manager approves their accounts in the Console. Give them
`argos.console.access` on the proxy, which checks it, and on the game servers, where they type the command.

## Appeals

Set `ARGOS_APPEALS=true` in `.env` and run `docker compose up -d` again. Banned players then appeal on
`https://your-domain/appeal` with their name and the ban ID from the ban screen, and muted players with `/appeal`
in game. The ban screen points to the appeal page by itself, unless the proxy's config names another place.

## GeoIP

For country, provider and VPN use of your players' connections, create a free account on
[maxmind.com](https://www.maxmind.com/en/geolite2/signup) and a license key there. Put the account ID and the key into
`.env` as `ARGOS_MAXMIND_ACCOUNT_ID` and `ARGOS_MAXMIND_LICENSE_KEY` and run `docker compose up -d` again. The Core
downloads the databases and keeps them current; Manage, Status in the Console shows their date. Addresses are looked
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
