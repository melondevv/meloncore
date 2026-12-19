package dev.melondev.meloncore.modules.moderation;

import dev.melondev.meloncore.api.model.AuditEntry;
import dev.melondev.meloncore.core.audit.AuditLogService;
import dev.melondev.meloncore.core.gui.GuiEngine;
import dev.melondev.meloncore.core.gui.ItemBuilder;
import dev.melondev.meloncore.core.gui.PagedMenu;
import dev.melondev.meloncore.core.message.MessageService;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Paginated staff audit viewer backed by {@link AuditLogService#recent(int)}.
 */
public final class AuditLogMenu extends PagedMenu<AuditEntry> {

    private final AuditLogService auditLog;
    private final Runnable backAction;

    public AuditLogMenu(
            MessageService messages,
            GuiEngine guiEngine,
            AuditLogService auditLog,
            Runnable backAction
    ) {
        super(
                messages.parse("<#1B1F24>Audit Log <#9CA3AF>(latest 100)"),
                "meloncore.audit.view",
                messages,
                guiEngine
        );
        this.auditLog = Objects.requireNonNull(auditLog, "auditLog");
        this.backAction = backAction;
    }

    @Override
    protected List<AuditEntry> loadItems(Player viewer, String filterQuery) {
        List<AuditEntry> recent = auditLog.recent(100);
        if (filterQuery == null || filterQuery.isBlank()) {
            return recent;
        }
        String needle = filterQuery.toLowerCase(Locale.ROOT);
        return recent.stream().filter(entry -> matches(entry, needle)).toList();
    }

    private static boolean matches(AuditEntry entry, String needle) {
        return contains(entry.actorName(), needle)
                || contains(entry.module(), needle)
                || contains(entry.action(), needle)
                || contains(entry.target(), needle)
                || contains(entry.details(), needle);
    }

    private static boolean contains(String value, String needle) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(needle);
    }

    @Override
    protected Button renderEntry(Player viewer, AuditEntry entry) {
        net.kyori.adventure.text.minimessage.MiniMessage mm = net.kyori.adventure.text.minimessage.MiniMessage.miniMessage();
        String details = mm.escapeTags(entry.details() == null ? "-" : entry.details());
        String action = mm.escapeTags(entry.action() == null ? "-" : entry.action());
        String actor = mm.escapeTags(entry.actorName() == null ? "-" : entry.actorName());
        String module = mm.escapeTags(entry.module() == null ? "-" : entry.module());
        String target = mm.escapeTags(entry.target() == null ? "-" : entry.target());
        ItemBuilder icon = ItemBuilder.of(Material.PAPER)
                .name(messages, "<#5CE65C>" + action + " <#9CA3AF>by <#E5E7EB>" + actor)
                .loreLine(messages, "<#9CA3AF>Time: <#E5E7EB>" + entry.timestamp())
                .loreLine(messages, "<#9CA3AF>Module: <#E5E7EB>" + module)
                .loreLine(messages, "<#9CA3AF>Target: <#E5E7EB>" + target)
                .loreLine(messages, "<#9CA3AF>Details: <#E5E7EB>" + details);
        return new Button(icon.build(), "", event -> {});
    }

    @Override
    protected boolean supportsSearch() {
        return true;
    }

    @Override
    protected Runnable backAction(Player viewer) {
        return backAction;
    }
}
