package com.dave.nusacore.mixin;

import com.dave.nusacore.core.cache.ClaimCache;
import com.dave.nusacore.core.claim.*;
import com.dave.nusacore.server.protection.PlayerMutationContext;
import com.dave.nusacore.server.protection.ProtectionRuntime;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BucketPickup;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Executes the production mutation wrappers with real vanilla target selection and original placement writes.
 *
 * <p>These hooks carry the player's identity into a block write that vanilla performs deep inside an item or a goal,
 * so the write is judged at the position it actually changes rather than at the player.
 */
class PlayerMutationSafetyTest {
    private static final UUID OWNER = UUID.fromString("11111111-2222-3333-4444-555555555555");
    private static final UUID USE = UUID.fromString("22222222-2222-3333-4444-555555555555");
    private static final UUID CONTAINERS = UUID.fromString("33333333-2222-3333-4444-555555555555");
    private static final UUID BUILD = UUID.fromString("44444444-2222-3333-4444-555555555555");
    private static final UUID STRANGER = UUID.fromString("55555555-2222-3333-4444-555555555555");
    /** Chunk (0,0) edge: -1 is the last block of chunk (-1,0), which is claimed below. */
    private static final BlockPos EDGE = new BlockPos(-1, 64, 0);
    /** The first block of the next, unclaimed chunk east of EDGE. */
    private static final BlockPos WILDERNESS = new BlockPos(0, 64, 0);
    private ServerLevel level;
    private BlockItemPlacementMixin placementHook;
    private LevelMobMutationMixin writeHook;

    @BeforeAll static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @BeforeEach void load() {
        ClaimCache cache = new ClaimCache();
        Claim claim = Claim.created(ClaimKey.fromChunk("minecraft:overworld", -1, 0), ClaimOwner.player(OWNER), Instant.EPOCH)
                .withTrust(USE, Set.of(TrustedPermission.USE))
                .withTrust(CONTAINERS, Set.of(TrustedPermission.CONTAINERS))
                .withTrust(BUILD, Set.of(TrustedPermission.BUILD));
        cache.loadAll(List.of(claim));
        ProtectionRuntime.install(new ClaimProtection(cache, cache::ready, actor -> false));
        level = mock(ServerLevel.class);
        when(level.dimension()).thenReturn(Level.OVERWORLD);
        when(level.getBlockState(any())).thenReturn(Blocks.AIR.defaultBlockState());
        when(level.setBlock(any(), any(), anyInt())).thenReturn(true);
        placementHook = mock(BlockItemPlacementMixin.class, CALLS_REAL_METHODS);
        writeHook = mock(LevelMobMutationMixin.class, CALLS_REAL_METHODS);
        when(writeHook.dimension()).thenReturn(Level.OVERWORLD);
    }

    @AfterEach void clear() {
        PlayerMutationContext.restore(null);
        ProtectionRuntime.denyAll();
    }

    @Test void useOnlyContainersOnlyAndUntrustedCannotPlaceWithEitherHandOnReplacementOrAdjacentTargets() {
        for (UUID id : List.of(USE, CONTAINERS, STRANGER)) {
            for (InteractionHand hand : InteractionHand.values()) {
                ServerPlayer player = player(id, hand);
                for (BlockPlaceContext context : List.of(
                        context(player, hand, EDGE, Direction.EAST, Blocks.SHORT_GRASS.defaultBlockState()),
                        context(player, hand, WILDERNESS, Direction.WEST, Blocks.STONE.defaultBlockState()))) {
                    assertEquals(EDGE, context.getClickedPos(), "vanilla replacement/face selection must be authoritative");
                    assertFalse(place(context, Blocks.STONE.defaultBlockState()));
                    when(player.isSecondaryUseActive()).thenReturn(true);
                    assertTrue(context.isSecondaryUseActive());
                    assertFalse(place(context, Blocks.STONE.defaultBlockState()));
                    when(player.isSecondaryUseActive()).thenReturn(false);
                }
            }
        }
        verify(level, never()).setBlock(any(), any(), anyInt());
    }

    @Test void actualPlacementDoesNotRequireUseScopeAndOwnerDoesNotNeedPermissionAtUntouchedNeighbour() {
        for (UUID id : List.of(OWNER, BUILD)) {
            for (InteractionHand hand : InteractionHand.values()) {
                ServerPlayer player = player(id, hand);
                BlockPlaceContext replacement = context(player, hand, EDGE, Direction.EAST,
                        Blocks.SHORT_GRASS.defaultBlockState());
                assertTrue(place(replacement, Blocks.STONE.defaultBlockState()));
                verify(level, atLeastOnce()).setBlock(eq(EDGE), eq(Blocks.STONE.defaultBlockState()), anyInt());
            }
        }
    }

