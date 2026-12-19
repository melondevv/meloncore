package dev.melondev.meloncore.plugin.menu;

import dev.melondev.meloncore.api.service.KitService;
import dev.melondev.meloncore.core.gui.ItemBuilder;
import dev.melondev.meloncore.core.gui.MelonMenu;
import dev.melondev.meloncore.core.gui.PagedMenu;
import dev.melondev.meloncore.core.message.MessageService;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * Clean player-facing dashboard (/melon) exposing only gameplay categories.
 * Zero staff/admin controls appear here; every action routes through player commands
 * or public API services, and search opens a paginated results view.
 */
public final class PlayerDashboardMenu extends MelonMenu {

    private static final String DEFAULT_TITLE = "<#1B1F24>Player <#5CE65C>Dashboard";

    private final DashboardNavigationFacade facade;

    public PlayerDashboardMenu(DashboardNavigationFacade facade) {
        super(6, Objects.requireNonNull(facade, "facade").messages().parse(
                        facade.settings().title("menus.player.title", DEFAULT_TITLE)),
                DashboardPermissions.PLAYER_DASHBOARD);
        this.facade = facade;
    }

    public enum Category {
        TELEPORTATION("teleportation", "Teleportation", "Homes, Warps, Spawn, RTP & TPA toggle"),
        STATS("stats", "Statistics & Achievements", "Stats, achievements & leaderboards"),
        CUSTOM("custom", "Custom Items & Rituals", "Custom items and ritual lists"),
        GAMEPLAY("gameplay", "Gameplay Status", "AFK, PvP/Grace and combat tag status");

        private final String id;
        private final String label;
        private final String description;

        Category(String id, String label, String description) {
            this.id = id;
            this.label = label;
            this.description = description;
        }

        public String id() {
            return id;
        }

        public String label() {
            return label;
        }

        public String description() {
            return description;
        }
    }

