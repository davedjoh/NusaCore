package com.dave.nusacore.core.shop;

import com.dave.nusacore.core.message.Messages;
import com.dave.nusacore.core.storage.StorageFailure;
import com.dave.nusacore.core.storage.StorageResult;

import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Set;

/**
 * The shop rules over a durable repository, with a committed in-memory price view.
 *
 * <p>Reads never touch storage: a sale's quote comes from the loaded penalties plus the current clock, so opening the
 * shop costs nothing. A write is applied by the repository and the resulting penalty replaces the entry, so a reader
 * on the game thread sees either the state before a sale or the state after it.
 *
 * <p>Readiness follows the same rule as claims, guilds, tax, and quests: before the initial load finishes, and
 * whenever storage could not be opened, every read reports unavailable and every sale is refused. A shop that guessed
 * a price while storage was down would be paying Scrip it could not record.
 */
public final class ShopService {
    private final ShopRepository repository;
    private final BulkPricing bulkPricing;
    private volatile ShopCatalog catalog;
    private final Clock clock;
    private final Set<CompletableFuture<?>> accepted = ConcurrentHashMap.newKeySet();
    private final Set<CompletableFuture<ShopResult>> sales = ConcurrentHashMap.newKeySet();
    private final Object stateLock = new Object();
    private volatile Map<ShopRepository.PriceKey, ShopRepository.PriceState> prices = Map.of();
    private volatile boolean ready;
    private volatile boolean unavailable;
    private boolean closed;

    /** A service with no configuration, which buys nothing and says so. */
    public ShopService(ShopRepository repository, Clock clock) {
        this(repository, null, clock);
    }

    public ShopService(ShopRepository repository, ShopConfig.Configured configured, Clock clock) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.bulkPricing = configured == null ? null : configured.pricing();
        this.catalog = configured == null ? null : configured.catalog();
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /** Loads every stored penalty. Completes after the view is usable. */
    public CompletableFuture<StorageResult<ShopRepository.ShopSnapshot>> load() {
        CompletableFuture<StorageResult<ShopRepository.ShopSnapshot>> future = new CompletableFuture<>();
        CompletableFuture<StorageResult<ShopRepository.ShopSnapshot>> repositoryLoad;
        synchronized (stateLock) {
            if (closed) {
                future.complete(StorageResult.failure(StorageFailure.CLOSED, "shop service is closed"));
                return future;
            }
            if (unavailable) {
                future.complete(StorageResult.failure(StorageFailure.NOT_READY, "shop storage is unavailable"));
                return future;
            }
            accepted.add(future);
            try {
                repositoryLoad = repository.loadAll();
            } catch (RuntimeException failure) {
                accepted.remove(future);
                markUnavailable();
                future.complete(StorageResult.failure(StorageFailure.FAILURE, failure.toString()));
                return future;
            }
        }
        try {
            repositoryLoad.whenComplete((result, failure) -> {
                synchronized (stateLock) {
                    if (closed || !accepted.remove(future)) return;
                    if (failure != null) {
                        markUnavailable();
                        future.complete(StorageResult.failure(StorageFailure.FAILURE, failure.toString()));
                        return;
                    }
                    if (!result.ok()) {
                        markUnavailable();
                        future.complete(result);
                        return;
                    }
                    if (!result.valueOrNull().complete()) {
                        markUnavailable();
                        future.complete(StorageResult.failure(StorageFailure.CORRUPT_ROW,
                                "shop snapshot contains unreadable rows"));
                        return;
                    }
                    prices = result.valueOrNull().prices();
                    unavailable = false;
                    ready = true;
                    future.complete(result);
                }
            });
        } catch (RuntimeException failure) {
            synchronized (stateLock) {
                accepted.remove(future);
                markUnavailable();
            }
            future.complete(StorageResult.failure(StorageFailure.FAILURE, failure.toString()));
        }
        return future;
    }

    /** True when the price view is loaded and a sale may be written. */
    public boolean ready() {
        return ready && !unavailable && !closed;
    }

    /** True when storage failed for this session. */
    public boolean unavailable() {
        return unavailable;
    }

    /** True when a shop is configured, which is separate from being ready. */
    public boolean configured() {
        return catalog != null;
    }

    public Optional<ShopCatalog> catalog() {
        return Optional.ofNullable(catalog);
    }

    public Optional<BulkPricing> pricing() {
        return Optional.ofNullable(bulkPricing);
    }

    /** Publish on the server thread, only after the catalog file has been replaced. Penalties stay intact. */
    public void publishCatalog(ShopCatalog committed) {
        if (!configured()) throw new IllegalStateException("The shop has no initial configuration");
        catalog = Objects.requireNonNull(committed, "committed");
    }

    /** The instant this service considers current. Commands use it so they share one clock with the repository. */
    public Instant now() {
        return clock.instant();
    }

    /** The seller's penalty for one item right now, after recovery has been applied. */
    public int penaltyOf(UUID playerId, String itemId, Instant at) {
        BulkPricing pricing = pricing().orElse(null);
        if (pricing == null) return 0;
        ShopRepository.PriceState state = prices.get(new ShopRepository.PriceKey(playerId, itemId));
        if (state == null) return 0;
        return ShopPricing.penaltyAt(state.penaltyPercent(), state.raisedAt(), at, pricing);
    }

    /** What a sale would pay, without writing anything. */
    public Optional<SaleQuote> quote(UUID playerId, String itemId, int count, Instant at) {
        return quote(catalog, playerId, itemId, count, at);
    }

