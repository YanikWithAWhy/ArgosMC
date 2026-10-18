package dev.argos.protocol.rpc;

import java.util.List;

public final class ReportCategories {

    public static final String HACKING = "hacking";
    public static final String CHAT = "chat";
    public static final String BUG_ABUSE = "bug_abuse";
    public static final String NAME_OR_SKIN = "name_or_skin";
    public static final String OTHER = "other";

    public static final List<String> ALL = List.of(HACKING, CHAT, BUG_ABUSE, NAME_OR_SKIN, OTHER);

    private ReportCategories() {
    }
}