    @Test void adjustedPlacementContextAndBedHeadUseTheirActualClaimsBeforeAnyWrite() {
        ServerPlayer stranger = player(STRANGER, InteractionHand.MAIN_HAND);
        BlockPlaceContext initial = context(stranger, InteractionHand.MAIN_HAND, WILDERNESS,
                Direction.EAST, Blocks.AIR.defaultBlockState());
        BlockPlaceContext adjusted = BlockPlaceContext.at(initial, EDGE, Direction.UP);
        when(level.getBlockState(EDGE)).thenReturn(Blocks.AIR.defaultBlockState());
        assertFalse(place(adjusted, Blocks.STONE.defaultBlockState()));
        BlockPlaceContext foot = context(stranger, InteractionHand.MAIN_HAND, WILDERNESS,
                Direction.UP, Blocks.AIR.defaultBlockState());
        assertFalse(place(foot, Blocks.RED_BED.defaultBlockState().setValue(net.minecraft.world.level.block.BedBlock.FACING,
                Direction.WEST)), "a wilderness foot cannot write a bed head into a claim without build access there");
        assertTrue(place(context(stranger, InteractionHand.MAIN_HAND, WILDERNESS, Direction.UP,
                Blocks.AIR.defaultBlockState()), Blocks.STONE.defaultBlockState()));
    }

    @Test void missingLoadingOrFailedRuntimeDeniesEvenOwnersBeforePlacement() {
        ServerPlayer owner = player(OWNER, InteractionHand.OFF_HAND);
        BlockPlaceContext context = context(owner, InteractionHand.OFF_HAND, WILDERNESS, Direction.UP,
                Blocks.AIR.defaultBlockState());
        ClaimCache loading = new ClaimCache();
        for (ClaimProtection protection : new ClaimProtection[]{null,
                new ClaimProtection(loading, loading::ready, actor -> true), ClaimProtection.unavailable()}) {
            ProtectionRuntime.install(protection);
            assertFalse(place(context, Blocks.STONE.defaultBlockState()));
        }
        verify(level, never()).setBlock(any(), any(), anyInt());
    }

    @Test void itemUseScopesBlockWritesAtEachActualPositionAndAlwaysRestoreTheActor() {
        ItemStackMutationMixin itemHook = mock(ItemStackMutationMixin.class, CALLS_REAL_METHODS);
        AtomicInteger committed = new AtomicInteger();
        for (InteractionHand hand : InteractionHand.values()) {
            ServerPlayer use = player(USE, hand);
            Item tool = Items.IRON_SHOVEL;
            UseOnContext context = new UseOnContext(use, hand, hit(EDGE, Direction.UP));
            Operation<InteractionResult> mutate = args -> {
                CallbackInfoReturnable<Boolean> denied = new CallbackInfoReturnable<>("setBlock", true);
                invoke(writeHook, "nusacore$protectWrite", EDGE, Blocks.DIRT_PATH.defaultBlockState(), 3, 512, denied);
                if (!denied.isCancelled()) committed.incrementAndGet();
                CallbackInfoReturnable<Boolean> removed = new CallbackInfoReturnable<>("destroyBlock", true);
                invoke(writeHook, "nusacore$protectMobDestroy", EDGE, true, use, 512, removed);
                assertTrue(removed.isCancelled(), "drops must not run before a denied removal");
                return InteractionResult.FAIL;
            };
            assertSame(InteractionResult.FAIL, invoke(itemHook, "nusacore$useOn", tool, context, mutate));
            assertTrue(PlayerMutationContext.canWrite(Level.OVERWORLD, EDGE), "actor must be cleared after return");

            Operation<InteractionResultHolder<ItemStack>> throwing = args -> { throw new IllegalStateException("fixture"); };
            assertThrows(IllegalStateException.class, () -> invoke(itemHook, "nusacore$use", tool, level, use, hand, throwing));
            assertTrue(PlayerMutationContext.canWrite(Level.OVERWORLD, EDGE), "actor must be cleared on throw");

            Operation<InteractionResultHolder<ItemStack>> holder = args ->
                    InteractionResultHolder.fail(ItemStack.EMPTY);
            assertSame(InteractionResult.FAIL,
                    ((InteractionResultHolder<?>) invoke(itemHook, "nusacore$use", tool, level, use, hand, holder))
                            .getResult());
            assertTrue(PlayerMutationContext.canWrite(Level.OVERWORLD, EDGE), "actor must be cleared after a holder");
        }
        assertEquals(0, committed.get());
        ServerPlayer previous = PlayerMutationContext.enter(player(OWNER, InteractionHand.MAIN_HAND), level);
        assertTrue(PlayerMutationContext.canWrite(Level.OVERWORLD, EDGE));
        ServerPlayer nested = PlayerMutationContext.enter(player(USE, InteractionHand.OFF_HAND), level);
        assertFalse(PlayerMutationContext.canWrite(Level.OVERWORLD, EDGE));
        PlayerMutationContext.restore(nested);
        assertTrue(PlayerMutationContext.canWrite(Level.OVERWORLD, EDGE));
        PlayerMutationContext.restore(previous);
        for (ClaimProtection protection : new ClaimProtection[]{null, ClaimProtection.unavailable()}) {
            ProtectionRuntime.install(protection);
            ServerPlayer readyCheck = PlayerMutationContext.enter(player(OWNER, InteractionHand.MAIN_HAND), level);
            CallbackInfoReturnable<Boolean> denied = new CallbackInfoReturnable<>("setBlock", true);
            invoke(writeHook, "nusacore$protectWrite", WILDERNESS, Blocks.STONE.defaultBlockState(), 3, 512, denied);
            assertTrue(denied.isCancelled());
            PlayerMutationContext.restore(readyCheck);
        }
    }

