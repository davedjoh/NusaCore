package com.dave.nusacore.server.quest;

import com.dave.nusacore.core.quest.QuestObjectiveKind;
import com.dave.nusacore.core.quest.QuestRepository;
import com.dave.nusacore.core.quest.QuestRequest;
import com.dave.nusacore.core.quest.QuestService;
import com.dave.nusacore.server.storage.QuestStorageLifecycle;

import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import org.slf4j.LoggerFactory;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Feeds real gameplay into the quest engine and delivers queued item rewards.
 *
 * <p>This class is the only place that turns a game event into a {@link QuestRequest.Signal}. It deliberately does no
 * deciding: the repository re-reads guild membership and progress inside its transaction, so a signal that arrives
 * after a membership change is judged against the state at write time.
 *
 * <p>Signals are best-effort. A quest write that cannot start (storage closed, server stopping) is dropped rather than
 * queued, because a dropped block-break is a missed count while a queue that outlives the server is a leak. A write
 * that starts and then fails is reported once and does not retry, for the same reason a claim write does not.
 */
public final class QuestSignalRuntime {
    private QuestSignalRuntime() {
    }

    /** Registers the gameplay hooks. Called once from the server entrypoint. */
    public static void install() {
        PlayerBlockBreakEvents.AFTER.register((level, player, pos, state, blockEntity) -> {
            if (level.isClientSide() || !(player instanceof ServerPlayer serverPlayer)) {
                return;
            }
            signal(serverPlayer, QuestObjectiveKind.BLOCK_BREAK,
                    BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString());
        });

        ServerLivingEntityEvents.AFTER_DEATH.register((entity, damageSource) -> {
            if (!(damageSource.getEntity() instanceof ServerPlayer killer)) {
                return;
            }
            signal(killer, QuestObjectiveKind.ENTITY_KILL,
                    BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString());
        });

        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) ->
                deliverPendingItems(handler.getPlayer()));
    }

    /** Sends one observed activity to the quest engine, if it is ready. */
    static void signal(ServerPlayer player, QuestObjectiveKind kind, String subject) {
        QuestService service = QuestStorageLifecycle.service().orElse(null);
        if (service == null || !service.ready()) {
            return;
        }
        service.apply(new QuestRequest.Signal(player.getUUID(), kind, subject, 1))
                .whenComplete((result, failure) -> {
                    if (failure != null) {
                        LoggerFactory.getLogger("nusacore")
                                .warn("Quest signal {} {} could not be applied", kind, subject, failure);
                    }
                });
    }

    /**
     * Gives a player every queued item reward and marks it delivered.
     *
     * <p>Delivery happens before the mark so a crash between them re-delivers rather than loses the item. A duplicate
     * item is a smaller failure than a vanished one, and the mark is idempotent.
     */
    static void deliverPendingItems(ServerPlayer player) {
        QuestService service = QuestStorageLifecycle.service().orElse(null);
        if (service == null || !service.ready()) {
            return;
        }
        service.pendingItems(player.getUUID()).whenComplete((result, failure) -> {
            if (failure != null || result == null || result.failed()) {
                return;
            }
            List<QuestRepository.PendingItem> pending = result.valueOrNull();
            if (pending == null || pending.isEmpty()) {
                return;
            }
            player.server.execute(() -> {
                for (QuestRepository.PendingItem entry : pending) {
                    Optional<Item> item = BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse(entry.itemId()));
                    if (item.isEmpty()) {
                        LoggerFactory.getLogger("nusacore")
                                .warn("Quest reward names unknown item {}; skipping", entry.itemId());
                        continue;
                    }
                    int remaining = entry.count();
                    int maxStack = Math.max(1, item.get().getDefaultMaxStackSize());
                    while (remaining > 0) {
                        int size = Math.min(remaining, maxStack);
                        ItemStack stack = new ItemStack(item.get(), size);
                        if (!player.getInventory().add(stack)) {
                            player.drop(stack, false);
                        }
                        remaining -= size;
                    }
                }
                service.markDelivered(pending.stream().map(QuestRepository.PendingItem::id).toList(),
                        Instant.now());
            });
        });
    }

}
