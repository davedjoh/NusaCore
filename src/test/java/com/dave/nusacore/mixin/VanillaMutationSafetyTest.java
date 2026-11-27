package com.dave.nusacore.mixin;

import com.dave.nusacore.core.cache.ClaimCache;
import com.dave.nusacore.core.claim.Claim;
import com.dave.nusacore.core.claim.ClaimKey;
import com.dave.nusacore.core.claim.ClaimOwner;
import com.dave.nusacore.core.claim.ClaimProtection;
import com.dave.nusacore.server.protection.ProtectionRuntime;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BonemealableBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Executes the real bodies of the mob and indirect-mutation hooks on 1.21.1.
 *
 * <p>These hooks have no player actor, so the decision is the environment rule: a claimed position refuses, an
 * unclaimed one allows, and a storage that is not ready refuses rather than treating the world as unclaimed.
 *
 * <p>This is not a running game. It proves the hook body answers correctly and that a denial never reaches the
 * original mutation; it does not prove that vanilla calls the hook. That needs a launched server.
 */
class VanillaMutationSafetyTest {
    /** Chunk (0,0): x 0..15, z 0..15. */
    private static final BlockPos INSIDE = new BlockPos(4, 64, 4);
    private static final BlockPos EDGE = new BlockPos(7, 200, 7);
    /** Chunk (1,0): the next chunk along, unclaimed. */
    private static final BlockPos OUTSIDE = new BlockPos(16, 64, 4);
    /** Chunk (10,4): a second, different claim. */
    private static final BlockPos OTHER_CLAIM = new BlockPos(165, 64, 70);
    private final ClaimCache cache = new ClaimCache();
    private final ClaimProtection protection = new ClaimProtection(cache, cache::ready, entity -> true);

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @AfterEach
    void restoreRuntime() {
        ProtectionRuntime.install(null);
    }

    @Test
    void fallingSourceCannotRemoveClaimedBlocksOrSpawnAnEntityBeforeReadiness() throws Exception {
        loadClaims();
        Level level = level(Level.OVERWORLD);
        FallingBlockEntity falling = mock(FallingBlockEntity.class);
        for (BlockPos source : List.of(INSIDE, EDGE, OTHER_CLAIM)) {
            CallbackInfoReturnable<FallingBlockEntity> callback = new CallbackInfoReturnable<>("fall", true);
            invokeStatic(FallingBlockEntityMixin.class, "nusacore$protectSource", level, source,
                    Blocks.SAND.defaultBlockState(), callback, falling);
            assertTrue(callback.isCancelled());
            assertSame(falling, callback.getReturnValue());
        }
        CallbackInfoReturnable<FallingBlockEntity> wilderness = new CallbackInfoReturnable<>("fall", true);
        invokeStatic(FallingBlockEntityMixin.class, "nusacore$protectSource", level, OUTSIDE,
                Blocks.SAND.defaultBlockState(), wilderness, falling);
        assertFalse(wilderness.isCancelled());
        ProtectionRuntime.denyAll();
        CallbackInfoReturnable<FallingBlockEntity> unavailable = new CallbackInfoReturnable<>("fall", true);
        invokeStatic(FallingBlockEntityMixin.class, "nusacore$protectSource", level, OUTSIDE,
                Blocks.SAND.defaultBlockState(), unavailable, falling);
        assertTrue(unavailable.isCancelled(), "a storage failure must not read as wilderness");
        verify(level, never()).setBlock(any(), any(), anyInt());
        verify(level, never()).addFreshEntity(any());
        verify(falling, times(4)).discard();
    }

    @Test
    void fallingLandingUsesTheActualTargetAndDiscardsWithoutWritingOrCallingLandCallbacks() throws Exception {
        loadClaims();
        Level level = level(Level.OVERWORLD);
        FallingBlockEntityMixin hook = mock(FallingBlockEntityMixin.class, CALLS_REAL_METHODS);
        when(hook.level()).thenReturn(level);
        doNothing().when(hook).discard();

        CallbackInfo blocked = callback();
        invoke(hook, "nusacore$protectLanding", blocked, EDGE);
        assertTrue(blocked.isCancelled());
        verify(hook).discard();
        verify(level, never()).setBlock(any(), any(), anyInt());
        verify(level, never()).getBlockEntity(any());

        CallbackInfo wilderness = callback();
        invoke(hook, "nusacore$protectLanding", wilderness, OUTSIDE);
        assertFalse(wilderness.isCancelled(), "the next chunk is wilderness");
    }

