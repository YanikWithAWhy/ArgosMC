package dev.argos.core.reports;

import dev.argos.core.connections.RequestHandler;
import dev.argos.core.staff.Permission;
import dev.argos.core.staff.StaffAlerts;
import dev.argos.protocol.rpc.Actions;
import dev.argos.protocol.rpc.ReportRequest;
import dev.argos.protocol.rpc.ReportResult;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class ReportHandlers {

    @Bean
    RequestHandler reportHandler(ReportService reports, StaffAlerts alerts) {
        return RequestHandler.of(Actions.REPORT, ReportRequest.class, (connection, request) -> {
            ReportService.Filed filed = reports.file(request, request.reporterName(), connection.server().id());
            alerts.send(Permission.ALERTS_REPORTS, "alert.report", List.of(request.reporterName(), filed.target().name(),
                    request.category(), connection.server().name(), String.valueOf(filed.caseId())),
                    filed.target().name());
            return new ReportResult(filed.reportId(), filed.caseId());
        });
    }
}