    public Optional<SaleQuote> quote(ShopCatalog basis, UUID playerId, String itemId, int count, Instant at) {
        if (basis == null || bulkPricing == null) return Optional.empty();
        return ShopPricing.quote(basis, bulkPricing, itemId, count, penaltyOf(playerId, itemId, at));
    }

    /**
     * Records a sale the caller has already taken the items for.
     *
     * <p>The caller removes the items, then calls this, then returns them when the answer is a failure. The order
     * matters: paying before taking the items would let a crash duplicate a payout, while taking them first can only
     * ever cost the seller a stack that is given back.
     */
    public CompletableFuture<ShopResult> sell(UUID playerId, String itemId, int count) {
        return sell(catalog, playerId, itemId, count, now());
    }

    /** A batch already accepted by the server keeps its catalog while individual lines commit. */
    public CompletableFuture<ShopResult> sell(ShopCatalog basis, UUID playerId, String itemId, int count, Instant at) {
        if (basis == null || bulkPricing == null) {
            return CompletableFuture.completedFuture(ShopResult.failure(Messages.SHOP_NOT_CONFIGURED));
        }
        synchronized (stateLock) {
            if (closed || !ready || unavailable) {
                return CompletableFuture.completedFuture(ShopResult.failure(unavailable
                        ? Messages.SHOP_STORAGE_UNAVAILABLE : Messages.SHOP_STORAGE_LOADING));
            }
        }
        if (count < 1) {
            return CompletableFuture.completedFuture(ShopResult.failure(Messages.SHOP_NOTHING_TO_SELL, itemId));
        }
        if (count > BulkPricing.MAX_UNITS) {
            return CompletableFuture.completedFuture(ShopResult.failure(Messages.SHOP_LIMIT, BulkPricing.MAX_UNITS));
        }
        Optional<SaleQuote> quoted = quote(basis, playerId, itemId, count, at);
        if (quoted.isEmpty()) {
            return CompletableFuture.completedFuture(ShopResult.failure(Messages.SHOP_ITEM_NOT_BUYABLE, itemId));
        }
        SaleQuote quote = quoted.get();
        if (quote.total() < 1) {
            // The sale rounds to nothing: taking the items would be taking them for free.
            return CompletableFuture.completedFuture(ShopResult.failure(Messages.SHOP_TOO_SMALL));
        }
        ShopRepository.SaleRecord sale = new ShopRepository.SaleRecord(UUID.randomUUID(), playerId, itemId, count,
                quote.total(), quote.penaltyBefore(), quote.penaltyAfter(), at);

        CompletableFuture<ShopResult> future = new CompletableFuture<>();
        CompletableFuture<StorageResult<ShopRepository.SaleOutcome>> written;
        synchronized (stateLock) {
            if (closed || !ready || unavailable) {
                return CompletableFuture.completedFuture(ShopResult.failure(Messages.SHOP_STORAGE_UNAVAILABLE));
            }
            sales.add(future);
            try {
                written = repository.applySale(sale);
            } catch (RuntimeException failure) {
                sales.remove(future);
                future.complete(ShopResult.unknown(Messages.SHOP_SALE_UNKNOWN));
                return future;
            }
        }
        try {
            written.whenComplete((result, failure) -> {
                synchronized (stateLock) {
                    if (!sales.remove(future)) return;
                    if (failure != null) {
                        future.complete(ShopResult.unknown(Messages.SHOP_SALE_UNKNOWN));
                        return;
                    }
                    if (!result.ok()) {
                        future.complete(ShopResult.failure(Messages.SHOP_STORAGE_ERROR));
                        return;
                    }
                    ShopRepository.SaleOutcome outcome = result.valueOrNull();
                    if (outcome.applied()) {
                        Map<ShopRepository.PriceKey, ShopRepository.PriceState> next = new HashMap<>(prices);
                        next.put(new ShopRepository.PriceKey(playerId, itemId),
                                new ShopRepository.PriceState(quote.penaltyAfter(), at));
                        prices = Map.copyOf(next);
                    }
                    future.complete(ShopResult.success(Messages.SHOP_SOLD, itemId, count, quote.total(),
                            outcome.balanceAfter()));
                }
            });
        } catch (RuntimeException failure) {
            synchronized (stateLock) {
                sales.remove(future);
            }
            future.complete(ShopResult.unknown(Messages.SHOP_SALE_UNKNOWN));
        }
        return future;
    }

    /** Marks the module unusable for this session, which is what a failed load means. */
    public void markUnavailable() {
        unavailable = true;
        ready = false;
        prices = Map.of();
        for (CompletableFuture<ShopResult> sale : sales) {
            sale.complete(ShopResult.failure(Messages.SHOP_STORAGE_UNAVAILABLE));
        }
        sales.clear();
        for (CompletableFuture<?> load : accepted) {
            completeClosed(load, "shop storage became unavailable");
        }
        accepted.clear();
    }

    public void close() {
        synchronized (stateLock) {
            if (closed) return;
            closed = true;
            ready = false;
            unavailable = true;
            prices = Map.of();
            // A sale in flight may already have committed, so its answer is "unknown" rather than "refunded".
            for (CompletableFuture<ShopResult> sale : sales) {
                sale.complete(ShopResult.unknown(Messages.SHOP_SALE_UNKNOWN));
            }
            sales.clear();
            for (CompletableFuture<?> load : accepted) {
                completeClosed(load, "shop storage closed");
            }
            accepted.clear();
        }
    }

    private static void completeClosed(CompletableFuture<?> future, String detail) {
        @SuppressWarnings("unchecked")
        CompletableFuture<Object> target = (CompletableFuture<Object>) future;
        target.complete(StorageResult.failure(StorageFailure.CLOSED, detail));
    }
}
