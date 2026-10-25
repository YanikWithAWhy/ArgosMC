package dev.argos.loadtest;

import com.google.gson.JsonObject;
import dev.argos.common.ArgosLogger;
import dev.argos.common.CoreClient;
import dev.argos.common.CoreConnectionConfig;
import dev.argos.common.CoreRequestException;
import dev.argos.common.Events;
import dev.argos.protocol.EventTypes;
import dev.argos.protocol.Hello;
import dev.argos.protocol.ProtocolVersion;
import dev.argos.protocol.ServerRole;
import dev.argos.protocol.rpc.Actions;
import dev.argos.protocol.rpc.ReportCategories;
import dev.argos.protocol.rpc.ReportRequest;
import dev.argos.protocol.rpc.ReportResult;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * A network that talks to the Core like the real plugins: one proxy and a number of game servers, each with its own
 * connection and token, and players who join, chat, run commands, get flagged, report each other, switch servers
 * and leave. Players are only touched by the thread that calls {@link #tick}.
 */
final class SimulatedNetwork {

    /** Fixed tokens of the load test profile, see LoadTestServers in the Core's tests. */
    private static final String TOKEN_PREFIX = "loadtest-token-";
    /** Reports name players who have been on for a while; the Core has not stored a join of a moment ago yet. */
    private static final long REPORTABLE_AFTER_MILLIS = 10_000;
    private static final List<String> CHECKS = List.of("Reach", "Timer", "Simulation", "BadPacketsA", "Killaura");
    private static final List<String> COMMANDS = List.of("/spawn", "/home", "/warp shop", "/msg Friend hi",
            "/tpa Friend", "/kit daily");
    private static final List<String> CHAT = List.of("hi", "anyone want to trade?", "gg", "where is the shop",
            "lag?", "who wants to build a farm with me", "brb", "nice base");

    private static final class Player {
        final UUID id = UUID.randomUUID();
        final String name;
        final int number;
        final boolean flagged;
        final long joinedAt = System.currentTimeMillis();
        int server;

        Player(int number, int server, boolean flagged) {
            this.number = number;
            this.name = "Load" + number;
            this.server = server;
            this.flagged = flagged;
        }
    }

    private final Scenario scenario;
    private final CoreClient proxy;
    private final List<CoreClient> servers = new ArrayList<>();
    private final List<Player> online = new ArrayList<>();
    private int nextNumber = 1;
    private int target;
    private int rampFrom;
    private long rampStart;
    private long rampEnd;

    final Latencies acks = new Latencies();
    final Latencies reports = new Latencies();
    final AtomicLong events = new AtomicLong();
    final AtomicLong reportsSent = new AtomicLong();
    final Map<String, AtomicInteger> reportFailures = new ConcurrentHashMap<>();
    final AtomicInteger warnings = new AtomicInteger();

    SimulatedNetwork(Scenario scenario) {
        this.scenario = scenario;
        this.proxy = client("load-proxy", ServerRole.GATEWAY);
        for (int i = 1; i <= scenario.servers(); i++) {
            servers.add(client("load-agent-" + i, ServerRole.AGENT));
        }
    }

    private CoreClient client(String name, ServerRole role) {
        Hello hello = new Hello(ProtocolVersion.CURRENT, role, false, false, "ArgosLoadTest", "1", "loadtest");
        CoreClient client = new CoreClient(CoreConnectionConfig.of(scenario.url(), TOKEN_PREFIX + name), hello,
                new ArgosLogger() {
                    @Override
                    public void info(String message) {
                    }

                    @Override
                    public void warn(String message) {
                        warnings.incrementAndGet();
                        System.err.println("[" + name + "] " + message);
                    }

                    @Override
                    public void error(String message, Throwable error) {
                        warnings.incrementAndGet();
                        System.err.println("[" + name + "] " + message + ": " + error);
                    }
                }, null);
        client.onBatchAcknowledged(acks::add);
        return client;
    }

    /** Connects every server; waits up to 30 seconds. */
    void start() throws InterruptedException {
        proxy.start();
        servers.forEach(CoreClient::start);
        long deadline = System.currentTimeMillis() + 30_000;
        while (connected() < servers.size() + 1) {
            if (System.currentTimeMillis() > deadline) {
                throw new IllegalStateException("Only " + connected() + " of " + (servers.size() + 1)
                        + " servers connected. Is the load test Core running (./gradlew :argos-core:loadTestCore)?");
            }
            Thread.sleep(100);
        }
    }

    void close() {
        proxy.close();
        servers.forEach(CoreClient::close);
    }

    int connected() {
        int connected = proxy.isConnected() ? 1 : 0;
        for (CoreClient server : servers) {
            connected += server.isConnected() ? 1 : 0;
        }
        return connected;
    }

    int pending() {
        int pending = proxy.pendingEvents();
        for (CoreClient server : servers) {
            pending += server.pendingEvents();
        }
        return pending;
    }

    long dropped() {
        long dropped = proxy.droppedEvents();
        for (CoreClient server : servers) {
            dropped += server.droppedEvents();
        }
        return dropped;
    }

    int online() {
        return online.size();
    }

    /** Brings the number of players to the target over the ramp time. */
    void target(int players, long now, long rampMillis) {
        rampFrom = online.size();
        target = players;
        rampStart = now;
        rampEnd = now + rampMillis;
    }

    void tick(long now, double seconds) {
        int desired = now >= rampEnd ? target
                : (int) Math.round(rampFrom + (target - rampFrom) * (double) (now - rampStart) / (rampEnd - rampStart));
        while (online.size() < desired) {
            join(new Player(nextNumber++, ThreadLocalRandom.current().nextInt(servers.size()),
                    ThreadLocalRandom.current().nextDouble() < scenario.flaggedShare()));
        }
        while (online.size() > desired) {
            leave(online.get(ThreadLocalRandom.current().nextInt(online.size())));
        }
        double minutes = seconds / 60;
        for (Player player : List.copyOf(online)) {
            if (chance(minutes / scenario.sessionMinutes())) {
                leave(player);
                join(new Player(nextNumber++, ThreadLocalRandom.current().nextInt(servers.size()),
                        ThreadLocalRandom.current().nextDouble() < scenario.flaggedShare()));
                continue;
            }
            if (chance(scenario.chatPerMinute() * minutes)) {
                send(player, EventTypes.CHAT, "message", pick(CHAT));
            }
            if (chance(scenario.commandsPerMinute() * minutes)) {
                send(player, EventTypes.COMMAND, "command", pick(COMMANDS));
            }
            if (player.flagged && chance(scenario.flagClustersPerMinute() * minutes)) {
                flag(player);
            }
            if (chance(scenario.switchesPerHour() * minutes / 60)) {
                switchServer(player);
            }
            if (chance(scenario.reportsPerMinute() * minutes)) {
                report(player, now);
            }
        }
    }

    private void join(Player player) {
        JsonObject session = new JsonObject();
        // From 198.18.0.0/15, the range set aside for benchmarks; the Core hashes it and drops it.
        session.addProperty("ip", "198.18." + ((player.number >> 8) & 255) + "." + (player.number & 255));
        session.addProperty("protocolVersion", 775);
        session.addProperty("virtualHost", "play.example.com");
        emit(proxy, Events.player(EventTypes.SESSION_START, player.id, player.name, session));
        JsonObject info = new JsonObject();
        info.addProperty("brand", "vanilla");
        info.addProperty("locale", "en_us");
        info.addProperty("viewDistance", 12);
        emit(servers.get(player.server), Events.player(EventTypes.CLIENT_INFO, player.id, player.name, info));
        JsonObject switched = new JsonObject();
        switched.addProperty("to", "load-agent-" + (player.server + 1));
        emit(proxy, Events.player(EventTypes.SERVER_SWITCH, player.id, player.name, switched));
        emit(servers.get(player.server), Events.player(EventTypes.PLAYER_JOIN, player.id, player.name, null));
        online.add(player);
    }

    private void leave(Player player) {
        online.remove(player);
        emit(servers.get(player.server), Events.player(EventTypes.PLAYER_QUIT, player.id, player.name, null));
        emit(proxy, Events.player(EventTypes.SESSION_END, player.id, player.name, null));
    }

    private void switchServer(Player player) {
        int from = player.server;
        int to = ThreadLocalRandom.current().nextInt(servers.size());
        if (to == from) {
            return;
        }
        emit(servers.get(from), Events.player(EventTypes.PLAYER_QUIT, player.id, player.name, null));
        JsonObject data = new JsonObject();
        data.addProperty("from", "load-agent-" + (from + 1));
        data.addProperty("to", "load-agent-" + (to + 1));
        emit(proxy, Events.player(EventTypes.SERVER_SWITCH, player.id, player.name, data));
        player.server = to;
        emit(servers.get(to), Events.player(EventTypes.PLAYER_JOIN, player.id, player.name, null));
    }

    private void flag(Player player) {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        JsonObject data = new JsonObject();
        data.addProperty("source", random.nextBoolean() ? "grim" : "argos");
        data.addProperty("check", pick(CHECKS));
        data.addProperty("count", 1 + random.nextInt(40));
        data.addProperty("violations", Math.round(random.nextDouble(1, 30) * 10) / 10.0);
        data.addProperty("ping", 20 + random.nextInt(150));
        data.addProperty("verbose", "simulated");
        emit(servers.get(player.server), Events.player(EventTypes.FLAG, player.id, player.name, data));
    }

    private void report(Player reporter, long now) {
        List<Player> others = online.stream().filter(p -> p.server == reporter.server && p != reporter
                && now - p.joinedAt >= REPORTABLE_AFTER_MILLIS).toList();
        if (others.isEmpty()) {
            return;
        }
        Player target = others.get(ThreadLocalRandom.current().nextInt(others.size()));
        JsonObject evidence = new JsonObject();
        evidence.addProperty("server", "load-agent-" + (reporter.server + 1));
        ReportRequest request = new ReportRequest(reporter.id, reporter.name, target.name, pick(ReportCategories.ALL),
                ThreadLocalRandom.current().nextBoolean() ? "simulated report" : null, evidence);
        long start = System.nanoTime();
        reportsSent.incrementAndGet();
        servers.get(reporter.server).request(Actions.REPORT, request, ReportResult.class)
                .whenComplete((result, error) -> {
                    if (error == null) {
                        reports.add((System.nanoTime() - start) / 1_000_000);
                    } else {
                        Throwable cause = error.getCause() != null ? error.getCause() : error;
                        String code = cause instanceof CoreRequestException known ? known.code() : cause.toString();
                        reportFailures.computeIfAbsent(code, ignored -> new AtomicInteger()).incrementAndGet();
                    }
                });
    }

    private void send(Player player, String type, String key, String value) {
        JsonObject data = new JsonObject();
        data.addProperty(key, value);
        emit(servers.get(player.server), Events.player(type, player.id, player.name, data));
    }

    private void emit(CoreClient client, dev.argos.protocol.Event event) {
        client.send(event);
        events.incrementAndGet();
    }

    private static boolean chance(double probability) {
        return ThreadLocalRandom.current().nextDouble() < probability;
    }

    private static <T> T pick(List<T> values) {
        return values.get(ThreadLocalRandom.current().nextInt(values.size()));
    }
}
