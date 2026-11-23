package com.dave.nusacore.server.revival;

import com.dave.nusacore.core.currency.CurrencyReason;
import com.dave.nusacore.core.currency.CurrencyService;
import com.dave.nusacore.core.message.MessageText;
import com.dave.nusacore.core.message.Messages;
import com.dave.nusacore.core.permission.PermissionNodes;
import com.dave.nusacore.core.revival.RevivalPolicy;
import com.dave.nusacore.core.revival.RevivalRules;
import com.dave.nusacore.core.storage.StorageResult;
import com.dave.nusacore.server.storage.CurrencyStorageLifecycle;

import net.minecraft.server.level.ServerPlayer;

import org.slf4j.LoggerFactory;

import java.util.OptionalLong;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Charges the horse revival fee.
 *
 * <p>This class is the only place that knows a revival costs Scrip. It holds no reference to the mod that owns horses:
 * the mixin that guards the revive button asks {@link #decide} before the button runs and {@link #charge} after it
 * succeeded, so this stays testable without the third-party mod present.
 *
 * <p>Fail-safe direction: when the currency service is not ready, or no price is configured, or the player is exempt,
 * the revival passes through untouched. A storage problem must never make a player's horse unrecoverable, which is the
 * opposite of the claim-protection rule and deliberate — a lost claim is an inconvenience, a lost horse is a loss of
 * property that took hours to earn.
 */
public final class RevivalFee {
    private static volatile RevivalPolicy policy = RevivalPolicy.none();
    private static volatile Supplier<CurrencyService> currency = () -> CurrencyStorageLifecycle.service().orElse(null);
    private static volatile boolean enabled = true;

    private RevivalFee() {
    }

    /** Publishes the policy for this server session. */
    public static void install(RevivalPolicy next) {
        policy = next == null ? RevivalPolicy.none() : next;
        enabled = true;
    }

    /** Drops the fee, for a stop. */
    public static void clear() {
        policy = RevivalPolicy.none();
        enabled = false;
    }

    /** Overrides the currency source, for tests. */
    static void useCurrencySource(Supplier<CurrencyService> source) {
        currency = source;
    }

    /** The price currently in force, or 0 when revival is free. */
    public static long price() {
        return policy.revivalPrice();
    }

    /** True when a revival would be charged. */
    public static boolean charges() {
        return enabled && policy.priced();
    }

    /** The decision for one player, or {@code null} when the service cannot answer and the revival should pass. */
    public static RevivalRules.Decision decide(ServerPlayer player) {
        if (!charges() || player == null) {
            return RevivalRules.Decision.FREE;
        }
        if (PermissionNodes.check(player, PermissionNodes.REVIVAL_EXEMPT)) {
            return RevivalRules.Decision.FREE;
        }
        CurrencyService service = currency.get();
        if (service == null || !service.ready()) {
            return RevivalRules.Decision.FREE;
        }
        OptionalLong balance = service.balance(player.getUUID());
        return RevivalRules.decide(policy, balance.orElse(0L));
    }

    /** The message to send when the wallet cannot cover the price. */
    public static net.minecraft.network.chat.Component refusedMessage() {
        return MessageText.component(Messages.REVIVAL_NO_SCRIP, policy.revivalPrice());
    }

    /**
     * Charges one successful revival.
     *
     * <p>Called only after the third-party revive reported success, so the Scrip is never taken for a revival that did
     * not happen. The reference is the horse's id, which makes the ledger row traceable to the animal.
     */
    public static void charge(ServerPlayer player, UUID horseId) {
        if (!charges() || player == null || horseId == null) {
            return;
        }
        if (PermissionNodes.check(player, PermissionNodes.REVIVAL_EXEMPT)) {
            return;
        }
        CurrencyService service = currency.get();
        if (service == null || !service.ready()) {
            return;
        }
        long amount = policy.revivalPrice();
        if (amount <= 0) {
            return;
        }
        service.change(UUID.randomUUID(), player.getUUID(), -amount, CurrencyReason.REVIVAL_FEE,
                        horseId.toString())
                .whenComplete((result, failure) -> report(player, result, failure, amount));
    }

    private static void report(ServerPlayer player, StorageResult<?> result, Throwable failure, long amount) {
        if (failure != null || result == null || result.failed()) {
            LoggerFactory.getLogger("nusacore").warn(
                    "Revival fee for {} could not be saved; the horse was revived for free", player.getUUID(),
                    failure);
            return;
        }
        player.sendSystemMessage(MessageText.component(Messages.REVIVAL_CHARGED, amount));
    }
}
