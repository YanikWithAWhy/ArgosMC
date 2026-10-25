package dev.argos.loadtest;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * What the simulator plays, from {@code --key=value} arguments. The defaults describe a busy network; every rate is
 * per online player.
 *
 * @param stages players online in each stage, one after the other
 * @param stageSeconds how long each stage runs; its first {@code rampSeconds} bring players in or out
 * @param chatPerMinute chat messages per player and minute
 * @param commandsPerMinute commands per player and minute
 * @param flaggedShare share of players an anticheat flags; each sends {@code flagClustersPerMinute} clusters
 * @param reportsPerMinute reports per player and minute
 * @param sessionMinutes average time a player stays before leaving; someone new joins in their place
 * @param switchesPerHour server switches per player and hour
 */
record Scenario(String url, int servers, List<Integer> stages, int stageSeconds, int rampSeconds, double chatPerMinute,
        double commandsPerMinute, double flaggedShare, double flagClustersPerMinute, double reportsPerMinute,
        double sessionMinutes, double switchesPerHour, String out) {

    static Scenario parse(String[] args) {
        Map<String, String> values = new TreeMap<>();
        for (String arg : args) {
            if (!arg.startsWith("--") || !arg.contains("=")) {
                throw new IllegalArgumentException("Arguments look like --servers=20, got " + arg);
            }
            values.put(arg.substring(2, arg.indexOf('=')), arg.substring(arg.indexOf('=') + 1));
        }
        Scenario scenario = new Scenario(
                values.getOrDefault("url", "ws://localhost:8090/agent"),
                Integer.parseInt(values.getOrDefault("servers", "20")),
                stages(values.getOrDefault("stages", "250,500,1000,2000,4000")),
                Integer.parseInt(values.getOrDefault("stage-seconds", "120")),
                Integer.parseInt(values.getOrDefault("ramp-seconds", "20")),
                Double.parseDouble(values.getOrDefault("chat-per-minute", "2")),
                Double.parseDouble(values.getOrDefault("commands-per-minute", "1")),
                Double.parseDouble(values.getOrDefault("flagged-share", "0.05")),
                Double.parseDouble(values.getOrDefault("flag-clusters-per-minute", "2")),
                Double.parseDouble(values.getOrDefault("reports-per-minute", "0.005")),
                Double.parseDouble(values.getOrDefault("session-minutes", "20")),
                Double.parseDouble(values.getOrDefault("switches-per-hour", "6")),
                values.getOrDefault("out", "loadtest-report.md"));
        values.keySet().removeAll(List.of("url", "servers", "stages", "stage-seconds", "ramp-seconds",
                "chat-per-minute", "commands-per-minute", "flagged-share", "flag-clusters-per-minute",
                "reports-per-minute", "session-minutes", "switches-per-hour", "out"));
        if (!values.isEmpty()) {
            throw new IllegalArgumentException("Unknown arguments: " + values.keySet());
        }
        return scenario;
    }

    private static List<Integer> stages(String text) {
        List<Integer> stages = new ArrayList<>();
        for (String part : text.split(",")) {
            stages.add(Integer.parseInt(part.strip()));
        }
        return List.copyOf(stages);
    }

    /** Events per second this scenario sends with this many players online, joins and leaves included. */
    double expectedEventsPerSecond(int players) {
        double perPlayerMinute = chatPerMinute + commandsPerMinute + flaggedShare * flagClustersPerMinute
                // Joining: session start, client info, switch and join; leaving: quit and session end.
                + 6 / sessionMinutes
                // A switch: the proxy's switch event, a quit and a join.
                + 3 * switchesPerHour / 60;
        return players * perPlayerMinute / 60;
    }
}
