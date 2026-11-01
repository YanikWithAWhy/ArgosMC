package dev.argos.core.console.api;

import dev.argos.core.console.auth.ConsoleAuth.ConsoleUser;
import dev.argos.core.notify.NotificationEvent;
import dev.argos.core.notify.Notifications;
import dev.argos.core.staff.Permission;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Discord webhooks for critical cases, appeals and Panoptes. The address never comes back from the Core: it is a
 * secret, so the Console only shows which webhook it is. Changes need a fresh code.
 */
@RestController
@RequestMapping("/api/notifications")
class NotificationController {

    private final Notifications notifications;
    private final Access access;

    NotificationController(Notifications notifications, Access access) {
        this.notifications = notifications;
        this.access = access;
    }

    record EventView(String key, String label, String description) {
    }

    record WebhookView(long id, String name, String urlHint, List<String> events, boolean enabled, Instant createdAt,
            Instant lastSentAt, String lastError) {
    }

    record Overview(List<WebhookView> webhooks, List<EventView> events) {
    }

    /** @param url {@code null} or blank when editing keeps the address */
    record WebhookRequest(String name, String url, List<String> events, Boolean enabled) {
    }

    record TestResult(boolean sent, String error) {
    }

    @GetMapping
    Overview list(ConsoleUser user) {
        access.require(user, Permission.NOTIFICATIONS_MANAGE);
        return overview();
    }

    @PostMapping
    Overview create(ConsoleUser user, @RequestBody WebhookRequest request) {
        access.requireStepUp(user, Permission.NOTIFICATIONS_MANAGE);
        notifications.create(user.id(), request.name(), request.url(), request.events());
        return overview();
    }

    @PutMapping("/{id}")
    Overview update(ConsoleUser user, @PathVariable long id, @RequestBody WebhookRequest request) {
        access.requireStepUp(user, Permission.NOTIFICATIONS_MANAGE);
        notifications.update(user.id(), id, request.name(), request.url(), request.events(),
                request.enabled() == null || request.enabled());
        return overview();
    }

    @DeleteMapping("/{id}")
    Overview delete(ConsoleUser user, @PathVariable long id) {
        access.requireStepUp(user, Permission.NOTIFICATIONS_MANAGE);
        notifications.delete(user.id(), id);
        return overview();
    }

    @PostMapping("/{id}/test")
    TestResult test(ConsoleUser user, @PathVariable long id) {
        access.require(user, Permission.NOTIFICATIONS_MANAGE);
        String error = notifications.test(user.id(), id);
        return new TestResult(error == null, error);
    }

    private Overview overview() {
        List<WebhookView> webhooks = notifications.list().stream()
                .map(w -> new WebhookView(w.id(), w.name(), w.urlHint(),
                        w.events().stream().map(NotificationEvent::key).toList(), w.enabled(), w.createdAt(),
                        w.lastSentAt(), w.lastError()))
                .toList();
        List<EventView> events = Arrays.stream(NotificationEvent.values())
                .map(e -> new EventView(e.key(), e.label(), e.description()))
                .toList();
        return new Overview(webhooks, events);
    }
}
