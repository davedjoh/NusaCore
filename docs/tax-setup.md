# Tax setup

NusaCore collects two kinds of tax today: **asset tax** on a claim, and **clan tax** on a guild. Company tax
(mines, shops) is deferred by GQ-062. Transport is settled, but as a horse revival fee rather than an invoice (GQ-072), so it lives in [`revival-setup.md`](revival-setup.md) and not here.

Every number comes from `config/nusacore-tax.json`. Nothing has a default, and if the file is missing or incomplete the
server still starts and simply bills nothing.

## The config file

```json
{
  "assetTaxCorePrice": 1000,
  "assetTaxBeltPrice": 200,
  "assetTaxFrontierPrice": 5000,
  "assetTaxFrontierKm": 3,
  "clanTaxPrice": 300
}
```

These are the values this server agreed to in GQ-075. They are still not defaults: a server that omits the file bills
nothing, and the numbers below are a starting point for tuning, not a rule the code enforces.

| Key | Meaning |
|---|---|
| `assetTaxCorePrice` | The price of a claim inside 100 m of the lobby. The most expensive ring. |
| `assetTaxBeltPrice` | The price across the cheap belt, and the floor of the whole curve. |
| `assetTaxFrontierPrice` | The capped price beyond the frontier. This is the penalty ring. |
| `assetTaxFrontierKm` | Where the belt ends: `2` or `3`. This server chose `3`. |
| `clanTaxPrice` | The flat amount a clan owner owes each cycle. |

All five are required together. A server that sets the core price but not the belt price would otherwise bill one ring
and silently skip the rest, so an incomplete file disables the whole policy and the startup log names the missing key.

## The ring

One block is one metre. Distance is measured horizontally from the lobby/maincity anchor — the Overworld shared spawn,
which is the point `/lobby` teleports to and `/setlobby` moves. Vertical position is ignored.

```
0 - 100 m          corePrice          the centre, most expensive
100 m - 1 km       core -> belt       linear descent
1 km - frontier    beltPrice          the cheap residential belt
frontier + 1 km    belt -> frontier   the penalty ramps up
beyond that        frontierPrice      capped
```

With the example above and `assetTaxFrontierKm = 3`:

| Distance | Price |
|---|---|
| 0-100 m | 1000 |
| 500 m | ~600 |
| 1 km | 200 |
| 1 km - 3 km | 200 |
| 3.5 km | ~2600 |
| 4 km and beyond | 5000 |

The belt is three kilometres wide, so the residential area a player actually lives in is large; the penalty only starts
at the frontier and is fully capped one kilometre later.

The shape is deliberate (GQ-065, GQ-068). Cheap land far out means a long walk to the trading centre, which is the
pacing the server wants; the frontier then stops the map spreading without limit. The one-kilometre ramp after the
frontier is a chosen detail rather than a settled decision — it exists so there is no step a player can stand on.

## The cycle

GQ-051 fixes the cycle at 30 days and GQ-059 fixes grace at three days. Neither is configurable.

- The cycle is anchored to the object's creation, not a calendar date (GQ-058). A claim made on the 5th is due on the
  5th of the next month, then the month after that.
- An invoice is issued when the cycle elapses, with its due date at that same instant. A server that was stopped for a
  month comes back and issues an invoice that is already late, which is what GQ-046 wants: tax runs while the owner is
  offline.
- Three days of grace follow the due date. During grace the claim still works and the invoice shows as past due.
- After grace, an unpaid **asset** invoice suspends its claim. A **clan** invoice never suspends anything (GQ-053); the
  principal simply accumulates.

Invoices are issued by an hourly sweep, and also once at server start. The request is idempotent per
`(kind, object, cycle)`, so a restart loop issues nothing new and a long-running server still issues cycle 2, cycle 3,
and so on. The same sweep attempts autodebit and then republishes suspension, which is what notices a claim whose grace
expired with no request behind it. The sweep runs on the storage worker thread; the tick only counts and submits, so no
disk access happens in a tick. `/tax issue` runs the issuance half on demand.

## What suspension does

