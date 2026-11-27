package com.dave.nusacore.mixin;

import com.dave.nusacore.core.cache.ClaimCache;
import com.dave.nusacore.core.claim.*;
import com.dave.nusacore.server.protection.ProtectionHooks;
import com.dave.nusacore.server.protection.ProtectionRuntime;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.bytebuddy.ByteBuddy;
import net.bytebuddy.agent.ByteBuddyAgent;
import net.bytebuddy.asm.MemberSubstitution;
import net.bytebuddy.dynamic.loading.ClassReloadingStrategy;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.PlayerAdvancements;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Abilities;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.*;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.time.Instant;
import java.util.*;

import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.takesArguments;
import static net.bytebuddy.matcher.ElementMatchers.isDeclaredBy;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Runs vanilla's real hand, fallback, placement and break pipeline on 1.21.1 with the production hooks at the point
 * Fabric calls them.
 *
 * <p>Fabric 0.116 for 1.21.1 has no {@code BlockEvents}; the block-interaction guard is {@code UseBlockCallback},
 * which Fabric invokes at the head of {@code ServerPlayerGameMode.useItemOn}. This test substitutes the two
 * {@code BlockState} calls that method makes with a wrapper that asks the same callback first, which is the same
 * decision order: a non-PASS answer ends the interaction before any block behaviour runs.
 *
 * <p>This is the check that an owner can still open a crafting table, a furnace, a fence gate, a trapdoor, a door and
 * a button inside their own claim, while a stranger cannot.
 */
public class VanillaAccessPipelineTest {
    private static final UUID OWNER = new UUID(0, 1);
    private static final UUID USE = new UUID(0, 2);
    private static final UUID CONTAINERS = new UUID(0, 3);
    private static final UUID BUILD = new UUID(0, 4);
    private static final UUID STRANGER = new UUID(0, 5);
    /** Last block of chunk (-1,0), which is the owner's claim. */
    private static final BlockPos EDGE = new BlockPos(-1, 64, 0);
    /** First block of chunk (0,0). */
    private static final BlockPos OUTSIDE = new BlockPos(0, 64, 0);
    private static ClassReloadingStrategy reloading;
    private static final BlockItemPlacementMixin PLACEMENT = mock(BlockItemPlacementMixin.class, CALLS_REAL_METHODS);
    private final Map<BlockPos, BlockState> blocks = new HashMap<>();
    private ServerLevel level;