    @Override
    protected void populate(Player viewer, Inventory inventory) {
        fillFrame(inventory);
        GuiSettings settings = facade.settings();
        MessageService messages = facade.messages();
        Set<Integer> used = new HashSet<>();

        int teleportSlot = MenuLayout.reserve(used,
                settings.slot("menus.player.slots.teleportation", 10), 10);
        setButton(teleportSlot, ItemBuilder.of(
                        settings.icon("menus.player.icons.teleportation", Material.COMPASS))
                .name(messages, "<#5CE65C>Teleportation")
                .loreLine(messages, "<#E5E7EB>Homes, Warps, Spawn, RTP & TPA toggle")
                .loreLine(messages, "<#9CA3AF>Click to open teleport actions")
                .build(), DashboardPermissions.PLAYER_DASHBOARD, event -> {
            playClickSound(viewer);
            facade.guiEngine().open(viewer, new PlayerCategoryMenu(facade, Category.TELEPORTATION));
        });

        int kitsSlot = MenuLayout.reserve(used,
                settings.slot("menus.player.slots.kits", 12), 12);
        long kitCount = -1L;
        try {
            kitCount = facade.services().find(KitService.class)
                    .map(service -> (long) service.kits().size()).orElse(-1L);
        } catch (Throwable ignored) {
            kitCount = -1L;
        }
        ItemBuilder kitItem = ItemBuilder.of(settings.icon("menus.player.icons.kits", Material.CHEST))
                .name(messages, "<#5CE65C>Kits")
                .loreLine(messages, "<#E5E7EB>Open the server kit selection")
                .loreLine(messages, "<#9CA3AF>Command: <#34D399>/kit");
        if (kitCount >= 0L) {
            kitItem.loreLine(messages, "<#9CA3AF>Available kits: <#E5E7EB>" + kitCount);
        }
        kitItem.loreLine(messages, "<#9CA3AF>Click to open kits");
        setButton(kitsSlot, kitItem.build(), DashboardPermissions.PLAYER_DASHBOARD, event -> {
            playClickSound(viewer);
            DashboardFeedback.runCommand(viewer, "kit");
        });

        int statsSlot = MenuLayout.reserve(used,
                settings.slot("menus.player.slots.stats", 14), 14);
        setButton(statsSlot, ItemBuilder.of(settings.icon("menus.player.icons.stats", Material.DIAMOND_SWORD))
                .name(messages, "<#5CE65C>Statistics & Achievements")
                .loreLine(messages, "<#E5E7EB>View stats, achievements & leaderboards")
                .loreLine(messages, "<#9CA3AF>Commands: <#34D399>/stats<#9CA3AF>, <#34D399>/achievements<#9CA3AF>, <#34D399>/leaderboard")
                .loreLine(messages, "<#9CA3AF>Click to open")
                .build(), DashboardPermissions.PLAYER_DASHBOARD, event -> {
            playClickSound(viewer);
            facade.guiEngine().open(viewer, new PlayerCategoryMenu(facade, Category.STATS));
        });

        int customSlot = MenuLayout.reserve(used,
                settings.slot("menus.player.slots.custom", 16), 16);
        setButton(customSlot, ItemBuilder.of(settings.icon("menus.player.icons.custom", Material.AMETHYST_SHARD))
                .name(messages, "<#5CE65C>Custom Items & Rituals")
                .loreLine(messages, "<#E5E7EB>Browse custom items and rituals")
                .loreLine(messages, "<#9CA3AF>Command: <#34D399>/ritual list")
                .loreLine(messages, "<#9CA3AF>Click to open")
                .build(), DashboardPermissions.PLAYER_DASHBOARD, event -> {
            playClickSound(viewer);
            facade.guiEngine().open(viewer, new PlayerCategoryMenu(facade, Category.CUSTOM));
        });

        int gameplaySlot = MenuLayout.reserve(used,
                settings.slot("menus.player.slots.gameplay", 22), 22);
        setButton(gameplaySlot, ItemBuilder.of(settings.icon("menus.player.icons.gameplay", Material.GOLDEN_APPLE))
                .name(messages, "<#5CE65C>Gameplay Status")
                .loreLine(messages, "<#E5E7EB>AFK toggle, PvP/Grace & combat tag status")
                .loreLine(messages, "<#9CA3AF>Command: <#34D399>/afk")
                .loreLine(messages, "<#9CA3AF>Click to view status")
                .build(), DashboardPermissions.PLAYER_DASHBOARD, event -> {
            playClickSound(viewer);
            facade.guiEngine().open(viewer, new GameplayStatusMenu(facade));
        });

        int searchSlot = MenuLayout.reserve(used,
                settings.slot("menus.player.slots.search", 49), 49);
        setButton(searchSlot, ItemBuilder.of(settings.icon("menus.player.icons.search", Material.COMPASS))
                .name(messages, "<#5CE65C>Search Actions")
                .loreLine(messages, "<#9CA3AF>Find a player feature by keyword")
                .loreLine(messages, "<#9CA3AF>Click to search")
                .build(), DashboardPermissions.PLAYER_DASHBOARD, event -> {
            playClickSound(viewer);
            viewer.closeInventory();
            facade.guiEngine().chatInput().prompt(viewer,
                    messages.parse("<prefix><#E5E7EB>Type a keyword to search player actions (or <#FB7185>cancel<#E5E7EB>):"),
                    30,
                    input -> facade.openPlayerSearch(viewer, input),
                    () -> facade.openPlayerDashboard(viewer));
        });

        int closeSlot = MenuLayout.reserve(used,
                settings.slot("menus.player.slots.close", 53), 53);
        setButton(closeSlot, ItemBuilder.of(settings.icon("menus.player.icons.close", Material.BARRIER))
                .name(messages, "<#FB7185>Close")
                .loreLine(messages, "<#9CA3AF>Close this dashboard")
                .build(), DashboardPermissions.PLAYER_DASHBOARD, event -> {
            playClickSound(viewer);
            viewer.closeInventory();
        });
    }