    @Test
    void fallingLandingCannotTreatUnloadedOrFailedStorageAsWilderness() throws Exception {
        ProtectionRuntime.install(protection);
        FallingBlockEntityMixin hook = mock(FallingBlockEntityMixin.class, CALLS_REAL_METHODS);
        Level world = level(Level.OVERWORLD);
        when(hook.level()).thenReturn(world);
        doNothing().when(hook).discard();
        CallbackInfo loading = callback();
        invoke(hook, "nusacore$protectLanding", loading, OUTSIDE);
        assertTrue(loading.isCancelled());
        ProtectionRuntime.denyAll();
        CallbackInfo unavailable = callback();
        invoke(hook, "nusacore$protectLanding", unavailable, OUTSIDE);
        assertTrue(unavailable.isCancelled());
    }

    @Test
    void mobDestroyDeniesEachClaimedBlockButDoesNotRedesignPlayerOrEnvironmentalDestruction() throws Exception {
        loadClaims();
        LevelMobMutationMixin hook = mock(LevelMobMutationMixin.class, CALLS_REAL_METHODS);
        when(hook.dimension()).thenReturn(Level.OVERWORLD);
        Mob mob = mock(Mob.class);
        for (BlockPos target : List.of(INSIDE, EDGE, OTHER_CLAIM)) {
            CallbackInfoReturnable<Boolean> result = result();
            invoke(hook, "nusacore$protectMobDestroy", target, true, mob, 512, result);
            assertTrue(result.isCancelled());
            assertFalse(result.getReturnValueZ());
        }
        for (Entity actor : new Entity[]{mock(Player.class), null}) {
            CallbackInfoReturnable<Boolean> result = result();
            invoke(hook, "nusacore$protectMobDestroy", INSIDE, true, actor, 512, result);
            assertFalse(result.isCancelled(), "player and environmental destruction keep their own rules");
        }
        CallbackInfoReturnable<Boolean> wilderness = result();
        invoke(hook, "nusacore$protectMobDestroy", OUTSIDE, true, mob, 512, wilderness);
        assertFalse(wilderness.isCancelled());
        ProtectionRuntime.denyAll();
        CallbackInfoReturnable<Boolean> unavailable = result();
        invoke(hook, "nusacore$protectMobDestroy", OUTSIDE, true, mob, 512, unavailable);
        assertTrue(unavailable.isCancelled());
    }

    @Test
    void endermanPickupCancelsTheWholeActionAndPlacementRetainsTheCarriedBlock() throws Exception {
        loadClaims();
        Level level = level(Level.OVERWORLD);
        EnderMan enderman = mock(EnderMan.class);
        when(enderman.level()).thenReturn(level);
        EndermanTakeBlockGoalMixin take = mock(EndermanTakeBlockGoalMixin.class, CALLS_REAL_METHODS);
        field(take, "enderman", enderman);
        CallbackInfo pickup = callback();
        invoke(take, "nusacore$protectMutation", pickup, INSIDE);
        assertTrue(pickup.isCancelled());
        verify(enderman, never()).setCarriedBlock(any());
        verify(level, never()).removeBlock(any(), anyBoolean());

        EndermanLeaveBlockGoalMixin leave = mock(EndermanLeaveBlockGoalMixin.class, CALLS_REAL_METHODS);
        CallbackInfoReturnable<Boolean> placement = result();
        BlockState sand = Blocks.SAND.defaultBlockState();
        invoke(leave, "nusacore$protectPlacement", level, INSIDE, sand, Blocks.AIR.defaultBlockState(),
                sand, INSIDE.below(), placement);
        assertTrue(placement.isCancelled());
        assertFalse(placement.getReturnValueZ());
        CallbackInfoReturnable<Boolean> wilderness = result();
        invoke(leave, "nusacore$protectPlacement", level, OUTSIDE, sand, sand, sand, OUTSIDE.below(), wilderness);
        assertFalse(wilderness.isCancelled());
    }