    @BeforeAll static void bootstrap() throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        ProtectionHooks.install();
        ByteBuddyAgent.install();
        reloading = ClassReloadingStrategy.fromInstalledAgent();
        // Keep vanilla control flow and mutations; omit advancement bookkeeping that needs a running server.
        new ByteBuddy().redefine(ServerPlayerGameMode.class)
                .visit(MemberSubstitution.strict().method(named("useItemOn").and(takesArguments(5)))
                        .replaceWith(VanillaAccessPipelineTest.class.getMethod("blockItemUse", BlockState.class,
                                ItemStack.class, Level.class, Player.class, InteractionHand.class, BlockHitResult.class))
                        .on(named("useItemOn")))
                .visit(MemberSubstitution.strict().method(named("useWithoutItem"))
                        .replaceWith(VanillaAccessPipelineTest.class.getMethod("blockUse", BlockState.class,
                                Level.class, Player.class, BlockHitResult.class)).on(named("useItemOn")))
                .visit(MemberSubstitution.strict().method(named("trigger").and(isDeclaredBy(
                        net.minecraft.advancements.critereon.ItemUsedOnLocationTrigger.class)))
                        .stub().on(named("useItemOn")))
                .visit(MemberSubstitution.strict().method(named("trigger").and(isDeclaredBy(
                        net.minecraft.advancements.critereon.DefaultBlockInteractionTrigger.class)))
                        .stub().on(named("useItemOn")))
                .visit(MemberSubstitution.strict().method(named("playerWillDestroy"))
                        .replaceWith(VanillaAccessPipelineTest.class.getMethod("beforeDestroy", Block.class,
                                Level.class, BlockPos.class, BlockState.class, Player.class)).on(named("destroyBlock")))
                .make().load(ServerPlayerGameMode.class.getClassLoader(), reloading);
        new ByteBuddy().redefine(BlockItem.class)
                .visit(MemberSubstitution.strict().method(named("trigger").and(isDeclaredBy(
                        net.minecraft.advancements.critereon.ItemUsedOnLocationTrigger.class)))
                        .stub().on(named("place")))
                .visit(MemberSubstitution.strict().method(named("placeBlock"))
                        .replaceWith(VanillaAccessPipelineTest.class.getMethod("place", BlockItem.class,
                                BlockPlaceContext.class, BlockState.class)).on(named("place")))
                .make().load(BlockItem.class.getClassLoader(), reloading);
    }

    @AfterAll static void resetVanilla() throws Exception {
        if (reloading != null) reloading.reset(ServerPlayerGameMode.class, BlockItem.class);
    }

    @BeforeEach void load() {
        ClaimCache cache = new ClaimCache();
        cache.loadAll(List.of(Claim.created(ClaimKey.fromChunk("minecraft:overworld", -1, 0),
                ClaimOwner.player(OWNER), Instant.EPOCH)
                .withTrust(USE, Set.of(TrustedPermission.USE))
                .withTrust(CONTAINERS, Set.of(TrustedPermission.CONTAINERS))
                .withTrust(BUILD, Set.of(TrustedPermission.BUILD))));
        ProtectionRuntime.install(new ClaimProtection(cache, cache::ready, player -> false));
        level = mock(ServerLevel.class);
        when(level.dimension()).thenReturn(Level.OVERWORLD);
        when(level.enabledFeatures()).thenReturn(FeatureFlags.VANILLA_SET);
        when(level.getRandom()).thenReturn(net.minecraft.util.RandomSource.create(0));
        when(level.getBlockState(any())).thenAnswer(call -> blocks.getOrDefault(call.getArgument(0), Blocks.AIR.defaultBlockState()));
        when(level.getFluidState(any())).thenReturn(net.minecraft.world.level.material.Fluids.EMPTY.defaultFluidState());
        when(level.isUnobstructed(any(), any(), any())).thenReturn(true);
        when(level.setBlock(any(), any(), anyInt())).thenAnswer(call -> {
            blocks.put(((BlockPos) call.getArgument(0)).immutable(), call.getArgument(1));
            return true;
        });
        when(level.removeBlock(any(), anyBoolean())).thenAnswer(call -> {
            blocks.put(((BlockPos) call.getArgument(0)).immutable(), Blocks.AIR.defaultBlockState());
            return true;
        });
    }

    @AfterEach void clear() { ProtectionRuntime.denyAll(); }

    @Test void ownerAndUseScopesReachActualVanillaMenusAndControls() {
        for (UUID id : List.of(OWNER, USE, CONTAINERS, BUILD, STRANGER)) {
            for (Block block : List.of(Blocks.CRAFTING_TABLE, Blocks.FURNACE, Blocks.OAK_FENCE_GATE,
                    Blocks.OAK_TRAPDOOR, Blocks.OAK_DOOR, Blocks.STONE_BUTTON)) {
                boolean container = block == Blocks.FURNACE;
                boolean allowed = id.equals(OWNER) || id.equals(container ? CONTAINERS : USE);
                for (Item item : List.of(Items.AIR, Items.STICK, Items.STONE)) {
                    blocks.clear();
                    blocks.put(EDGE, block.defaultBlockState());
                    blocks.put(OUTSIDE, Blocks.STONE.defaultBlockState());
                    BlockEntity entity = container ? new net.minecraft.world.level.block.entity.FurnaceBlockEntity(
                            EDGE, block.defaultBlockState()) : null;
                    when(level.getBlockEntity(EDGE)).thenReturn(entity);
                    ServerPlayer player = player(id, InteractionHand.MAIN_HAND, item);
                    use(player, InteractionHand.MAIN_HAND, EDGE, Direction.EAST);
                    if (container || block == Blocks.CRAFTING_TABLE) {
                        long opened = mockingDetails(player).getInvocations().stream()
                                .filter(invocation -> invocation.getMethod().getName().equals("openMenu"))
                                .count();
                        assertEquals(allowed ? 1 : 0, opened, block + " " + id + " " + item);
                    } else {
                        assertEquals(allowed, !blocks.get(EDGE).equals(block.defaultBlockState()), block + " " + id + " " + item);
                    }
                    assertEquals(Blocks.STONE.defaultBlockState(), blocks.get(OUTSIDE), "no guessed neighbour mutation");
                }
            }
        }
    }

    @Test void offhandBlockSideCallsRespectVanillaMainHandOnlyFallback() {
        for (UUID id : List.of(OWNER, USE, CONTAINERS, BUILD, STRANGER)) {
            for (Block block : List.of(Blocks.CRAFTING_TABLE, Blocks.FURNACE, Blocks.OAK_FENCE_GATE, Blocks.OAK_TRAPDOOR)) {
                blocks.clear();
                blocks.put(EDGE, block.defaultBlockState());
                blocks.put(EDGE.above(), Blocks.STONE.defaultBlockState());
                when(level.getBlockEntity(EDGE)).thenReturn(block == Blocks.FURNACE
                        ? new net.minecraft.world.level.block.entity.FurnaceBlockEntity(EDGE, block.defaultBlockState()) : null);
                ServerPlayer player = player(id, InteractionHand.OFF_HAND, Items.STICK);
                use(player, InteractionHand.OFF_HAND, EDGE, Direction.UP);
                verify(player, never()).openMenu(any());
                assertEquals(block.defaultBlockState(), blocks.get(EDGE), "vanilla does not run empty-hand fallback for offhand");
            }
        }
    }

    @Test void owningOneEdgeDoesNotGrantPlacementOrBreakInTheAdjacentClaim() {
        ClaimCache cache = new ClaimCache();
        cache.loadAll(List.of(Claim.created(ClaimKey.fromChunk("minecraft:overworld", -1, 0),
                ClaimOwner.player(OWNER), Instant.EPOCH), Claim.created(ClaimKey.fromChunk("minecraft:overworld", 0, 0),
                ClaimOwner.ADMIN, Instant.EPOCH)));
        ProtectionRuntime.install(new ClaimProtection(cache, cache::ready, player -> false));
        for (InteractionHand hand : InteractionHand.values()) {
            blocks.clear();
            blocks.put(EDGE, Blocks.STONE.defaultBlockState());
            ServerPlayer owner = player(OWNER, hand, Items.STONE);
            use(owner, hand, EDGE, Direction.EAST);
            assertTrue(level.getBlockState(OUTSIDE).isAir());
            blocks.put(OUTSIDE, Blocks.STONE.defaultBlockState());
            assertFalse(destroy(owner, OUTSIDE));
            assertEquals(Blocks.STONE.defaultBlockState(), blocks.get(OUTSIDE));
        }
    }

    @Test void placementAndBreakMatrixUsesActualVanillaMutationsAtExactEdges() {
        for (UUID id : List.of(OWNER, USE, CONTAINERS, BUILD, STRANGER)) {
            for (InteractionHand hand : InteractionHand.values()) {
                for (boolean replacement : List.of(false, true)) {
                    for (boolean sneaking : List.of(false, true)) {
                        blocks.clear();
                        BlockPos clicked = replacement ? EDGE : OUTSIDE;
                        blocks.put(clicked, replacement ? Blocks.SHORT_GRASS.defaultBlockState() : Blocks.STONE.defaultBlockState());
                        ServerPlayer player = player(id, hand, Items.STONE);
                        when(player.isSecondaryUseActive()).thenReturn(sneaking);
                        use(player, hand, clicked, Direction.WEST);
                        assertEquals(id.equals(OWNER) || id.equals(BUILD), blocks.get(EDGE) == Blocks.STONE.defaultBlockState(),
                                id + " " + hand + " replacement=" + replacement + " sneaking=" + sneaking);
                    }
                }
                blocks.put(EDGE, Blocks.STONE.defaultBlockState());
                ServerPlayer player = player(id, hand, Items.STONE);
                assertEquals(id.equals(OWNER) || id.equals(BUILD), destroy(player, EDGE));
                assertEquals(id.equals(OWNER) || id.equals(BUILD), blocks.get(EDGE).isAir());
            }
        }
    }

    @Test void pottedBlockInsertionAndRemovalRequireBuildWithEitherHand() {
        for (UUID id : List.of(OWNER, USE, CONTAINERS, BUILD, STRANGER)) {
            boolean allowed = id.equals(OWNER) || id.equals(BUILD);
            for (InteractionHand hand : InteractionHand.values()) {
                blocks.put(EDGE, Blocks.FLOWER_POT.defaultBlockState());
                use(player(id, hand, Items.DANDELION), hand, EDGE, Direction.UP);
                assertEquals(allowed ? Blocks.POTTED_DANDELION.defaultBlockState() : Blocks.FLOWER_POT.defaultBlockState(),
                        blocks.get(EDGE), "use is not a block-placement grant: " + id + " " + hand);
            }
            blocks.put(EDGE, Blocks.POTTED_DANDELION.defaultBlockState());
            use(player(id, InteractionHand.MAIN_HAND, Items.AIR), InteractionHand.MAIN_HAND, EDGE, Direction.UP);
            assertEquals(allowed ? Blocks.FLOWER_POT.defaultBlockState() : Blocks.POTTED_DANDELION.defaultBlockState(),
                    blocks.get(EDGE), "use is not a block-removal grant: " + id);
        }
    }

    @Test void everyContainerKindAndMinecartRequiresOnlyContainerScopeForBothHands() {
        for (UUID id : List.of(OWNER, USE, CONTAINERS, BUILD, STRANGER)) {
            boolean allowed = id.equals(OWNER) || id.equals(CONTAINERS);
            for (Block block : List.of(Blocks.CHEST, Blocks.BARREL, Blocks.FURNACE, Blocks.HOPPER,
                    Blocks.SHULKER_BOX, Blocks.ENDER_CHEST)) {
                BlockState state = block.defaultBlockState();
                blocks.put(EDGE, state);
                BlockEntity entity = ((net.minecraft.world.level.block.EntityBlock) block).newBlockEntity(EDGE, state);
                when(level.getBlockEntity(EDGE)).thenReturn(entity);
                for (InteractionHand hand : InteractionHand.values()) {
                    ServerPlayer player = player(id, hand, Items.STICK);
                    InteractionResult result = UseBlockCallback.EVENT.invoker().interact(player, level, hand,
                            new BlockHitResult(Vec3.atCenterOf(EDGE), Direction.UP, EDGE, false));
                    if (allowed) assertSame(InteractionResult.PASS, result, block.toString());
                    else assertSame(InteractionResult.FAIL, result, block.toString());
                }
            }
            for (InteractionHand hand : InteractionHand.values()) {
                var minecart = mock(net.minecraft.world.entity.vehicle.MinecartChest.class);
                when(minecart.blockPosition()).thenReturn(EDGE);
                assertSame(allowed ? InteractionResult.PASS : InteractionResult.FAIL,
                        UseEntityCallback.EVENT.invoker().interact(player(id, hand, Items.STICK), level, hand, minecart, null));
            }
        }
    }

    @Test void absentLoadingAndFailedViewsStopActualVanillaMutationEvenForOwnerAndBypass() {
        ClaimCache loading = new ClaimCache();
        for (ClaimProtection protection : new ClaimProtection[]{null, ClaimProtection.unavailable(),
                new ClaimProtection(loading, loading::ready, player -> true)}) {
            ProtectionRuntime.install(protection);
            for (InteractionHand hand : InteractionHand.values()) {
                blocks.put(EDGE, Blocks.SHORT_GRASS.defaultBlockState());
                use(player(OWNER, hand, Items.STONE), hand, EDGE, Direction.UP);
                assertEquals(Blocks.SHORT_GRASS.defaultBlockState(), blocks.get(EDGE));
                blocks.put(EDGE, Blocks.STONE.defaultBlockState());
                assertFalse(destroy(player(OWNER, hand, Items.STONE), EDGE));
                assertEquals(Blocks.STONE.defaultBlockState(), blocks.get(EDGE));
                blocks.put(EDGE, Blocks.OAK_TRAPDOOR.defaultBlockState());
                use(player(OWNER, hand, Items.AIR), hand, EDGE, Direction.UP);
                assertEquals(Blocks.OAK_TRAPDOOR.defaultBlockState(), blocks.get(EDGE));
            }
        }
    }

    @Test void wildernessDestinationDoesNotRequireUseOnClaimedSupport() {
        blocks.put(EDGE, Blocks.STONE.defaultBlockState());
        ServerPlayer player = player(STRANGER, InteractionHand.OFF_HAND, Items.STONE);
        use(player, InteractionHand.OFF_HAND, EDGE, Direction.EAST);
        assertEquals(Blocks.STONE.defaultBlockState(), blocks.get(OUTSIDE));
        blocks.put(EDGE, Blocks.STONE.defaultBlockState());
        assertTrue(destroy(player, OUTSIDE));
        assertEquals(Blocks.STONE.defaultBlockState(), blocks.get(EDGE));
    }

    private ServerPlayer player(UUID id, InteractionHand hand, Item item) {
        ServerPlayer player = mock(ServerPlayer.class);
        ItemStack held = item == Items.AIR ? ItemStack.EMPTY : new ItemStack(item, 64);
        when(player.getUUID()).thenReturn(id);
        when(player.level()).thenReturn(level);
        when(player.serverLevel()).thenReturn(level);
        when(player.getItemInHand(any())).thenAnswer(call -> call.getArgument(0) == hand ? held : ItemStack.EMPTY);
        when(player.getMainHandItem()).thenReturn(hand == InteractionHand.MAIN_HAND ? held : ItemStack.EMPTY);
        when(player.getOffhandItem()).thenReturn(hand == InteractionHand.OFF_HAND ? held : ItemStack.EMPTY);
        when(player.getDirection()).thenReturn(Direction.EAST);
        when(player.getAbilities()).thenReturn(new Abilities());
        when(player.getCooldowns()).thenReturn(mock(ItemCooldowns.class));
        when(player.getAdvancements()).thenReturn(mock(PlayerAdvancements.class));
        when(player.mayBuild()).thenReturn(true);
        return player;
    }

    private InteractionResult use(ServerPlayer player, InteractionHand hand, BlockPos pos, Direction face) {
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(pos), face, pos, false);
        InteractionResult result = UseBlockCallback.EVENT.invoker().interact(player, level, hand, hit);
        return result == InteractionResult.PASS
                ? new ServerPlayerGameMode(player).useItemOn(player, level, player.getItemInHand(hand), hand, hit) : result;
    }

    private boolean destroy(ServerPlayer player, BlockPos pos) {
        try {
            return new ServerPlayerGameMode(player).destroyBlock(pos);
        } catch (DeniedBreak ignored) {
            return false;
        }
    }

    /** The block-interaction guard, in the same order Fabric runs {@code UseBlockCallback}. */
    public static net.minecraft.world.ItemInteractionResult blockItemUse(BlockState state, ItemStack stack,
            Level level, Player player, InteractionHand hand, BlockHitResult hit) {
        InteractionResult guard = UseBlockCallback.EVENT.invoker().interact(player, level, hand, hit);
        return guard == InteractionResult.PASS
                ? state.useItemOn(stack, level, player, hand, hit)
                : net.minecraft.world.ItemInteractionResult.FAIL;
    }

    /** The empty-hand fallback, guarded by the same callback. */
    public static InteractionResult blockUse(BlockState state, Level level, Player player, BlockHitResult hit) {
        InteractionResult result = UseBlockCallback.EVENT.invoker()
                .interact(player, level, InteractionHand.MAIN_HAND, hit);
        return result == InteractionResult.PASS ? state.useWithoutItem(level, player, hit) : result;
    }

    public static BlockState beforeDestroy(Block block, Level level, BlockPos pos, BlockState state, Player player) {
        if (!net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents.BEFORE.invoker()
                .beforeBlockBreak((ServerLevel) level, player, pos, state, level.getBlockEntity(pos))) {
            throw new DeniedBreak();
        }
        return block.playerWillDestroy(level, pos, state, player);
    }

    public static boolean place(BlockItem item, BlockPlaceContext context, BlockState state) {
        Operation<Boolean> vanilla = args -> (boolean) invoke(args[0], "placeBlock", args[1], args[2]);
        return (boolean) invoke(PLACEMENT, "nusacore$protectPlacement", item, context, state, vanilla);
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

    private static final class DeniedBreak extends RuntimeException { }
}
