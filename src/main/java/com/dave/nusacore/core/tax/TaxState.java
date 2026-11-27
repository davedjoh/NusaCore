package com.dave.nusacore.core.tax;

import com.dave.nusacore.core.claim.ClaimKey;

import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * An immutable snapshot of every invoice and every autodebit setting.
 *
 * <p>The service replaces this wholesale after a durable write, the same way the guild, quest, and claim caches do,
 * so a reader on the game thread always sees a complete state.
 *
 * <p>Suspension is derived here rather than stored. A stored flag would have to be kept in step with the clock, and a
 * server that was stopped for a week would come back with a flag that lied; deriving it from the invoice and the
 * current instant means the answer is always the answer for now.
 */
public final class TaxState {
    private final Map<UUID, TaxInvoice> invoices;
    private final Set<AutodebitKey> autodebit;

    private TaxState(Map<UUID, TaxInvoice> invoices, Set<AutodebitKey> autodebit) {
        this.invoices = Map.copyOf(invoices);
        this.autodebit = Set.copyOf(autodebit);
    }

    /** Nothing issued, nothing enabled. */
    public static TaxState empty() {
        return new TaxState(Map.of(), Set.of());
    }

    /** A state built from persisted rows. */
    public static TaxState of(Collection<TaxInvoice> invoices, Collection<AutodebitKey> autodebit) {
        Map<UUID, TaxInvoice> byId = new HashMap<>();
        for (TaxInvoice invoice : invoices) {
            byId.put(invoice.id(), invoice);
        }
        return new TaxState(byId, new LinkedHashSet<>(autodebit));
    }

    /** Every invoice, in a stable order: due date, then id. */
    public List<TaxInvoice> invoices() {
        return invoices.values().stream()
                .sorted((first, second) -> {
                    int byDue = first.dueAt().compareTo(second.dueAt());
                    return byDue != 0 ? byDue : first.id().compareTo(second.id());
                })
                .toList();
    }

    /** One invoice by id. */
    public Optional<TaxInvoice> invoice(UUID id) {
        return Optional.ofNullable(invoices.get(Objects.requireNonNull(id, "id")));
    }

    /** Every invoice for one payer, oldest first. */
    public List<TaxInvoice> invoicesOf(UUID payer) {
        Objects.requireNonNull(payer, "payer");
        return invoices().stream().filter(invoice -> invoice.payer().equals(payer)).toList();
    }

    /** Every invoice for one object. */
    public List<TaxInvoice> invoicesFor(TaxKind kind, String objectKey) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(objectKey, "objectKey");
        return invoices().stream()
                .filter(invoice -> invoice.kind() == kind && invoice.objectKey().equals(objectKey))
                .toList();
    }

    /** True when an invoice already exists for this object and cycle. */
    public boolean issued(TaxKind kind, String objectKey, int cycle) {
        return invoices().stream().anyMatch(invoice ->
                invoice.kind() == kind && invoice.objectKey().equals(objectKey) && invoice.cycle() == cycle);
    }

    /** True when this payer asked for autodebit on this kind of tax. */
    public boolean autodebit(UUID payer, TaxKind kind) {
        Objects.requireNonNull(payer, "payer");
        Objects.requireNonNull(kind, "kind");
        return autodebit.contains(new AutodebitKey(payer, kind));
    }

    /** Every autodebit setting, for rendering. */
    public Set<AutodebitKey> autodebitSettings() {
        return autodebit;
    }

    /**
     * The claims that are suspended at {@code now}.
     *
     * <p>Only {@link TaxKind#ASSET} can suspend anything (GQ-047); a clan in arrears stays usable (GQ-053). A claim
     * key that cannot be parsed back is skipped rather than throwing, because one corrupt object key must not take the
     * whole protection view down.
     */
    public Set<ClaimKey> suspendedClaimKeys(Instant now) {
        Objects.requireNonNull(now, "now");
        Set<ClaimKey> suspended = new LinkedHashSet<>();
        Map<String, Boolean> byObject = new HashMap<>();
        for (TaxInvoice invoice : invoices.values()) {
            if (invoice.kind() != TaxKind.ASSET) {
                continue;
            }
            boolean overdue = TaxRules.status(invoice, now) == TaxStatus.OVERDUE;
            byObject.merge(invoice.objectKey(), overdue, Boolean::logicalOr);
        }
        byObject.forEach((objectKey, overdue) -> {
            if (!overdue) {
                return;
            }
            ClaimKey key = parseClaimKey(objectKey);
            if (key != null) {
                suspended.add(key);
            }
        });
        return Set.copyOf(suspended);
    }

    /** The total still owed by one payer at {@code now}. */
    public long arrearsOf(UUID payer, Instant now) {
        Objects.requireNonNull(payer, "payer");
        long total = 0;
        for (TaxInvoice invoice : invoices.values()) {
            if (!invoice.payer().equals(payer) || invoice.settled()) {
                continue;
            }
            if (TaxRules.status(invoice, now).arrears()) {
                total = Math.addExact(total, invoice.outstanding());
            }
        }
        return total;
    }

    /** This state with one invoice added or replaced. */
    public TaxState withInvoice(TaxInvoice invoice) {
        Map<UUID, TaxInvoice> next = new HashMap<>(invoices);
        next.put(invoice.id(), invoice);
        return new TaxState(next, autodebit);
    }

    /** This state with every invoice replaced, used after a batch issue. */
    public TaxState withInvoices(Collection<TaxInvoice> added) {
        if (added.isEmpty()) {
            return this;
        }
        Map<UUID, TaxInvoice> next = new HashMap<>(invoices);
        for (TaxInvoice invoice : added) {
            next.put(invoice.id(), invoice);
        }
        return new TaxState(next, autodebit);
    }

    /** This state with one autodebit setting changed. */
    public TaxState withAutodebit(UUID payer, TaxKind kind, boolean enabled) {
        Set<AutodebitKey> next = new LinkedHashSet<>(autodebit);
        AutodebitKey key = new AutodebitKey(payer, kind);
        if (enabled) {
            next.add(key);
        } else {
            next.remove(key);
        }
        return new TaxState(invoices, next);
    }

    /** The key that identifies one payer's autodebit choice for one kind. */
    public record AutodebitKey(UUID payer, TaxKind kind) {
        public AutodebitKey {
            Objects.requireNonNull(payer, "payer");
            Objects.requireNonNull(kind, "kind");
        }
    }

    /** Parses {@code dimension@chunkX,chunkZ} into the rectangle of that chunk, or {@code null} when it is not that shape. */
    static ClaimKey parseClaimKey(String objectKey) {
        if (objectKey == null) {
            return null;
        }
        int at = objectKey.lastIndexOf('@');
        if (at <= 0 || at == objectKey.length() - 1) {
            return null;
        }
        String dimension = objectKey.substring(0, at);
        String coordinates = objectKey.substring(at + 1);
        int comma = coordinates.indexOf(',');
        if (comma <= 0 || comma == coordinates.length() - 1) {
            return null;
        }
        try {
            int chunkX = Integer.parseInt(coordinates.substring(0, comma).trim());
            int chunkZ = Integer.parseInt(coordinates.substring(comma + 1).trim());
            return ClaimKey.fromChunk(dimension, chunkX, chunkZ);
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }
}
