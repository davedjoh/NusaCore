package com.dave.nusacore.server.quest;

import com.dave.nusacore.core.message.QuestText;
import com.dave.nusacore.core.quest.QuestObjectiveKind;
import com.dave.nusacore.core.quest.QuestRepository;
import com.dave.nusacore.core.quest.QuestRequest;
import com.dave.nusacore.core.quest.QuestResult;
import com.dave.nusacore.core.quest.QuestService;
import com.dave.nusacore.server.storage.QuestStorageLifecycle;

import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import org.slf4j.LoggerFactory;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Feeds real gameplay into the quest engine, delivers queued item rewards, and tells the player what happened.
 *
 * <p>This class is the only place that turns a game event into a {@link QuestRequest.Signal}. It deliberately does no
 * deciding: the repository re-reads guild membership and progress inside its transaction, so a signal that arrives
 * after a membership change is judged against the state at write time.
 *
 * <p>Signals are best-effort. A quest write that cannot start (storage closed, server stopping) is dropped rather than
 * queued, because a dropped block-break is a missed count while a queue that outlives the server is a leak. A write
 * that starts and then fails is reported once and does not retry, for the same reason a claim write does not.
 *
 * <p>Feedback is split by frequency. A completion is rare and goes to chat, naming the quest and what it paid. Progress
 * arrives on almost every block break and would bury chat, so it goes to the action bar and is limited to one line per
 * player every two seconds. A player who wants the exact count at any moment uses {@code /quest info}.
 */
public final class QuestSignalRuntime {
    /** How often one player may see a progress line, so mining does not flicker the action bar. */
    static final long PROGRESS_FEEDBACK_INTERVAL_NANOS = 2_000_000_000L;

    private static final QuestFeedbackThrottle PROGRESS_FEEDBACK =
            new QuestFeedbackThrottle(PROGRESS_FEEDBACK_INTERVAL_NANOS, System::nanoTime);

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
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) ->
                PROGRESS_FEEDBACK.forget(handler.getPlayer().getUUID()));
    }

    /** Sends one observed activity to the quest engine, if it is ready. */
    public static void signal(ServerPlayer player, QuestObjectiveKind kind, String subject) {
        signal(player, kind, subject, 1);
    }

    /**
     * Sends one observed activity with an amount, so a picked-up stack of four counts as four.
     *
     * <p>Mixins and the gameplay listeners call this; nothing else should, because the repository expects one signal
     * per observed fact and builds its own transaction around it.
     */
    public static void signal(ServerPlayer player, QuestObjectiveKind kind, String subject, int amount) {
        QuestService service = QuestStorageLifecycle.service().orElse(null);
        if (service == null || !service.ready()) {
            return;
        }
        service.apply(new QuestRequest.Signal(player.getUUID(), kind, subject, amount))
                .whenComplete((result, failure) -> {
                    if (failure != null) {
                        LoggerFactory.getLogger("nusacore")
                                .warn("Quest signal {} {} could not be applied", kind, subject, failure);
                        return;
                    }
                    report(player, result);
                });
    }

    /**
     * Shows the player what the signal changed.
     *
     * <p>One signal can advance several quests (GQ-010), but the engine answers with one result. The repository
     * prefers a completion, so the line worth interrupting a player for is not lost when a second quest merely
     * advances. The other quests remain visible in {@code /quest info}.
     */
    private static void report(ServerPlayer player, QuestResult result) {
        if (result == null || result.quest() == null) {
            return;
        }
        switch (result.status()) {
            case COMPLETED -> {
                Component message = QuestText.completed(result.quest());
                player.server.execute(() -> player.sendSystemMessage(message));
            }
            case PROGRESSED -> {
                if (!PROGRESS_FEEDBACK.allow(player.getUUID())) {
                    return;
                }
                Component message = QuestText.progress(result.quest(), result.amount());
                player.server.execute(() -> player.displayClientMessage(message, true));
            }
            default -> {
                // NO_MATCH, NO_GUILD, and the already-complete answers are not worth a line on every event.
            }
        }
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
