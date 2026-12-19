package dev.melondev.meloncore.modules.customcontent;

import dev.melondev.meloncore.core.gui.ConfirmMenu;
import dev.melondev.meloncore.core.gui.ItemBuilder;
import dev.melondev.meloncore.core.gui.MelonMenu;
import dev.melondev.meloncore.core.gui.PagedMenu;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Paginated altar overview showing locations, ingredients, rewards and live ritual status.
 * Administrators can cancel an active ritual through the standard confirmation dialog.
 */
public class AltarsMenu extends PagedMenu<AltarDefinition> {

    private final CustomContentModule module;

    public AltarsMenu(CustomContentModule module) {
        super(module.ctx().messages().parse("<#1B1F24>Altars"),
                "meloncore.custom.admin",
                module.ctx().messages(),
                module.ctx().gui());
        this.module = Objects.requireNonNull(module, "module");
    }

    @Override
    protected List<AltarDefinition> loadItems(Player viewer, String filterQuery) {
        List<AltarDefinition> all = module.altarRegistry() == null ? List.of() : module.altarRegistry().all();
        if (filterQuery == null || filterQuery.isBlank()) {
            return all;
        }
        String query = filterQuery.toLowerCase(Locale.ROOT).trim();
        List<AltarDefinition> filtered = new ArrayList<>();
        for (AltarDefinition altar : all) {
            if (altar.id().contains(query) || altar.worldName().toLowerCase(Locale.ROOT).contains(query)) {
                filtered.add(altar);
                continue;
            }
            for (AltarIngredient ingredient : altar.ingredients()) {
                if (ingredient.material().name().toLowerCase(Locale.ROOT).contains(query)) {
                    filtered.add(altar);
                    break;
                }
            }
        }
        return filtered;
    }

    @Override
    protected Button renderEntry(Player viewer, AltarDefinition altar) {
        if (altar == null) {
            return null;
        }
        RitualSession activeSession = module.ritualManager() == null ? null : module.ritualManager().activeSession(altar.id());
        boolean active = activeSession != null;

        Material iconMaterial = !MaterialChecks.isAirLike(altar.blockType())
                ? altar.blockType()
                : Material.ENCHANTING_TABLE;
        ItemBuilder builder = ItemBuilder.of(iconMaterial)
                .name(messages, "<#5CE65C><bold>" + altar.id() + "</bold>");
        builder.loreLine(messages, "<#9CA3AF>World: <#E5E7EB>" + altar.worldName());
        builder.loreLine(messages, "<#9CA3AF>Block: <#E5E7EB>" + (int) Math.floor(altar.x())
                + ", " + (int) Math.floor(altar.y()) + ", " + (int) Math.floor(altar.z()));
        builder.loreLine(messages, "<#9CA3AF>Duration: <#E5E7EB>" + altar.durationSeconds() + "s");
        builder.loreLine(messages, "<#9CA3AF>Particle color: <#E5E7EB>" + altar.particleColor());
        if (altar.ingredients().isEmpty()) {
            builder.loreLine(messages, "<#FB7185>No ingredients configured");
        } else {
            builder.loreLine(messages, "<#9CA3AF>Ingredients:");
            for (AltarIngredient ingredient : altar.ingredients()) {
                builder.loreLine(messages, "<#E5E7EB>  • " + ingredient.material().name() + " x" + ingredient.amount());
            }
        }
        String rewardText = altar.reward().isCustom()
                ? "custom:" + altar.reward().customItemId()
                : altar.reward().material().name();
        builder.loreLine(messages, "<#9CA3AF>Reward: <#5CE65C>" + rewardText + " <#9CA3AF>x" + altar.reward().amount());
        if (active) {
            builder.loreLine(messages, "<#FBBF24>Status: <#5CE65C>ACTIVE");
            builder.loreLine(messages, "<#9CA3AF>Remaining: <#E5E7EB>"
                    + String.format(Locale.ROOT, "%.1fs", activeSession.remainingTicks() / 20.0D));
            builder.loreLine(messages, "<#FB7185>Click to cancel this ritual");
        } else {
            builder.loreLine(messages, "<#9CA3AF>Status: <#E5E7EB>idle");
        }
        builder.hideAttributes();
        ItemStack icon = builder.build();

        return new Button(icon, "meloncore.custom.admin", event -> {
            playClickSound(viewer);
            if (!active) {
                return;
            }
            ConfirmMenu confirm = new ConfirmMenu(
                    messages,
                    "meloncore.custom.admin",
                    "Cancel ritual " + altar.id(),
                    List.of(
                            "Refunds consumed ingredients",
                            "World: " + altar.worldName(),
                            "Altar: " + (int) Math.floor(altar.x()) + ", " + (int) Math.floor(altar.y()) + ", " + (int) Math.floor(altar.z())
                    ),
                    () -> {
                        module.ritualManager().cancel(altar.id(), "admin-gui", true);
                        if (viewer.isOnline()) {
                            module.ctx().messages().sendRaw(viewer,
                                    "<prefix><#5CE65C>Ritual at altar <#E5E7EB>" + altar.id() + " <#5CE65C>was cancelled and ingredients refunded.",
                                    Map.of());
                            module.ctx().gui().open(viewer, new AltarsMenu(module));
                        }
                    },
                    () -> module.ctx().gui().open(viewer, new AltarsMenu(module))
            );
            module.ctx().gui().open(viewer, confirm);
        });
    }

    @Override
    protected boolean supportsSearch() {
        return true;
    }
}
