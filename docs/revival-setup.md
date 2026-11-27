# Horse revival fee

Transport is charged at one moment only: bringing a dead horse back.

## Why revival and not a recurring tax

GQ-072 supersedes the one-time licence in GQ-071 after the installed horse mods were inspected. `icys-better-horses`
already owns the entire horse lifecycle — claiming and bonding, owner-only riding, the roster screen, the whistle, the
summon button, and revival — so a second ownership system on top of it was duplication, not a feature. Two mods both
deciding who may mount a horse is how you get a bug nobody can reproduce.

A recurring tax was rejected for a concrete reason: NusaCore would own **no lever to enforce it**. Riding, whistle, and
summon all belong to the other mod, so an unpaid invoice would have no consequence, which makes it a donation rather
than a tax.

Revival is the one transport event that repeats naturally, and the player is already paying for it — that mod charges
ten XP levels and twenty bond. Charging Scrip at the same moment is a sink that needs no billing cycle, no suspension
rule, and no accounting for an animal that no longer exists.

## The config file

```json
{
  "revivalPrice": 150
}
```

`150` is the value this server agreed to in GQ-075; it is not a default.

One key, no default. When the file is absent, incomplete, or unreadable, revival is **free** and the startup log says so.
That direction is deliberate: a missing config must never make a player's horse unrecoverable.

## How the charge happens

`HorseManagementMixin` guards `HorseManagement.revive(ServerPlayer, UUID)` in the horse mod, with two injections:

- **HEAD** refuses the revival when the wallet cannot cover the price, before anything is spawned, and sends the player
  a line naming the cost.
- **RETURN** charges only when that mod's own call reported success, so Scrip is never taken for a revival that failed
  on its own terms — a missing horse, no XP levels, an unsafe landing spot.

Nothing can spend the player's Scrip between the two, because the whole call happens inside one server tick.

The target class is named as a string and every injection uses `require = 0`, in a mixin config marked
`required: false`. If that mod changes shape or is not installed, Mixin logs a warning and NusaCore simply does not
charge — the server starts normally. This is verified: booting without the mod produces

```
WARN  @Mixin target icy.betterhorses.net.HorseManagement was not found nusacore.icys.mixins.json:HorseManagementMixin
INFO  Done (4.424s)!
```

## When the fee is skipped

The revival passes through untouched when any of these is true:

- No price is configured.
- The currency storage is not ready.
- The player holds `nusacore.revival.exempt`.

This is the opposite of the claim rule, and deliberately so. A suspended claim is an inconvenience; a horse that cannot
be revived because a database hiccuped is lost property.

## Ledger

Every charge writes one row with reason `REVIVAL_FEE`, a negative delta, and the horse's UUID as the reference, so a
revival traces back to the animal. The Scrip leaves circulation — it is a sink, the same rule tax follows (GQ-052).

## Permission node

| Node | What it allows |
|---|---|
| `nusacore.revival.exempt` | Revive without paying. For staff testing a horse. |

## Not implemented

- A per-player horse cap. The horse mod enforces none, and counting a player's horses means reading its roster; that is
  its own piece of work rather than a line in this one.
- Any transport charge other than revival.
- Refunding a fee when a revival is later undone.
