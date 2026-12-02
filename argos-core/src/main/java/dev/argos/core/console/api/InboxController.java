package dev.argos.core.console.api;

import dev.argos.core.console.auth.ConsoleAuth.ConsoleUser;
import dev.argos.core.inbox.Inbox;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The bell: each staff member's own news, and marking it read. */
@RestController
@RequestMapping("/api/inbox")
class InboxController {

    private final Inbox inbox;
    private final Access access;

    InboxController(Inbox inbox, Access access) {
        this.inbox = inbox;
        this.access = access;
    }

    /**
     * @param items newest first
     * @param next the id to ask for older ones with, or {@code null} at the end
     */
    record Page(List<Inbox.Item> items, int unread, Long next) {
    }

    /** @param ids those to mark; all of one's news when left out */
    record ReadRequest(List<Long> ids) {
    }

    record Unread(int unread) {
    }

    /**
     * @param topics every topic, see {@link Inbox#TOPICS}
     * @param muted those the user does not want to hear about
     */
    record Settings(List<String> topics, List<String> muted) {
    }

    record SettingsRequest(List<String> muted) {
    }

    @GetMapping
    Page list(ConsoleUser user, @RequestParam(required = false) Long before) {
        access.require(user, null);
        List<Inbox.Item> items = inbox.of(user.id(), before);
        return new Page(items, inbox.unread(user.id()), items.size() == Inbox.PAGE ? items.getLast().id() : null);
    }

    /** Asked for every half a minute by every open Console, so it is one cheap count. */
    @GetMapping("/unread")
    Unread unread(ConsoleUser user) {
        access.require(user, null);
        return new Unread(inbox.unread(user.id()));
    }

    @GetMapping("/settings")
    Settings settings(ConsoleUser user) {
        access.require(user, null);
        return new Settings(Inbox.TOPICS, inbox.muted(user.id()));
    }

    @PutMapping("/settings")
    Settings saveSettings(ConsoleUser user, @RequestBody SettingsRequest request) {
        access.require(user, null);
        return new Settings(Inbox.TOPICS, inbox.mute(user.id(), request == null ? null : request.muted()));
    }

    @GetMapping("/following")
    List<Inbox.Followed> following(ConsoleUser user) {
        access.require(user, null);
        return inbox.following(user.id());
    }

    @PostMapping("/read")
    Unread read(ConsoleUser user, @RequestBody(required = false) ReadRequest request) {
        access.require(user, null);
        inbox.read(user.id(), request == null ? null : request.ids());
        return new Unread(inbox.unread(user.id()));
    }
}