    /**
     * Builds the complete player-only action index used by category menus and search results.
     */
    static List<PlayerActionEntry> buildSearchEntries(DashboardNavigationFacade facade) {
        GuiSettings settings = facade.settings();
        List<PlayerActionEntry> entries = new ArrayList<>();
        addCommand(entries, settings, "teleportation", "Homes", "Open your saved homes",
                "menus.player.icons.homes", Material.RED_BED, "homes");
        addCommand(entries, settings, "teleportation", "Warps", "Browse server warps",
                "menus.player.icons.warps", Material.ENDER_PEARL, "warp");
        addCommand(entries, settings, "teleportation", "Spawn", "Teleport to spawn",
                "menus.player.icons.spawn", Material.BEACON, "spawn");
        addCommand(entries, settings, "teleportation", "Random Teleport", "Teleport to a random safe location",
                "menus.player.icons.rtp", Material.GRASS_BLOCK, "rtp");
        addCommand(entries, settings, "teleportation", "TPA Toggle", "Toggle incoming teleport requests",
                "menus.player.icons.tpa-toggle", Material.EMERALD, "tpatoggle");
        addCommand(entries, settings, "kits", "Kits", "Open the server kit selection",
                "menus.player.icons.kits", Material.CHEST, "kit");
        addCommand(entries, settings, "stats", "My Statistics", "View your player statistics",
                "menus.player.icons.stats-view", Material.DIAMOND_SWORD, "stats");
        addCommand(entries, settings, "stats", "Achievements", "View your unlocked achievements",
                "menus.player.icons.achievements", Material.NETHER_STAR, "achievements");
        addCommand(entries, settings, "stats", "Leaderboards", "View top players by metric",
                "menus.player.icons.leaderboard", Material.GOLD_INGOT, "leaderboard");
        addCommand(entries, settings, "custom", "Ritual List", "View available custom rituals",
                "menus.player.icons.ritual-list", Material.ENCHANTING_TABLE, "ritual list");
        entries.add(new PlayerActionEntry(
                "custom",
                "Custom Items Catalog",
                "Browse registered custom items",
                settings.icon("menus.player.icons.custom-items", Material.AMETHYST_SHARD),
                player -> {
                    player.closeInventory();
                    facade.guiEngine().open(player, new CustomItemsCatalogMenu(facade));
                }
        ));
        addCommand(entries, settings, "gameplay", "AFK Toggle", "Toggle your AFK status",
                "menus.player.icons.afk", Material.CLOCK, "afk");
        entries.add(new PlayerActionEntry(
                "gameplay",
                "Gameplay Status",
                "View PvP, Grace and combat tag status",
                settings.icon("menus.player.icons.gameplay", Material.GOLDEN_APPLE),
                player -> {
                    player.closeInventory();
                    facade.guiEngine().open(player, new GameplayStatusMenu(facade));
                }
        ));
        return List.copyOf(entries);
    }

    private static void addCommand(
            List<PlayerActionEntry> entries,
            GuiSettings settings,
            String categoryId,
            String label,
            String description,
            String iconPath,
            Material fallbackIcon,
            String command
    ) {
        entries.add(new PlayerActionEntry(
                categoryId,
                label,
                description,
                settings.icon(iconPath, fallbackIcon),
                player -> DashboardFeedback.runCommand(player, command)
        ));
    }

    /**
     * Framed category sub-menu listing the actions for one player category.
     */
    public static final class PlayerCategoryMenu extends MelonMenu {

        private static final String DEFAULT_TITLE = "<#1B1F24><#5CE65C>%category%";
        private final DashboardNavigationFacade facade;
        private final Category category;

        PlayerCategoryMenu(DashboardNavigationFacade facade, Category category) {
            super(6, facade.messages().parse(
                            facade.settings().title("menus.player-category.title", DEFAULT_TITLE)
                                    .replace("%category%", DashboardText.escape(category.label()))),
                    DashboardPermissions.PLAYER_DASHBOARD);
            this.facade = facade;
            this.category = category;
        }

