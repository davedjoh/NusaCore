# Tax setup

NusaCore collects two kinds of tax today: **asset tax** on a claim, and **clan tax** on a guild. Company tax
(mines, shops) is deferred by GQ-062. Transport is settled, but as a one-time licence rather than an invoice (GQ-071), so it lives in [`transport-setup.md`](transport-setup.md) and not here.

Every number comes from `config/nusacore-tax.json`. Nothing has a default, and if the file is missing or incomplete the
server still starts and simply bills nothing.

## The config file

```json
{
  "assetTaxCorePrice": 1000,
  "assetTaxBeltPrice": 200,
  "assetTaxFrontierPrice": 5000,
  "assetTaxFrontierKm": 2,
  "clanTaxPrice": 300
}
```

| Key | Meaning |
|---|---|
| `assetTaxCorePrice` | The price of a claim inside 100 m of the lobby. The most expensive ring. |
| `assetTaxBeltPrice` | The price across the cheap belt, and the floor of the whole curve. |
| `assetTaxFrontierPrice` | The capped price beyond the frontier. This is the penalty ring. |
| `assetTaxFrontierKm` | Where the belt ends: `2` or `3`. |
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

With the example above and `assetTaxFrontierKm = 2`:

| Distance | Price |
|---|---|
| 0-100 m | 1000 |
| 500 m | ~600 |
| 1 km | 200 |
| 1 km - 2 km | 200 |
| 2.5 km | ~2600 |
| 3 km and beyond | 5000 |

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

## Which claims are billed

- Only player-owned claims. An administrator claim has no player payer, and GQ-043 makes the owner pay.
- Only Overworld claims. Distance from the lobby is meaningless in the Nether and the End, where one block is eight or
  one, so those dimensions are exempt until a decision says otherwise. This is a chosen default, not a settled
  decision, and is recorded in the decision log.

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
- Transport tax as an invoice: GQ-071 settles it as a one-time licence instead, in [`transport-setup.md`](transport-setup.md).
- Distance metric alternatives, cross-dimension billing, and `/setlobby` relocation behaviour.
- Reclaim with outstanding debt, guild disband with arrears, and the admin audit path for a wrong payment. These are
  listed as open in `docs/tax-invoice.md`.
