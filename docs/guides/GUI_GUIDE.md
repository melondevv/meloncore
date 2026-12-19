# GUI Guide

MelonCore provides chest-inventory menus for players, staff, and administrators. All menus are rendered through the central `GuiEngine` and themed with the MelonDev.shop dark-charcoal and melon-green palette.

## Opening menus

| Menu | How to open | Required permission |
|---|---|---|
| Player Dashboard | `/melon` or `/mc` with no arguments | `meloncore.menu.player` (default: true) |
| Staff Moderation Menu | `/melon staff` | `meloncore.staff.gui` (default: op) |
| Admin Dashboard | `/melon admin` | `meloncore.admin.gui` (default: op) |
| Setup Wizard | `/melon setup` | `meloncore.setup` (default: op, player only) |
| Module Settings Editor | From the Admin Dashboard | `meloncore.admin.settings` (default: op) |

Player Dashboard, Staff Menu, and Admin Dashboard are strictly separated surfaces; opening one does not grant access to another.

## Theme and layout conventions

MiniMessage color tokens used across menus and messages:

| Purpose | Token |
|---|---|
| Window/title background | `<#1B1F24>` / `<#252B33>` |
| Primary accent (melon green) | `<#5CE65C>` / `<#34D399>` |
| Secondary/rind green | `<#2E7D32>` |
| Destructive/coral warning | `<#FB7185>` |
| Primary text | `<#E5E7EB>` |
| Muted lore | `<#9CA3AF>` |

Menus fill a decorative frame with glass panes and place interactive buttons in fixed slots. Click sounds and success/error sounds provide feedback.

## Security behavior (all menus)

MelonCore menus are not normal chests. They enforce:

- **Session-bound holders:** Every menu inventory uses a `MelonMenuHolder` with a unique `sessionId` and owner UUID. Menus are never identified by title text.
- **Live permission checks:** Opening a menu checks its required permission. Every click re-checks the button's permission and the menu's permission server-side. If a permission is revoked while a menu is open, clicks are canceled and the menu closes.
- **Stale-viewer rejection:** If the active session for the viewer does not match the open holder, clicks are canceled and the inventory closes.
- **Item protection:** Clicks in non-editable top-inventory slots are canceled. Shift-click, double-click collect-to-cursor, number-key swaps, and offhand swaps from the player inventory into the top inventory are canceled unless the menu explicitly supports editable slots (`StorageMenu`). Inventory drags touching non-editable top slots are canceled.
- **No item duplication path:** Player inventory clicks are not used to move items into/out of menus except controlled editable slots. Client-side inventory desync from canceled clicks is normal; items remain server-side.
- **Destructive confirmation:** Deleting kits, warps, homes, or altars, banning players, resetting data, and restoring backups use the standardized `ConfirmMenu` (green CONFIRM wool, info paper, red CANCEL wool) instead of a single-click action.

If a menu does not open or clicks do nothing, see [PERMISSIONS.md](PERMISSIONS.md) and [TROUBLESHOOTING.md](TROUBLESHOOTING.md).

## Player Dashboard (`/melon`, `/mc`)

The Player Dashboard is the player-facing hub. Its buttons cover player features permitted by the installed modules and the player's permissions, such as:

- Homes and teleport access
- Kits and cooldowns
- Player stats, achievements, and leaderboards
- Warps/spawn and other enabled module shortcuts

Buttons for modules that are disabled or features the player lacks permission for either do not appear or report the missing permission node. Players only see actions they can use.

## Staff Moderation Menu (`/melon staff`)

Requires `meloncore.staff.gui`. This surface is separate from player and admin dashboards and is intended for moderation workflows such as:

- Viewing recent audit log entries (`meloncore.audit.view`)
- Punishment/player moderation actions permitted by the moderation module (`meloncore.mod.*`, vanish, invsee, endersee nodes)
- Opening confirmations for destructive staff actions

All staff actions are permission-gated and audited.

## Admin Dashboard (`/melon admin`)

Requires `meloncore.admin.gui`. Provides administrative entry points such as:

- Module overview and toggles
- Module Settings Editor access (`meloncore.admin.settings`)
- Backup actions (`meloncore.backup`)
- Setup wizard shortcut (`meloncore.setup`)
- Reload/validation shortcut (`meloncore.reload`)

## In-game Settings Editor

Opened from the Admin Dashboard with `meloncore.admin.settings`. It is a paged, searchable menu listing scalar keys from the selected module's YAML file (`modules/<id>.yml`). It excludes configuration sections and `schema-version`.

How each value type is edited:

| Value type | Icon | Interaction |
|---|---|---|
| Boolean | Lime dye (true) / gray dye (false) | Click to toggle and save immediately |
| Integer/Long | Repeater | Click → chat prompt for a new integer (30-second timeout; type `cancel` to abort) |
| Double/Float | Repeater | Click → chat prompt for a decimal number |
| String | Name tag | Click → chat prompt for new text |
| Lists/maps/other complex values | Writable book | Not editable here; message directs you to `modules/<id>.yml` |

Every edit is validated by the module's config validator before saving. Invalid values are rejected with the validation error and the old value stays active. Successful edits are saved atomically to disk and recorded in the audit log as module `settings`, action `update`, target `<module>.<key>`. Pressing back returns to the previous menu; the search function filters keys by substring.

### Chat input prompts

Text and number edits close the menu and open a temporary chat-input session managed by `ChatInputManager`:

- Input expires after 30 seconds (`gui.input-timeout` message).
- Typing `cancel` (case-insensitive) or the timeout callback returns you to the menu without saving (`gui.input-cancelled`).
- Chat input is intercepted and canceled so the text is not broadcast.

## Navigation, paging, and search

- Menus that use `PagedMenu` provide previous/next page navigation and a search item that opens a chat prompt to filter entries by name/key.
- Standard controls include a close button and, in submenus, a back button.
- Number keys, offhand swaps, and dragging are not navigation shortcuts; they are canceled for safety.

## Folia behavior

All inventory opens, closes, and updates are scheduled on the target player's entity scheduler through `PlatformScheduler`. Opening a menu from another region or async thread is routed safely to the player's own region. When the plugin disables, all open MelonCore menus are scheduled closed and chat sessions cleared.

## Accessibility and readability tips

- Use `/melon admin` → Settings Editor for simple scalar edits; use a text editor for complex lists/maps.
- Keep menu titles/lore concise if you customize `messages.yml`; long component text may be truncated by the client.
- Item icons are standard Minecraft materials; no resource pack is required for menus to function.
