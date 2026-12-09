# Claim setup

A claim is a full-height rectangle of blocks in one dimension: two corners, any shape from 1x1 up to 257x257. It is not
tied to a vanilla chunk, so a player who wants a 10x20 plot gets a 10x20 plot.

## The config file

`config/nusacore-claim.json`, read once at server start:

```json
{
  "freeBlocks": 256,
  "pricePerBlock": 5
}
```

| Key | Meaning |
|---|---|
| `freeBlocks` | the area one player may claim without paying, in blocks, shared across every claim and every dimension |
| `pricePerBlock` | Scrip charged for each block above that allowance |

Neither value has a default. A missing or incomplete file **disables claiming** and the startup log says which file and
which key. That direction is the opposite of the revival fee's on purpose: falling back to free would hand out unlimited
land for nothing, while falling back to free revival only saves a player some Scrip.

## The arithmetic

The allowance is one budget, not one free claim:

```
freeRemaining = max(0, freeBlocks - areaAlreadyOwned)
chargeable    = max(0, newClaimArea - freeRemaining)
price         = chargeable * pricePerBlock
```

With `freeBlocks = 256` and `pricePerBlock = 5`:

| Already owned | New claim | Chargeable | Price |
|---:|---:|---:|---:|
| 0 | 256 (16x16) | 0 | 0 Scrip |
| 0 | 100 (10x10) | 0 | 0 Scrip |
| 200 | 100 | 44 | 220 Scrip |
| 256 | 256 | 256 | 1280 Scrip |
| 0 | 1024 (32x32) | 768 | 3840 Scrip |

There is no ceiling: a player may pay for as much land as they want. The allowance is summed across dimensions, so a
claim in the Nether spends the same budget as one in the Overworld.

## Charging

The charge happens **before** the claim row is written, inside the per-player create reservation. If the row then fails
to write, the charge is refunded, so a failed claim never costs Scrip. The ledger operation ids are derived from the
player and the claim key, so a retried request is answered from the ledger instead of moving money twice.

A wallet that cannot cover the price refuses the claim and writes nothing, naming the price. Administrator claims
(`/claim admin`) are exempt: no allowance, no charge.

## Commands

```
/claim                          claim the whole vanilla chunk you stand in
/claim area <x1> <z1> <x2> <z2> claim an explicit rectangle, corners in any order
/claim info                     who owns the position, your trust list, and your allowance
/claim border                   toggle the particle outline
/unclaim                        release the claim you stand in
/trust, /untrust                scoped access for another player
```

`/claim area` is the free-form path: the rectangle is full height and each side may span 1 to 256 blocks. Both corners
must be in the dimension the player is standing in, because a claim never crosses dimensions.

## The claim wand

The `/menu` Klaim page is the normal way in: **+ Tambah klaim** hands the player `nusacore:claim_wand`, one per request.
The wand is the two-corner selection that the command line cannot express:

1. Right-click a block: that is corner 1. The corner is stored on the wand, so it survives a relog.
2. Right-click another block: that is corner 2. The rectangle is created, charged, and the wand breaks. Either corner
   may be clicked first; the plot is the min/max of the two clicks, never the order they came in.
3. Shift-right-click at any time: clear the corner. The wand stays in hand.

A refusal (not enough Scrip, the area is taken, a side longer than 256 blocks) keeps the wand and corner 1, so the
player can shrink the plot instead of starting over. The HUD chip above the hotbar shows corner 1, the size the player
is aiming at, and the price before the second click; the chip is a preview from the wand's own snapshot, while the
charge is always recomputed by the service.

The wand is a separate item, not a tagged stick, because a plain stick is already the inspection tool.

## Trust from the menu

`/menu` → Akses → **Tambah pemain** opens the trust form, and **Pilih pemain** fills its name field from a list
instead of the keyboard. The list is everyone online now, then the identities the server has seen most recently, at
most 24; typing narrows it by name or NusaID, and clicking a name writes it into the field. The form's own button still
sends the request, and the server resolves the name exactly as it does for `/trust`, so a picked name has no more
authority than a typed one.

The list is a snapshot taken at startup and after each join, built from NusaID storage. A player who has never joined
this server cannot be picked — there is no name to offer — and the command remains the way to invite someone by name.

## Migration from the chunk model

The database migrates itself on first start. Schema version 1 stored a chunk per claim; version 2 renames those columns
to `min_x`/`min_z`, adds `max_x`/`max_z`, and rewrites every row as the exact 16x16 rectangle of its chunk. An existing
claim therefore keeps its land, its owner, and its trust list, and starts spending 256 blocks of the owner's allowance.

The migration also installs triggers that refuse an out-of-bounds or overlapping rectangle, so the geometry rule is
enforced by the database as well as by the service.

## Asset tax

Tax invoices are still keyed by the chunk containing a claim's minimum corner, so a claim is billed once, as one chunk,
however large it is. A suspended invoice suspends the whole claim: protection checks overlap, not exact bounds. Billing
by area is open work, and it needs a decision rather than a line of code, because a 100x100 claim paying the same as a
16x16 one is a design choice this slice did not make.

## Permissions

| Node | What it allows |
|---|---|
| `nusacore.claim.create` | `/claim`, `/claim area`, `/claim info`, `/claim border` |
| `nusacore.claim.unclaim` | `/unclaim` |
| `nusacore.claim.trust` | `/trust`, `/untrust` |
| `nusacore.claim.admin` | `/claim admin`, `/claim admin remove` |
| `nusacore.admin.bypass` | skips claim protection |

All are default-deny.

## Not implemented

- A wand that draws a live block outline in the world. The chip shows the numbers; the outline is a later client
  feature.
- Tax billed by area rather than by chunk.
- A claim size limit per role.