    @Test
    void perBlockRedirectsNeverWriteProtectedBlocksAndStillDelegateWildernessUnchanged() throws Exception {
        loadClaims();
        Level level = level(Level.OVERWORLD);
        BlockState state = Blocks.STONE.defaultBlockState();
        Object dragon = mock(EnderDragonMixin.class, CALLS_REAL_METHODS);
        Object silverfish = mock(SilverfishWakeUpGoalMixin.class, CALLS_REAL_METHODS);
        Object snow = mock(SnowGolemMixin.class, CALLS_REAL_METHODS);
        Object eat = mock(EatBlockGoalMixin.class, CALLS_REAL_METHODS);
        Object bee = mock(BeeGrowCropGoalMixin.class, CALLS_REAL_METHODS);
        Object rose = mock(WitherRoseMixin.class, CALLS_REAL_METHODS);
        assertEquals(false, invoke(dragon, "nusacore$protectMutation", level, EDGE, false));
        assertEquals(false, invoke(silverfish, "nusacore$protectMutation", level, INSIDE, state, 3));
        assertEquals(false, invoke(snow, "nusacore$protectMutation", level, INSIDE, state));
        assertEquals(false, invoke(eat, "nusacore$protectEating", level, INSIDE, false));
        assertEquals(false, invoke(eat, "nusacore$protectGrazing", level, INSIDE, state, 2));
        assertEquals(false, invoke(bee, "nusacore$protectMutation", level, INSIDE, state));
        assertEquals(false, invoke(rose, "nusacore$protectMutation", level, INSIDE, state, 3));
        verify(level, never()).setBlock(any(), any(), anyInt());
        verify(level, never()).setBlockAndUpdate(any(), any());
        verify(level, never()).destroyBlock(any(), anyBoolean());
        verify(level, never()).removeBlock(any(), anyBoolean());

        when(level.removeBlock(OUTSIDE, false)).thenReturn(true);
        when(level.setBlock(OUTSIDE, state, 3)).thenReturn(true);
        when(level.setBlockAndUpdate(OUTSIDE, state)).thenReturn(true);
        when(level.destroyBlock(OUTSIDE, false)).thenReturn(true);
        when(level.setBlock(OUTSIDE, state, 2)).thenReturn(true);
        assertEquals(true, invoke(dragon, "nusacore$protectMutation", level, OUTSIDE, false));
        assertEquals(true, invoke(silverfish, "nusacore$protectMutation", level, OUTSIDE, state, 3));
        assertEquals(true, invoke(snow, "nusacore$protectMutation", level, OUTSIDE, state));
        assertEquals(true, invoke(eat, "nusacore$protectEating", level, OUTSIDE, false));
        assertEquals(true, invoke(eat, "nusacore$protectGrazing", level, OUTSIDE, state, 2));
        assertEquals(true, invoke(bee, "nusacore$protectMutation", level, OUTSIDE, state));
        assertEquals(true, invoke(rose, "nusacore$protectMutation", level, OUTSIDE, state, 3));
        ProtectionRuntime.denyAll();
        assertEquals(false, invoke(dragon, "nusacore$protectMutation", level, OUTSIDE, false));
        assertEquals(false, invoke(silverfish, "nusacore$protectMutation", level, OUTSIDE, state, 3));
        assertEquals(false, invoke(snow, "nusacore$protectMutation", level, OUTSIDE, state));
        assertEquals(false, invoke(eat, "nusacore$protectEating", level, OUTSIDE, false));
        assertEquals(false, invoke(eat, "nusacore$protectGrazing", level, OUTSIDE, state, 2));
        assertEquals(false, invoke(bee, "nusacore$protectMutation", level, OUTSIDE, state));
        assertEquals(false, invoke(rose, "nusacore$protectMutation", level, OUTSIDE, state, 3));
    }

