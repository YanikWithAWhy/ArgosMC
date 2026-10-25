package dev.argos.loadtest;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * The load test: plays a network against a Core in stages of growing player counts and measures, per stage, how
 * many events per second the Core takes, how long it needs to store a batch, whether the plugins' queues back up,
 * how fast reports are answered and how fast the Console's dashboard and case list load.
 *
 * <p>Start the Core with {@code ./gradlew :argos-core:loadTestCore}, then this with
 * {@code ./gradlew :argos-loadtest:run}, optionally with {@code --args="--stages=500,1000 --servers=20"}. The
 * report lands in {@code argos-loadtest/build/loadtest-report.md}.
 */
public final class LoadSimulator {

    /** The Console account of the Core's load test profile; local only, see application-loadtest.yml. */
    private static final String OBSERVER = "LoadObserver";
    private static final String OBSERVER_PASSWORD = "loadtest-observer-local-only";
    private static final String OBSERVER_SECRET = "LOADTESTLOADTESTLOADTESTLOADTEST";

    static final long MAX_ACK_P95_MILLIS = 1_000;
    static final long MAX_REQUEST_P95_MILLIS = 1_000;
    /** A queue holding more than this many seconds of events means the Core falls behind. */
    static final double MAX_BACKLOG_SECONDS = 2;
    /** Past this, further stages would only measure a Core that already gave up. */
    static final double GIVE_UP_BACKLOG_SECONDS = 30;
    private static final long TICK_MILLIS = 100;
    private static final long PROBE_MILLIS = 5_000;
    private static final long PROGRESS_MILLIS = 15_000;

    record StageResult(int players, double eventsPerSecond, double expectedPerSecond, Latencies.Summary acks,
            int backlog, long dropped, Latencies.Summary reports, long reportsSent, Map<String, Integer> reportFailures,
            Latencies.Summary dashboard, Latencies.Summary caseList, int consoleFailures, int connected, int servers) {

        boolean keepsUp() {
            return backlog <= expectedPerSecond * MAX_BACKLOG_SECONDS + 500 && dropped == 0 && connected == servers;
        }

        boolean passed() {
            return keepsUp() && acks.percentile(0.95) <= MAX_ACK_P95_MILLIS
                    && (reports.count() == 0 || reports.percentile(0.95) <= MAX_REQUEST_P95_MILLIS)
                    && reportFailures.keySet().stream().allMatch("cooldown"::equals)
                    && dashboard.percentile(0.95) <= MAX_REQUEST_P95_MILLIS
                    && caseList.percentile(0.95) <= MAX_REQUEST_P95_MILLIS
                    && consoleFailures == 0;
        }
    }

    private LoadSimulator() {
    }

    public static void main(String[] args) throws Exception {
        Scenario scenario = Scenario.parse(args);
        SimulatedNetwork network = new SimulatedNetwork(scenario);
        ConsoleProbe console = new ConsoleProbe(scenario.url());
        System.out.println("Connecting " + scenario.servers() + " game servers and a proxy to " + scenario.url());
        network.start();
        console.login(OBSERVER, OBSERVER_PASSWORD, OBSERVER_SECRET);

        ScheduledExecutorService prober = Executors.newSingleThreadScheduledExecutor();
        prober.scheduleWithFixedDelay(console::probe, PROBE_MILLIS, PROBE_MILLIS, TimeUnit.MILLISECONDS);
        List<StageResult> results = new ArrayList<>();
        try {
            for (int players : scenario.stages()) {
                StageResult result = runStage(scenario, network, console, players);
                results.add(result);
                System.out.println(summary(result));
                if (result.backlog() > result.expectedPerSecond() * GIVE_UP_BACKLOG_SECONDS) {
                    System.out.println("The Core fell far behind; skipping the larger stages.");
                    break;
                }
            }
        } finally {
            prober.shutdownNow();
            network.close();
        }
        Path report = Path.of(scenario.out()).toAbsolutePath();
        Files.writeString(report, markdown(scenario, results));
        System.out.println("Report: " + report);
    }

