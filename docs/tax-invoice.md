# Tax and invoice phase 2 — draft implementation brief

**Status:** Draft for design and readiness review, 2026-11-10. This document does not authorize tax collection, automatic debits, claim suspension, guild debt creation, or production behavior. No unresolved values below are defaults; they must be explicitly configured only after the relevant decisions are approved.

**Decision source:** [`guild-quest-planning.md`](guild-quest-planning.md), approved baseline GQ-056 and the settled GQ-042–059 decisions. This brief extracts those decisions, records unresolved gates, and proposes a bounded implementation seam. It does not add gameplay policy.

**Amended 2026-11-23 by GQ-060–067.** The tax scope is now exactly asset, company, clan, and transport (GQ-061). Auction carries no fee at all (GQ-060). Company tax is deferred (GQ-062). Clan tax is owner-only (GQ-063). Asset tax is anchored to the lobby/maincity coordinate that `/lobby` uses and `/setlobby` moves, with the 100 m / 200 m / 1000 m bands named (GQ-065) — **the direction of the curve is still undecided**, so no formula may be implemented from this brief yet. Transport tax is a fixed amount with an undecided mechanism (GQ-066). Gate 1 below is therefore partially answered and gate 2 is unchanged; the rest of the gates still stand.

## Settled decisions (GQ-042–059)

- **Scope and payer (GQ-042–043):** recurring claim and guild tax belong to the planned v1 system. Claim owner pays claim invoices from their personal Scrip wallet; guild Owner pays guild invoices from their personal wallet. No shared guild treasury.
- **Claim creation (GQ-044):** one player claim remains free to create and is taxable while owned. The approved claim cap remains one player claim globally.
- **Payment (GQ-045, GQ-049):** default is manual payment; autodebit can be enabled separately for claim and guild. Enabled autodebit is attempted at due time even when the payer is offline, provided the server is running and the wallet has sufficient funds. Payment must not create a negative balance; insufficient funds leave the invoice unpaid.
- **Claim enforcement (GQ-046–048, GQ-050, GQ-059):** tax continues while the payer is offline. A due invoice becomes `past_due`; claim access remains active for three days of grace. After grace expires with any claim-tax arrears, non-admins (including owner/trusted/visitors) cannot build, open containers, or use interactive objects, but may walk through. Only authorized admin can interact. Full settlement of all claim-tax arrears restores ordinary permissions automatically after durable payment; not-yet-due invoices need not be prepaid. Partial payment does not restore the claim or reset grace.
- **Cadence (GQ-051):** 30-day fixed cycle per object, anchored to object creation or its first invoice, not a shared calendar date.
- **Sink (GQ-052):** paid tax is removed from Scrip circulation; there is no treasury/claim/guild wallet. Ledger history must identify payer, invoice, amount, time and sink reason.
- **Guild overdue (GQ-053–055):** guild remains usable when overdue; new principal invoices continue every 30 days, with no interest or late fee. Guild tax debt follows the guild on ownership transfer. Transfer confirmation shows outstanding principal; the new Owner is the payer going forward, and the old Owner's wallet is not automatically charged.
- **Distance tariff (GQ-057, claim tax only):** claim tax follows distance from world spawn, with a server-configured tariff and maximum cap. Initial creation of the one player claim remains free under GQ-044. This establishes direction only; it does not decide a distance formula or any paid land purchase.
- **First due date (GQ-058):** creation date anchors the cycle and the first claim/guild tax invoice is due after one full 30-day period. This does not include or replace the guild's separate upfront creation price. Estimate visibility or early payment may be designed once the feature exists; prices/rates are not final.
- **Grace period (GQ-059):** claim and guild invoices have three days of grace after due. For a new claim, due is day 30 and grace ends day 33. Partial payment does not restart grace. A claim is suspended only if arrears remain after grace; guilds remain usable while overdue under GQ-053.

## Gates before implementation

These are unresolved decisions, not implementation defaults:

1. Claim tariff rate and maximum cap values, distance metric/formula, cross-dimension handling, and what happens when `/setworldspawn` changes. Guild tax amount and any GQ-041 guild-tree modifier contract/caps also remain open. The current default bills a Nether or End claim at the belt floor; see [`tax-setup.md`](tax-setup.md).
2. First invoice issuance/presentation around the settled due date at day 30 remains to be specified. Initial player claim creation remains free; paid land purchase is not decided.
3. Precise state transition instant, partial-payment allocation order, overdue invoice ordering, and whether additional claim invoices accrue while suspended.
4. Meaning of offline/server downtime and object migration/activation: how existing claims/guilds receive an anchor, whether elapsed wall-clock time while stopped advances due/grace/suspension, and how clock rollback/forward is handled remain open. Reclaim behavior is also unresolved.
5. Autodebit retry schedule after insufficient funds, manual/autodebit race behavior, and deterministic ordering when claim and guild invoices draw from one wallet at once.
6. Unclaim with outstanding claim debt is refused while the committed tax view reports arrears, naming the amount and `/tax` (owner decision, 2026-11-23; implemented in `tax-setup.md`). Reclaim of a chunk that already carries inherited debt, and release while tax storage cannot answer, remain open.
7. Guild disband with outstanding tax debt and invoice history, debt cap, and any transfer-time autodebit setting behavior.
8. Administrator claims: taxable/exempt status and payer (no player payer is implied for admin-owned claims).
9. Migration policy for already existing claims/guilds and how their initial tax-cycle anchor is assigned.
10. Exact admin permission node for suspended-claim interaction/bypass, payment/inspection command or menu surface, and audit/refund process for an erroneous payment.

The blueprint's distance-from-`/setworldspawn` direction is now aligned with GQ-057 for claim tax, but it must not be used as an implementation formula until metric/rate/cap and world-spawn-change behavior are decided. It does not establish paid land purchase. Claim suspension applies to interaction only per GQ-047; movement/entry is not denied. This is not an authorization to restrict automation or world effects, which remain open.

## Proposed minimal architecture (not approved implementation detail)

### Domain/API seam

Keep tax logic in core domain services and persistence behind `core/storage`. A minimal candidate boundary:

- `TaxableObjectRef`: explicit kind (`CLAIM` or `GUILD`) plus stable object identifier, owner/payer identity, creation/cycle anchor, and state revision. No guild entity is assumed to exist today; a guild adapter is blocked on a future Guild core API.
- `TaxPolicy`: injected/configured amount, cycle length (settled 30 days), grace duration (settled three days), and bounded optional modifier policy. Rate/formula gates must be explicitly decided; no implementation defaults are implied.
- `TaxInvoice`: durable invoice ID, object reference, payer UUID snapshot, principal, issued/due/grace timestamps, paid amount, status, and idempotent operation identifiers. Represent arrears and payment history without deriving invoices from volatile tick counts.
- `TaxService`: cache-only query/read model; commands/UI request issue/preview/payment/autodebit changes through service methods. `pay(invoiceId, operationId, amount)` must validate payer, invoice state and amount and return a typed result. `issueDue(now)` and overdue transition work run in bounded scheduled batches, never JDBC on server tick.
- A claim protection projection exposes persisted suspended state to claim checks. It is refreshed only after the financial state transition commits; missing/unready projection fails closed for interactions that depend on tax state, without converting a storage miss into an unclaimed result.

These names and signatures are a proposal to make dependencies explicit, not a final domain contract.

### Transaction boundary across separate SQLite databases

Claim storage (`nusacore-claims.db`) and currency storage (`nusacore-currency.db`) are distinct databases/workers. Do not promise a single atomic transaction across those files or their separate WAL connections.

Safer proposed boundary: store invoices, invoice payments and the wallet transaction/sink row together in the **currency DB**, and atomically debit wallet + reduce invoice due + append payment ledger there. Only after that commit, publish a claim suspended/active projection to claim protection. On restart, rebuild the projection from durable tax/claim state before allowing affected interactions; on projection failure, fail closed. This leaves a crash window between financial commit and projection update, so the projection must be reconstructible and stale state must not grant access. The exact authoritative home for claim suspension and how to make restart reconciliation safe require design review before implementation. Guild debt similarly requires a stable guild identifier and a durable adapter after Guild core exists.

Each settlement attempt has its own operation ID; exact retry of that attempt reuses the ID and semantic payload. Distinct legitimate attempts may have distinct IDs. The future invoice transaction must atomically check outstanding amount and apply payment with the wallet change so concurrent/manual/autodebit full-pay attempts cannot pay the same invoice twice. Currency idempotency now ignores retry timestamp differences and retains the first audit time, but invoice-level atomicity remains a future design requirement.