    @Test
    void silverfishWakeUpGuardsBothTheRemovalAndTheReplacement() throws Exception {
        loadClaims();
        Level level = level(Level.OVERWORLD);
        BlockState state = Blocks.INFESTED_STONE.defaultBlockState();
        Entity silverfish = mock(Entity.class);
        Object hook = mock(SilverfishWakeUpGoalMixin.class, CALLS_REAL_METHODS);
        assertEquals(false, invoke(hook, "nusacore$protectBreak", level, INSIDE, true, silverfish));
        assertEquals(false, invoke(hook, "nusacore$protectMutation", level, INSIDE, state, 3));
        verify(level, never()).destroyBlock(any(), anyBoolean(), any());
        verify(level, never()).setBlock(any(), any(), anyInt());
        when(level.destroyBlock(OUTSIDE, true, silverfish)).thenReturn(true);
        when(level.setBlock(OUTSIDE, state, 3)).thenReturn(true);
        assertEquals(true, invoke(hook, "nusacore$protectBreak", level, OUTSIDE, true, silverfish));
        assertEquals(true, invoke(hook, "nusacore$protectMutation", level, OUTSIDE, state, 3));
    }

    @Test
    void beeBonemealIsGuardedAtTheCropItWouldGrow() throws Exception {
        loadClaims();
        ServerLevel level = mock(ServerLevel.class);
        when(level.dimension()).thenReturn(Level.OVERWORLD);
        RandomSource random = RandomSource.create(0);
        BonemealableBlock crop = mock(BonemealableBlock.class);
        BlockState state = Blocks.WHEAT.defaultBlockState();
        Object hook = mock(BeeGrowCropGoalMixin.class, CALLS_REAL_METHODS);
        invoke(hook, "nusacore$protectGrowth", crop, level, random, INSIDE, state);
        verify(crop, never()).performBonemeal(any(), any(), any(), any());
        invoke(hook, "nusacore$protectGrowth", crop, level, random, OUTSIDE, state);
        verify(crop).performBonemeal(level, random, OUTSIDE, state);
    }

    @Test
    void doorCropAndBerryGoalsRecheckTheTargetAtMutationTime() throws Exception {
        loadClaims();
        PathfinderMob mob = mock(PathfinderMob.class);
        Level world = level(Level.OVERWORLD);
        when(mob.level()).thenReturn(world);
        for (Class<?> type : List.of(BreakDoorGoalMixin.class, RabbitRaidGardenGoalMixin.class,
                FoxEatBerriesGoalMixin.class, TurtleLayEggGoalMixin.class)) {
            Object hook = mock(type, CALLS_REAL_METHODS);
            String handler = type == TurtleLayEggGoalMixin.class ? "nusacore$protectLaying" : "nusacore$protectMutation";
            field(hook, "mob", mob);
            String position = type == BreakDoorGoalMixin.class ? "doorPos" : "blockPos";
            field(hook, position, INSIDE);
            CallbackInfo blocked = callback();
            invoke(hook, handler, blocked);
            assertTrue(blocked.isCancelled(), type.getSimpleName());
            field(hook, position, OUTSIDE);
            CallbackInfo wilderness = callback();
            invoke(hook, handler, wilderness);
            assertFalse(wilderness.isCancelled(), type.getSimpleName());
            ProtectionRuntime.denyAll();
            CallbackInfo unavailable = callback();
            invoke(hook, handler, unavailable);
            assertTrue(unavailable.isCancelled(), type.getSimpleName());
            ProtectionRuntime.install(protection);
        }
    }

    @Test
    void targetPositionLocalsAndHarvestDoNotUseTheMobsPosition() throws Exception {
        loadClaims();
        Level level = level(Level.OVERWORLD);
        Object remove = mock(RemoveBlockGoalMixin.class, CALLS_REAL_METHODS);
        assertEquals(false, invoke(remove, "nusacore$protectRemoval", level, INSIDE, false));
        verify(level, never()).removeBlock(any(), anyBoolean());
        Object merge = mock(SilverfishMergeGoalMixin.class, CALLS_REAL_METHODS);
        PathfinderMob mob = mock(PathfinderMob.class);
        when(mob.level()).thenReturn(level);
        field(merge, "mob", mob);
        CallbackInfo infestation = callback();
        invoke(merge, "nusacore$protectMutation", infestation, INSIDE);
        assertTrue(infestation.isCancelled());
        Object harvest = mock(HarvestFarmlandMixin.class, CALLS_REAL_METHODS);
        field(harvest, "aboveFarmlandPos", INSIDE);
        ServerLevel server = mock(ServerLevel.class);
        when(server.dimension()).thenReturn(Level.OVERWORLD);
        CallbackInfo farming = callback();
        invoke(harvest, "nusacore$protectHarvest", server, null, 10L, farming);
        assertTrue(farming.isCancelled());
    }