    @Test void bucketPickupAndEmptyUseActualSourceDestinationAndNeverCallDeniedOriginalMutation() {
        BucketItemMutationMixin hook = mock(BucketItemMutationMixin.class, CALLS_REAL_METHODS);
        BucketPickup pickup = mock(BucketPickup.class);
        AtomicInteger pickups = new AtomicInteger();
        Operation<ItemStack> original = args -> {
            pickups.incrementAndGet();
            return pickup.pickupBlock((Player) args[1], level, (BlockPos) args[3], (BlockState) args[4]);
        };
        when(pickup.pickupBlock(any(), any(), any(), any())).thenReturn(new ItemStack(Items.WATER_BUCKET));
        for (UUID id : List.of(USE, CONTAINERS, STRANGER)) {
            ServerPlayer player = player(id, InteractionHand.OFF_HAND);
            assertSame(ItemStack.EMPTY, invoke(hook, "nusacore$protectPickup", pickup, player, level, EDGE,
                    Blocks.WATER.defaultBlockState(), original));
            CallbackInfoReturnable<Boolean> empty = new CallbackInfoReturnable<>("emptyContents", true);
            invoke(hook, "nusacore$protectEmpty", player, level, EDGE, hit(WILDERNESS, Direction.WEST), empty);
            assertTrue(empty.isCancelled());
            assertFalse(empty.getReturnValueZ());
        }
        assertEquals(0, pickups.get());
        assertFalse(((ItemStack) invoke(hook, "nusacore$protectPickup", pickup, player(OWNER, InteractionHand.MAIN_HAND),
                level, EDGE, Blocks.WATER.defaultBlockState(), original)).isEmpty());
        assertEquals(1, pickups.get());
        CallbackInfoReturnable<Boolean> wilderness = new CallbackInfoReturnable<>("emptyContents", true);
        invoke(hook, "nusacore$protectEmpty", player(STRANGER, InteractionHand.MAIN_HAND), level, WILDERNESS,
                hit(EDGE, Direction.EAST), wilderness);
        assertFalse(wilderness.isCancelled(), "a claimed support is not the destination");
    }

    private boolean place(BlockPlaceContext context, BlockState state) {
        BlockItem item = (BlockItem) Items.STONE;
        Operation<Boolean> vanilla = args -> (boolean) invoke(args[0], "placeBlock", args[1], args[2]);
        return (boolean) invoke(placementHook, "nusacore$protectPlacement", item, context, state, vanilla);
    }

    private BlockPlaceContext context(ServerPlayer player, InteractionHand hand, BlockPos clicked, Direction face,
            BlockState clickedState) {
        when(level.getBlockState(clicked)).thenReturn(clickedState);
        return new BlockPlaceContext(new UseOnContext(player, hand, hit(clicked, face)));
    }

    private ServerPlayer player(UUID id, InteractionHand hand) {
        ServerPlayer player = mock(ServerPlayer.class);
        when(player.getUUID()).thenReturn(id);
        when(player.level()).thenReturn(level);
        when(player.getItemInHand(hand)).thenReturn(new ItemStack(Items.STONE));
        return player;
    }

    private static BlockHitResult hit(BlockPos pos, Direction face) {
        return new BlockHitResult(Vec3.atCenterOf(pos), face, pos, false);
    }

    private static Object invoke(Object target, String name, Object... args) {
        for (Class<?> type = target.getClass(); type != null; type = type.getSuperclass()) {
            for (Method method : type.getDeclaredMethods()) {
                if (!method.getName().equals(name)) continue;
                try {
                    method.setAccessible(true);
                    return method.invoke(target, args);
                } catch (InvocationTargetException exception) {
                    if (exception.getCause() instanceof RuntimeException cause) throw cause;
                    if (exception.getCause() instanceof Error cause) throw cause;
                    throw new AssertionError(exception.getCause());
                } catch (ReflectiveOperationException exception) {
                    throw new AssertionError(exception);
                }
            }
        }
        throw new AssertionError("Missing hook: " + name);
    }
}
