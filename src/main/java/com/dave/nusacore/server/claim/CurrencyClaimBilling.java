package com.dave.nusacore.server.claim;

import com.dave.nusacore.core.claim.ClaimBilling;
import com.dave.nusacore.core.currency.CurrencyReason;
import com.dave.nusacore.core.currency.CurrencyService;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/**
 * Moves claim money through the Scrip wallet.
 *
 * <p>Insufficient funds is read from the currency result rather than checked beforehand: a balance read followed by a
 * debit is two steps, and the wallet can change between them. The repository refuses an overdraft, so the refusal is
 * the answer.
 */
public final class CurrencyClaimBilling implements ClaimBilling {
    private final Supplier<CurrencyService> currency;

    public CurrencyClaimBilling(Supplier<CurrencyService> currency) {
        this.currency = currency;
    }

    @Override
    public CompletableFuture<Outcome> charge(UUID player, UUID operationId, long amount, String reference) {
        return change(player, operationId, -amount, CurrencyReason.CLAIM_PURCHASE, reference);
    }

    @Override
    public CompletableFuture<Outcome> refund(UUID player, UUID operationId, long amount, String reference) {
        return change(player, operationId, amount, CurrencyReason.CLAIM_REFUND, reference);
    }

    private CompletableFuture<Outcome> change(UUID player, UUID operationId, long delta, CurrencyReason reason,
            String reference) {
        CurrencyService service = currency.get();
        if (service == null || !service.ready()) {
            return CompletableFuture.completedFuture(Outcome.FAILED);
        }
        return service.change(operationId, player, delta, reason, reference).thenApply(result -> {
            if (!result.ok()) {
                // The wallet refuses an overdraft with a failure, which is the only insufficient-funds answer the
                // currency layer gives; every other failure is treated the same way, and the claim is refused.
                return Outcome.INSUFFICIENT_FUNDS;
            }
            return Outcome.CHARGED;
        });
    }
}