    @Test
    void tramplingGuardsOnlyMobMutationAndLeaveEnvironmentalFarmlandAndPlayerRulesAlone() throws Exception {
        loadClaims();
        Level level = level(Level.OVERWORLD);
        BlockState state = Blocks.FARMLAND.defaultBlockState();
        Object egg = mock(TurtleEggBlockMixin.class, CALLS_REAL_METHODS);
        for (Entity actor : new Entity[]{mock(Mob.class), mock(Player.class), null}) {
            CallbackInfo farmland = callback();
            invokeStatic(FarmBlockMixin.class, "nusacore$protectTrampling", actor, state, level, INSIDE, farmland);
            assertEquals(actor instanceof Mob, farmland.isCancelled());
            CallbackInfo eggs = callback();
            invoke(egg, "nusacore$protectTrampling", level, state, INSIDE, actor, 3, eggs);
            assertEquals(actor instanceof Mob, eggs.isCancelled());
        }
    }

    @Test
    void sameCoordinatesInAnotherDimensionStayWilderness() throws Exception {
        loadClaims();
        Object hook = mock(EndermanLeaveBlockGoalMixin.class, CALLS_REAL_METHODS);
        CallbackInfoReturnable<Boolean> result = result();
        invoke(hook, "nusacore$protectPlacement", level(Level.NETHER), INSIDE, null, null, null, INSIDE.below(), result);
        assertFalse(result.isCancelled());
    }

    private void loadClaims() {
        cache.loadAll(List.of(
                Claim.created(ClaimKey.fromChunk("minecraft:overworld", 0, 0),
                        new ClaimOwner.Player(UUID.fromString("11111111-2222-3333-4444-555555555555")), Instant.EPOCH),
                Claim.created(ClaimKey.fromChunk("minecraft:overworld", 10, 4),
                        new ClaimOwner.Player(UUID.fromString("aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee")), Instant.EPOCH)));
        ProtectionRuntime.install(protection);
    }

    private static Level level(net.minecraft.resources.ResourceKey<Level> dimension) {
        Level level = mock(Level.class);
        when(level.dimension()).thenReturn(dimension);
        return level;
    }

    private static CallbackInfo callback() {
        return new CallbackInfo("mutation", true);
    }

    private static CallbackInfoReturnable<Boolean> result() {
        return new CallbackInfoReturnable<>("mutation", true, true);
    }

    private static Object invoke(Object target, String name, Object... args) throws Exception {
        Class<?> type = target.getClass();
        while (type != null) {
            for (Method method : type.getDeclaredMethods()) {
                if (method.getName().equals(name)) {
                    method.setAccessible(true);
                    return method.invoke(target, args);
                }
            }
            type = type.getSuperclass();
        }
        throw new NoSuchMethodException(name);
    }

    private static void invokeStatic(Class<?> type, String name, Object... args) throws Exception {
        for (Method method : type.getDeclaredMethods()) {
            if (method.getName().equals(name)) {
                method.setAccessible(true);
                method.invoke(null, args);
                return;
            }
        }
        throw new NoSuchMethodException(name);
    }

    private static void field(Object target, String name, Object value) throws Exception {
        Class<?> type = target.getClass();
        while (type != null) {
            try {
                Field field = type.getDeclaredField(name);
                field.setAccessible(true);
                field.set(target, value);
                return;
            } catch (NoSuchFieldException missing) {
                type = type.getSuperclass();
            }
        }
        throw new NoSuchFieldException(name);
    }
}
