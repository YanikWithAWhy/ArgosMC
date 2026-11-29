package dev.argos.core.reports;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.argos.common.CoreClient;
import dev.argos.common.CoreRequestException;
import dev.argos.core.CoreIntegrationTest;
import dev.argos.core.RecordingLogger;
import dev.argos.protocol.ServerRole;
import dev.argos.protocol.rpc.Actions;
import dev.argos.protocol.rpc.ErrorCodes;
import dev.argos.protocol.rpc.Payloads;
import dev.argos.protocol.rpc.ReportCategories;
import dev.argos.protocol.rpc.ReportRequest;
import dev.argos.protocol.rpc.ReportResult;
import dev.argos.protocol.rpc.StaffAlert;
import dev.argos.protocol.rpc.Topics;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class ReportFlowTest extends CoreIntegrationTest {

    @Test
    void reportsShareTheTargetsCaseAndAlertTheStaff() throws Exception {
        List<StaffAlert> alerts = new CopyOnWriteArrayList<>();
        CoreClient agent = client(AGENT_TOKEN, ServerRole.AGENT, new RecordingLogger());
        agent.onPush(Topics.STAFF_ALERT, json -> alerts.add(Payloads.fromJson(json, StaffAlert.class)));
        agent.start();
        awaitUntil(agent::isConnected);
        TestPlayer first = player("Rep");
        TestPlayer second = player("Rep");
        TestPlayer target = player("Tgt");

        ReportResult one = report(agent, first, target);
        ReportResult two = report(agent, second, target);

        assertEquals(one.caseId(), two.caseId());
        awaitUntil(() -> alerts.stream().filter(alert -> alert.args().contains(target.name())).count() == 2);
        StaffAlert alert = alerts.getFirst();
        assertEquals("alert.report", alert.key());
        assertEquals("alerts.reports", alert.permission());
        assertEquals(target.name(), alert.teleportTarget());
    }

    @Test
    void sameReporterCannotRepeatAtOnce() throws Exception {
        CoreClient agent = connected(AGENT_TOKEN, ServerRole.AGENT);
        TestPlayer reporter = player("Rep");
        TestPlayer target = player("Tgt");
        report(agent, reporter, target);

        ExecutionException failure = assertThrows(ExecutionException.class, () -> report(agent, reporter, target));

        assertEquals(ErrorCodes.COOLDOWN, assertInstanceOf(CoreRequestException.class, failure.getCause()).code());
    }

    @Test
    void descriptionsHaveALimit() throws Exception {
        CoreClient agent = connected(AGENT_TOKEN, ServerRole.AGENT);
        TestPlayer reporter = player("Wordy");
        TestPlayer target = player("Quiet");

        ExecutionException failure = assertThrows(ExecutionException.class,
                () -> report(agent, reporter, target, "x".repeat(ReportService.MAX_COMMENT_LENGTH + 1)));

        assertEquals(ErrorCodes.INVALID_REQUEST, assertInstanceOf(CoreRequestException.class, failure.getCause()).code());
        report(agent, reporter, target, "flies over the spawn");
    }

    private ReportResult report(CoreClient agent, TestPlayer reporter, TestPlayer target) throws Exception {
        return report(agent, reporter, target, null);
    }

    private ReportResult report(CoreClient agent, TestPlayer reporter, TestPlayer target, String comment)
            throws Exception {
        onAgent(reporter);
        ReportRequest request = new ReportRequest(reporter.id(), reporter.name(), target.name(), ReportCategories.HACKING,
                comment, null);
        return agent.request(Actions.REPORT, request, ReportResult.class).get(10, TimeUnit.SECONDS);
    }
}
