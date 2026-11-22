package com.dave.nusacore.core.permission;

import com.dave.nusacore.core.message.MessageText;
import com.dave.nusacore.core.message.Messages;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PermissionNodesTest {
    @Test
    void lobbyUsesTheDocumentedNode() {
        assertEquals("nusacore.spawn.lobby", PermissionNodes.SPAWN_LOBBY);
        assertTrue(PermissionNodes.SPAWN_LOBBY.startsWith("nusacore.spawn."));
        assertEquals("nusacore.spawn.setlobby", PermissionNodes.SPAWN_SET_LOBBY);
        assertNotEquals(PermissionNodes.SPAWN_LOBBY, PermissionNodes.SPAWN_SET_LOBBY);
    }

    @Test
    void nothingIsGrantedWithoutAProvider() {
        assertFalse(PermissionNodes.DEFAULT_DENIED);
        // No permission provider is installed in the test runtime, so the fallback decides the result.
        assertFalse(PermissionNodes.check(source(), PermissionNodes.SPAWN_LOBBY));
        assertEquals("nusacore.menu.open", PermissionNodes.MENU_OPEN);
        assertFalse(PermissionNodes.check(source(), PermissionNodes.MENU_OPEN));
        assertEquals("nusacore.currency.balance", PermissionNodes.CURRENCY_BALANCE);
        assertEquals("nusacore.currency.admin.grant", PermissionNodes.CURRENCY_ADMIN_GRANT);
        assertFalse(PermissionNodes.check(source(), PermissionNodes.CURRENCY_BALANCE));
        assertFalse(PermissionNodes.check(source(), PermissionNodes.CURRENCY_ADMIN_GRANT));
    }

    @Test
    void denialTextComesFromTheMessageBoundary() {
        assertEquals(MessageText.resolve(Messages.NO_PERMISSION), PermissionNodes.denied().getString());
        assertFalse(PermissionNodes.denied().getString().isBlank());
    }

    @Test
    void everyGuildNodeIsNamespacedDistinctAndDeniedWithoutAProvider() {
        java.util.List<String> guild = java.util.List.of(
                PermissionNodes.GUILD_CREATE,
                PermissionNodes.GUILD_INFO,
                PermissionNodes.GUILD_LIST,
                PermissionNodes.GUILD_INVITE,
                PermissionNodes.GUILD_ACCEPT,
                PermissionNodes.GUILD_LEAVE,
                PermissionNodes.GUILD_KICK,
                PermissionNodes.GUILD_TRANSFER,
                PermissionNodes.GUILD_MANAGE,
                PermissionNodes.GUILD_DISBAND);

        assertEquals(guild.size(), java.util.Set.copyOf(guild).size(), "no node may repeat");
        for (String node : guild) {
            assertTrue(node.startsWith("nusacore.guild."), node);
            assertFalse(PermissionNodes.check(source(), node), node + " must default to denied");
        }
        // A guild node must never be the protection bypass, which is the one wildcard hazard in this package.
        assertFalse(guild.contains(PermissionNodes.CLAIM_BYPASS));
        assertNotEquals(PermissionNodes.CLAIM_BYPASS, PermissionNodes.GUILD_KICK);
    }

    /** A source without an entity or server; enough for a permission lookup with no provider installed. */
    private static CommandSourceStack source() {
        return new CommandSourceStack(
                null,
                Vec3.ZERO,
                Vec2.ZERO,
                null,
                0,
                "test",
                Component.literal("test"),
                null,
                null);
    }
}
