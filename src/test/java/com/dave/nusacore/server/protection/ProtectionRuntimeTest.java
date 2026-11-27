package com.dave.nusacore.server.protection;

import com.dave.nusacore.core.cache.ClaimCache;
import com.dave.nusacore.core.claim.Claim;
import com.dave.nusacore.core.claim.ClaimKey;
import com.dave.nusacore.core.claim.ClaimOwner;
import com.dave.nusacore.core.claim.ClaimProtection;
import com.dave.nusacore.core.claim.ProtectionAction;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The session holder every callback and mixin reads through.
 *
 * <p>The holder is a single static, so the order of install and deny-all is what decides whether a running server
 * protects anything. These tests pin that behaviour down without a game: install a real instance over a real cache,
 * then check the decision the hooks would have made.
 */
class ProtectionRuntimeTest {
    private static final UUID OWNER = UUID.fromString("11111111-2222-3333-4444-555555555555");
    private static final UUID STRANGER = UUID.fromString("dddddddd-eeee-ffff-0000-111111111111");
    private static final String OVERWORLD = "minecraft:overworld";
    private static final ClaimKey KEY = ClaimKey.fromChunk(OVERWORLD, 0, 0);

    @AfterEach
    void clearHolder() {
        ProtectionRuntime.denyAll();
    }

    @Test
    void installingAReadyInstanceMakesTheCacheAuthoritative() {
        ClaimCache cache = new ClaimCache();
        cache.loadAll(List.of(Claim.created(KEY, ClaimOwner.player(OWNER), Instant.EPOCH)));
        ProtectionRuntime.install(new ClaimProtection(cache, cache::ready, player -> false));

        ClaimProtection protection = ProtectionRuntime.get();

        assertNotNull(protection);
        assertTrue(protection.ready());
        assertTrue(protection.canAccess(OWNER, false, OVERWORLD, new net.minecraft.core.BlockPos(1, 64, 1),
                ProtectionAction.BUILD));
        assertFalse(protection.canAccess(STRANGER, false, OVERWORLD, new net.minecraft.core.BlockPos(1, 64, 1),
                ProtectionAction.BUILD));
        assertTrue(protection.canAccess(STRANGER, false, OVERWORLD, new net.minecraft.core.BlockPos(32, 64, 1),
                ProtectionAction.BUILD), "an unclaimed chunk in the loaded view stays open");
    }

    @Test
    void denyAllReplacesAReadyInstance() {
        ClaimCache cache = new ClaimCache();
        cache.loadAll(List.of());
        ProtectionRuntime.install(new ClaimProtection(cache, cache::ready, player -> false));
        assertTrue(ProtectionRuntime.get().ready());

        ProtectionRuntime.denyAll();

        assertNotNull(ProtectionRuntime.get(), "the holder is never null after a session began");
        assertFalse(ProtectionRuntime.get().ready(), "a stop turns the whole world into deny");
        assertFalse(ProtectionRuntime.get().canAccess(STRANGER, false, OVERWORLD,
                new net.minecraft.core.BlockPos(32, 64, 1), ProtectionAction.BUILD));
    }
}