        @Override
        protected void populate(Player viewer, Inventory inventory) {
            fillFrame(inventory);
            GuiSettings settings = facade.settings();
            MessageService messages = facade.messages();
            List<Integer> actionSlots = settings.slots("menus.player-category.action-slots",
                    List.of(11, 13, 15, 17, 21));
            List<PlayerActionEntry> entries = buildSearchEntries(facade).stream()
                    .filter(entry -> entry.categoryId().equals(category.id()))
                    .toList();

            Set<Integer> used = new HashSet<>();
            int index = 0;
            for (int slot : actionSlots) {
                if (index >= entries.size()) {
                    break;
                }
                PlayerActionEntry entry = entries.get(index++);
                if (!used.add(slot)) {
                    continue;
                }
                setButton(slot, ItemBuilder.of(entry.icon())
                        .name(messages, "<#5CE65C>" + DashboardText.escape(entry.label()))
                        .loreLine(messages, "<#E5E7EB>" + DashboardText.escape(entry.description()))
                        .loreLine(messages, "<#9CA3AF>Click to use")
                        .build(), DashboardPermissions.PLAYER_DASHBOARD, event -> {
                    playClickSound(viewer);
                    entry.action().accept(viewer);
                });
            }

            int backSlot = MenuLayout.reserve(used,
                    settings.slot("menus.player-category.slots.back", 45), 45);
            setButton(backSlot, backButton(messages), DashboardPermissions.PLAYER_DASHBOARD, event -> {
                playClickSound(viewer);
                facade.openPlayerDashboard(viewer);
            });

            int closeSlot = MenuLayout.reserve(used,
                    settings.slot("menus.player-category.slots.close", 53), 53);
            setButton(closeSlot, closeButton(messages), DashboardPermissions.PLAYER_DASHBOARD, event -> {
                playClickSound(viewer);
                viewer.closeInventory();
            });
        }
    }

    /**
     * Search results menu over all player actions.
     */
    public static final class PlayerSearchResultsMenu extends PagedMenu<PlayerActionEntry> {

        private static final String DEFAULT_TITLE = "<#1B1F24>Search <#5CE65C>Results";
        private final DashboardNavigationFacade facade;
        private final List<PlayerActionEntry> entries;

        PlayerSearchResultsMenu(DashboardNavigationFacade facade) {
            super(facade.messages().parse(
                            facade.settings().title("menus.player-search.title", DEFAULT_TITLE)),
                    DashboardPermissions.PLAYER_DASHBOARD, facade.messages(), facade.guiEngine());
            this.facade = facade;
            this.entries = buildSearchEntries(facade);
        }

        @Override
        protected boolean supportsSearch() {
            return true;
        }

        @Override
        protected List<PlayerActionEntry> loadItems(Player viewer, String filterQuery) {
            String query = filterQuery == null ? "" : filterQuery.toLowerCase(Locale.ROOT);
            if (query.isEmpty()) {
                return entries;
            }
            return entries.stream()
                    .filter(entry -> entry.label().toLowerCase(Locale.ROOT).contains(query)
                            || entry.description().toLowerCase(Locale.ROOT).contains(query)
                            || entry.categoryId().toLowerCase(Locale.ROOT).contains(query))
                    .toList();
        }

        @Override
        protected Button renderEntry(Player viewer, PlayerActionEntry entry) {
            ItemStack icon = ItemBuilder.of(entry.icon())
                    .name(messages, "<#5CE65C>" + DashboardText.escape(entry.label()))
                    .loreLine(messages, "<#E5E7EB>" + DashboardText.escape(entry.description()))
                    .loreLine(messages, "<#9CA3AF>Category: <#34D399>" + DashboardText.escape(entry.categoryId()))
                    .loreLine(messages, "<#9CA3AF>Click to use")
                    .build();
            return new Button(icon, DashboardPermissions.PLAYER_DASHBOARD, event -> {
                playClickSound(viewer);
                entry.action().accept(viewer);
            });
        }

        @Override
        protected Runnable backAction(Player viewer) {
            return () -> facade.openPlayerDashboard(viewer);
        }
    }
}