### Threading, lifecycle and migrations

- Load invoice/payer/suspension projections asynchronously at server start. Publish ready state only after required claim, currency and (later) guild dependencies are loaded and reconciled. Before readiness or on failure, do not issue, debit, or permit interactions based on a guessed empty state.
- Tick/scheduler work only checks due work from bounded in-memory state and submits storage work to workers; no disk I/O on the server thread. Reconcile due invoices at startup and during runtime with deterministic ordering.
- Closing a server session must invalidate services/caches and fence queued activation/payment completion. Storage shutdown currently cancels queued/pending operations as `CLOSED` and can interrupt a running operation with uncertain outcome; do not call this a full drain. Retry only using a durable stable operation identity.
- Tax schema changes need an explicit versioned migration. `CurrencySchema` currently has schema v1 and returns early for existing v1 databases; fresh-schema integer `typeof` checks do not retroactively constrain an existing v1 file. A safe v1-to-v2 migration/rebuild and rollback/reopen test is a prerequisite if adding invoice/payment tables or enforcing those constraints on existing installations.

## Concrete currency readiness blockers (source inspection and isolated probe)

These findings were reproduced and corrected for the currency phase as described in [`currency-ledger.md`](currency-ledger.md). They are not evidence that the entire currency foundation was unusable or that data loss occurred. Schema migration and shutdown limitations remain:

1. **Existing schema-v1 migration gap.** `CurrencySchema` has explicit integer checks in its v1 creation statements, but `apply()` returns immediately if `user_version == CURRENT_VERSION`. Existing v1 DBs do not receive those checks. A versioned migration strategy and compatibility verification are needed before depending on them for invoice financial integrity.
2. **Shutdown is not a full repository drain.** `SqliteCurrencyRepository.close()` uses `shutdownNow`, responds `CLOSED` to pending/queued futures, and may interrupt active work with outcome unknown. Service futures are now fenced/closed; tax payment recovery still needs stable operation identity and reconciliation after restart.

## Scenario verification plan (future acceptance, not run here)

### Claim invoices

- Fresh claim with configured parameters: verify creation remains free; cycle anchors on creation, first invoice is due after 30 days, and three-day grace ends on day 33; amount and due timestamp persist after restart.
- At due: invoice becomes `past_due`; claim remains interactive for three days. At grace end with arrears: owner, trusted player and visitor cannot build/open/use; all can still walk through; authorized admin interaction works and unauthorized/operator-only access does not bypass the explicit node.
- Full arrears payment: wallet debit, invoice payment ledger and recovery become consistent; permissions return only after durable settlement. Partial payment reduces outstanding amount but does not recover. Not-yet-due invoice is not required for recovery.
- Manual/autodebit race for one invoice: one debit only, same receipt for exact retry. Insufficient funds leaves balance nonnegative and invoice unpaid. Exercise owner online and offline while server remains online.
- Reclaim of a chunk with inherited debt, admin claim, server-stop crossing due/grace, clock correction, migration from existing claims, and automation/world effects must remain blocked tests until their gates are decided; do not encode guessed expected outcomes.

### Guild invoices (after Guild core exists)

- Owner-paid invoice debits the active Owner's personal wallet; member wallet and guild treasury are untouched. Overdue guild remains usable; new principal invoice follows approved 30-day cycle with no interest/late fee.
- Ownership transfer displays debt before confirmation, keeps invoice history attached to the stable guild ID, and charges only the new Owner for future payments. Guild disband, owner transfer race, invoice ordering and debt limits remain gated until specified.

### Cross-cutting

- Restart/reconcile after crash between currency transaction commit and claim-projection update; no accidental access grant and no duplicate debit.
- Concurrent claims and guild invoices on one payer wallet, stable ordering, duplicate scheduler invocation, service close with queued load/payment activation, storage unavailable, corrupt snapshot, and schema migration/reopen.
- Verify worker-thread SQL, bounded tick scheduling, default-deny permissions, message keys, and actual two-account dedicated-server behavior. Unit/schema tests alone do not establish live acceptance.

## Current phase status

Tax invoices, tax payment, autodebit, tax suspension and claim tax projection are **not implemented**. This brief is draft-only and intentionally leaves gameplay parameters unresolved. Phase implementation requires explicit approval of the gates, a reviewed cross-database recovery design, and closure of the currency retry/readiness/migration prerequisites above.
