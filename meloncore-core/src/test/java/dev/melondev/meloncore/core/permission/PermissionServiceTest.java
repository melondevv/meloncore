package dev.melondev.meloncore.core.permission;

import org.bukkit.entity.Player;
import org.bukkit.permissions.PermissionAttachmentInfo;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PermissionServiceTest {

    @Test
    void explicitBypassRejectsOpAndWildcardWhenAllowOpBypassIsFalse() {
        PermissionService service = new PermissionService();
        Player opPlayer = mock(Player.class);

        // OP / wildcard player has permission = true via default/wildcard, but not explicitly set
        when(opPlayer.hasPermission("meloncore.restrictions.bypass")).thenReturn(true);
        when(opPlayer.isPermissionSet("meloncore.restrictions.bypass")).thenReturn(false);

        assertFalse(service.hasExplicitBypass(opPlayer, "meloncore.restrictions.bypass", false),
                "OP without explicit node must NOT bypass when allowOpBypass=false");
        assertTrue(service.hasExplicitBypass(opPlayer, "meloncore.restrictions.bypass", true),
                "OP should bypass only when allowOpBypass=true");
    }

    @Test
    void explicitBypassAcceptsDirectlyAttachedNodeEvenWithWildcard() {
        PermissionService service = new PermissionService();
        Player staff = mock(Player.class);
        PermissionAttachmentInfo explicit = mock(PermissionAttachmentInfo.class);
        when(explicit.getPermission()).thenReturn("meloncore.restrictions.bypass");
        when(explicit.getValue()).thenReturn(true);

        when(staff.isPermissionSet("meloncore.restrictions.bypass")).thenReturn(true);
        when(staff.hasPermission("meloncore.restrictions.bypass")).thenReturn(true);
        when(staff.hasPermission("meloncore.__wildcard_probe_never_granted__")).thenReturn(true);
        when(staff.getEffectivePermissions()).thenReturn(Set.of(explicit));

        assertTrue(service.hasExplicitBypass(staff, "meloncore.restrictions.bypass", false));
    }
}