GQ-047: a suspended claim stops accepting interaction — building, breaking, containers, and interactive blocks — for
everyone without `nusacore.admin.bypass`, **including the owner and anyone trusted**. Walking through is not blocked;
this class is never asked about movement.

Full settlement of the arrears restores the claim automatically (GQ-048). A partial payment does not (GQ-059).

GQ-050 also asks for the transition to be visible. `/claim info` therefore adds a second line when the standing claim
is suspended, and the stick inspection says "suspended" instead of "yours" or "another player's". The menu and the
sidebar do not show it yet: both carry a fixed payload layout, so adding a field would force a protocol version bump
and a new channel. That is a client-side follow-up, not a missing server rule.

## Release and arrears

`/unclaim` and the menu's release action are refused while the claim still has unpaid asset invoices, naming the amount
and pointing at `/tax`. Invoices are keyed by the chunk, not by the payer, so releasing a claim with arrears would leave
the debt attached to that chunk and suspend the next player who claims it. Paying first is the only order that does not
move the debt onto someone else.

The guard uses the committed tax view. If tax storage is not loaded or has failed, it cannot answer, and release is
allowed: claim management must not freeze because the economy database is down. The invoice rows are not deleted by a
release, so the debt is not forgiven; it stays on the chunk, and a later claim there is suspended again once tax
storage returns. That residual is deliberate and is listed under "Not implemented" until a decision covers release
during a tax outage.

## Which claims are billed

- Only player-owned claims. An administrator claim has no player payer, and GQ-043 makes the owner pay.
- **Every dimension.** The distance ring prices the walk from the lobby, which exists only in the Overworld, so a
  Nether or End claim is billed at the **belt floor** (`assetTaxBeltPrice`). Charging nothing would make those
  dimensions a tax-free loophole; charging the core or frontier price would invent a walk that does not exist. The belt
  is the cheapest configured ring, so this needs no new key and no invented number. GQ-065 leaves cross-dimension
  billing open, so this is a chosen default, not a settled decision; a different rule needs an owner decision, and if
  it prices those dimensions separately it needs a new key with no default.

The same chunk coordinates in two dimensions are two claims and two invoices, because the dimension is part of the
claim key.

## Payment

Manual payment is the default. `/tax pay <number> <amount>` pays towards the invoice at that position in `/tax list`;
an overpayment settles the invoice rather than failing.

Autodebit is a separate opt-in per payer and per kind (`/tax autodebit asset on`). Once enabled it is attempted at due
time even when the payer is offline, provided the server is running and the wallet covers it. Insufficient funds leave
the invoice unpaid; no balance ever goes negative (GQ-045, GQ-049).

Paid tax leaves circulation entirely — it is a sink, not a transfer (GQ-052). The ledger records the payer, the
invoice, the amount, the time, and the reason (`TAX_CLAIM` or `TAX_GUILD`).

## Permission nodes

| Node | What it allows |
|---|---|
| `nusacore.tax.view` | `/tax`, `/tax list` |
| `nusacore.tax.pay` | `/tax pay`, `/tax autodebit` |
| `nusacore.tax.admin` | `/tax issue` |

All are default-deny like every NusaCore node.

## Commands

```
/tax                          your invoices and what you owe
/tax list                     same, explicit
/tax pay <number> <amount>    pay towards the invoice at that list position
/tax autodebit <asset|clan> <on|off>
/tax issue                    administrator: issue everything that has come due
```

The invoice number is its position in `/tax list`, and it is what completion suggests — a UUID is not something a
player can read off a chat line and type back.

## Not implemented

- Company tax (GQ-062, deferred).
- Transport tax as an invoice: GQ-072 settles it as a horse revival fee instead, in [`revival-setup.md`](revival-setup.md).
- Distance metric alternatives, a per-dimension price, and `/setlobby` relocation behaviour.
- Reclaim of a chunk whose earlier owner left debt: release is now refused while arrears remain, but a chunk can still
  carry old invoices into a new claim. Deciding who pays those, and what happens when tax storage is down during a
  release, is open.
- Guild disband with arrears, and the admin audit path for a wrong payment. These are listed as open in
  `docs/tax-invoice.md`.