    private static StageResult runStage(Scenario scenario, SimulatedNetwork network, ConsoleProbe console, int players)
            throws InterruptedException {
        System.out.println("Stage: " + players + " players for " + scenario.stageSeconds() + " s");
        long start = System.currentTimeMillis();
        network.target(players, start, scenario.rampSeconds() * 1_000L);
        long eventsBefore = network.events.get();
        long reportsBefore = network.reportsSent.get();
        long droppedBefore = network.dropped();
        network.acks.drain();
        network.reports.drain();
        network.reportFailures.clear();
        console.dashboard.drain();
        console.caseList.drain();
        int consoleFailuresBefore = console.failures;

        long last = start;
        long nextProgress = start + PROGRESS_MILLIS;
        long end = start + scenario.stageSeconds() * 1_000L;
        while (true) {
            long now = System.currentTimeMillis();
            if (now >= end) {
                break;
            }
            network.tick(now, (now - last) / 1000.0);
            last = now;
            if (now >= nextProgress) {
                nextProgress += PROGRESS_MILLIS;
                System.out.printf(Locale.ROOT, "  %3d s: %d online, %d events queued, %d servers connected%n",
                        (now - start) / 1000, network.online(), network.pending(), network.connected());
            }
            Thread.sleep(TICK_MILLIS);
        }
        double seconds = (System.currentTimeMillis() - start) / 1000.0;
        Map<String, Integer> failures = new TreeMap<>();
        network.reportFailures.forEach((code, count) -> failures.put(code, count.get()));
        return new StageResult(players, (network.events.get() - eventsBefore) / seconds,
                scenario.expectedEventsPerSecond(players), network.acks.drain(), network.pending(),
                network.dropped() - droppedBefore, network.reports.drain(), network.reportsSent.get() - reportsBefore,
                failures, console.dashboard.drain(), console.caseList.drain(),
                console.failures - consoleFailuresBefore, network.connected(), scenario.servers() + 1);
    }

    private static String summary(StageResult r) {
        return String.format(Locale.ROOT, "  %s: %.0f events/s, store p95 %d ms, %d queued, report p95 %d ms, "
                        + "dashboard p95 %d ms, case list p95 %d ms", r.passed() ? "passed" : "FAILED",
                r.eventsPerSecond(), r.acks().percentile(0.95), r.backlog(), r.reports().percentile(0.95),
                r.dashboard().percentile(0.95), r.caseList().percentile(0.95));
    }

    private static String markdown(Scenario s, List<StageResult> results) {
        StringBuilder out = new StringBuilder();
        out.append("# Argos load test\n\n");
        out.append(LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))).append(", ")
                .append(s.servers()).append(" game servers and a proxy against ").append(s.url()).append(", ")
                .append(s.stageSeconds()).append(" s per stage.\n\n");
        out.append(String.format(Locale.ROOT, "Per player: %.1f chat messages and %.1f commands a minute, %.0f %% "
                        + "flagged with %.1f clusters a minute, %.3f reports a minute, %.0f minutes per session, %.0f "
                        + "server switches an hour.%n%n", s.chatPerMinute(), s.commandsPerMinute(),
                s.flaggedShare() * 100, s.flagClustersPerMinute(), s.reportsPerMinute(), s.sessionMinutes(),
                s.switchesPerHour()));
        out.append("| Players | Events/s | Store p50 / p95 / max (ms) | Queued at end | Reports | Report p95 (ms) "
                + "| Dashboard p95 (ms) | Case list p95 (ms) | Result |\n");
        out.append("|---:|---:|---|---:|---:|---:|---:|---:|---|\n");
        for (StageResult r : results) {
            out.append(String.format(Locale.ROOT, "| %d | %.0f | %d / %d / %d | %d | %d%s | %d | %d | %d | %s |%n",
                    r.players(), r.eventsPerSecond(), r.acks().percentile(0.5), r.acks().percentile(0.95),
                    r.acks().max(), r.backlog(), r.reportsSent(),
                    r.reportFailures().isEmpty() ? "" : " (failed: " + r.reportFailures() + ")",
                    r.reports().percentile(0.95), r.dashboard().percentile(0.95), r.caseList().percentile(0.95),
                    r.passed() ? "passed" : "failed" + (r.keepsUp() ? "" : ", falls behind")));
        }
        out.append(String.format(Locale.ROOT, "%nA stage passes when 95 %% of event batches are stored within %d ms, "
                        + "the plugins' queues hold no more than %.0f s of events at its end, no events are dropped, "
                        + "every server stays connected, and reports and both Console pages answer within %d ms "
                        + "for 95 %% of requests. \"Store\" is the time from sending a batch to the Core's "
                        + "acknowledgement, which it sends once the batch is in the database.%n",
                MAX_ACK_P95_MILLIS, MAX_BACKLOG_SECONDS, MAX_REQUEST_P95_MILLIS));
        return out.toString();
    }
}
