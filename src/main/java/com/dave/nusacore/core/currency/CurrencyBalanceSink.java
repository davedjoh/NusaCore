package com.dave.nusacore.core.currency;

import java.util.Objects;
import java.util.UUID;

/**
 * Told about a wallet balance that another economy module committed to the shared database in its own transaction.
 *
 * <p>The shop, quest, tax and guild modules cannot hand their wallet leg to {@link CurrencyService#apply}: the credit or
 * debit has to commit with their own rows, or a retried request could be paid twice. They report the balance their
 * transaction produced instead, after it committed, so the service's cache follows the shared wallet.
 */
@FunctionalInterface
public interface CurrencyBalanceSink {
    /** For a repository opened on its own, where no cache is listening. */
    CurrencyBalanceSink NONE = balance -> { };

    void committed(CommittedBalance balance);

    /**
     * One committed wallet leg.
     *
     * @param playerId whose wallet changed
     * @param balanceAfter the balance that transaction left behind
     * @param ledgerId the id of the {@code currency_transactions} row it wrote; SQLite hands these out in write order,
     *     so it tells two commits apart even when their callbacks arrive in the other order
     */
    record CommittedBalance(UUID playerId, long balanceAfter, long ledgerId) {
        public CommittedBalance {
            Objects.requireNonNull(playerId, "playerId");
            if (balanceAfter < 0) throw new IllegalArgumentException("negative currency balance");
            if (ledgerId <= 0) throw new IllegalArgumentException("a committed balance names its ledger row");
        }
    }
}
