package dev.melondev.meloncore.plugin.menu;

import dev.melondev.meloncore.api.model.AuditEntry;
import dev.melondev.meloncore.core.gui.ItemBuilder;
import dev.melondev.meloncore.core.gui.PagedMenu;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/**
 * Paginated staff audit-log viewer reading the latest 100 entries from AuditLogService.
 */
final class StaffAuditLogMenu extends PagedMenu<AuditEntry> {

    private static final String DEFAULT_TITLE = "<#1B1F24>Staff <#5CE65C>Audit Log";
    private static final DateTimeFormatter TIME_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneOffset.UTC);

    private final DashboardNavigationFacade facade;

    StaffAuditLogMenu(DashboardNavigationFacade facade) {
        super(facade.messages().parse(
                        facade.settings().title("menus.audit.title", DEFAULT_TITLE)),
                DashboardPermissions.AUDIT_VIEW, facade.messages(), facade.guiEngine());
        this.facade = facade;
    }

    @Override
    protected boolean supportsSearch() {
        return true;
    }

    @Override
    protected List<AuditEntry> loadItems(Player viewer, String filterQuery) {
        List<AuditEntry> entries;
        try {
            entries = facade.auditLog().recent(100);
        } catch (Throwable ignored) {
            return List.of();
        }
        String query = filterQuery == null ? "" : filterQuery.toLowerCase(Locale.ROOT);
        if (query.isEmpty()) {
            return entries;
        }
        return entries.stream()
                .filter(entry -> contains(entry.actorName(), query)
                        || contains(entry.module(), query)
                        || contains(entry.action(), query)
                        || contains(entry.target(), query)
                        || contains(entry.details(), query))
                .toList();
    }

    @Override
    protected Button renderEntry(Player viewer, AuditEntry entry) {
        String time = TIME_FORMAT.format(entry.timestamp());
        ItemStack icon = ItemBuilder.of(
                        facade.settings().icon("menus.audit.icons.entry", Material.PAPER))
                .name(messages, "<#5CE65C>" + DashboardText.safe(entry.actorName())
                        + " <#9CA3AF>» <#E5E7EB>" + DashboardText.safe(entry.action()))
                .loreLine(messages, "<#9CA3AF>Time: <#E5E7EB>" + time)
                .loreLine(messages, "<#9CA3AF>Module: <#E5E7EB>" + DashboardText.safe(entry.module()))
                .loreLine(messages, "<#9CA3AF>Action: <#E5E7EB>" + DashboardText.safe(entry.action()))
                .loreLine(messages, "<#9CA3AF>Target: <#E5E7EB>" + DashboardText.safe(entry.target()))
                .loreLine(messages, "<#9CA3AF>Details: <#E5E7EB>" + DashboardText.safe(entry.details()))
                .build();
        return new Button(icon, DashboardPermissions.AUDIT_VIEW, event -> playClickSound(viewer));
    }

    @Override
    protected Runnable backAction(Player viewer) {
        return () -> facade.openStaffDashboard(viewer);
    }

    private static boolean contains(String value, String lowerQuery) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(lowerQuery);
    }
}
