package dev.argos.core.console.api;

import dev.argos.core.blackbox.BlackboxStore;
import dev.argos.core.console.auth.ConsoleAuth.ConsoleUser;
import dev.argos.core.staff.Permission;
import java.util.List;

/**
 * Anticheat flags and what Panoptes caught reach only staff whose role may read them. The rest of a case, a player
 * file or an activity log stays as it is; only these parts are left out.
 */
final class Readable {

    private Readable() {
    }

    static boolean flags(ConsoleUser user) {
        return user.role().has(Permission.FLAGS_VIEW);
    }

    /** Whoever manages Panoptes reads it too. */
    static boolean panoptes(ConsoleUser user) {
        return user.role().has(Permission.PANOPTES_VIEW) || user.role().has(Permission.PANOPTES_MANAGE);
    }

    static Views.CaseRow row(ConsoleUser user, Views.CaseRow row) {
        return row == null || flags(user) ? row : row.withoutFlags();
    }

    static List<Views.CaseRow> rows(ConsoleUser user, List<Views.CaseRow> rows) {
        return flags(user) ? rows : rows.stream().map(Views.CaseRow::withoutFlags).toList();
    }

    static Views.Page<Views.CaseRow> page(ConsoleUser user, Views.Page<Views.CaseRow> page) {
        return flags(user) ? page
                : new Views.Page<>(rows(user, page.items()), page.total(), page.page(), page.pageSize());
    }

    /** A recording a flag started says which check it was; without the permission, only that a check flagged. */
    static BlackboxStore.Summary recording(ConsoleUser user, BlackboxStore.Summary summary) {
        return flags(user) || !"flag".equals(summary.trigger()) ? summary
                : new BlackboxStore.Summary(summary.id(), summary.at(), summary.server(), summary.trigger(), null, 0,
                        summary.replay());
    }
}
