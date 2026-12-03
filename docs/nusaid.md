# NusaID: the server's own player identity

NusaCore gives every player a **NusaID** such as `NUSA-7K3M-QX9B`. It is the server's own name for a player, separate
from the Mojang UUID, and it exists because of one fact about this server's setup:

> `online-mode=false` means a player's UUID is derived from their **username**. Rename the account and the server sees
> a different player: the wallet, the claims and the guild membership are all still there, under a UUID nobody can
> reach any more.

NusaID is the thing that stays. Everything in this document follows from that.

## What it is, and what it is not

| | |
|---|---|
| **Is** | A stable identity, `NUSA-XXXX-XXXX`, that follows a player across a rename |
| **Is** | A translation table between the game's UUID and the server's idea of who a player is |
| **Is not** | A replacement for the UUID in game-facing code. `player.getUUID()` still keys the world, the inventory and the statistics |
| **Is not** | An authentication system. It records who a player *has been on this server*; it does not prove who they are |

The last row matters. With `online-mode=false`, anyone can connect under any username. NusaID lets the real owner
**recover** an identity afterwards; it does not prevent the takeover. Authentication is a separate concern, handled by a
dedicated login mod.

## The four tables

All four live in the economy database (`world/data/nusacore-currency.db`), so nothing needs a second file.

| Table | Holds |
|---|---|
| `player_identity` | One row per NusaID: display name, first seen, last seen, revoked stamp |
| `player_identity_names` | Every name the identity has used, with the first and last time each was seen |
| `player_identity_links` | Every UUID attached to the identity, and when |
| `nusacore_schema` | The module version row (`identity`), shared with the other economy modules |

The shape is deliberate:

- **One active identity per UUID.** A `UNIQUE` index on `player_uuid` is what stops a UUID drifting between two
  identities. It is a plain unique index, not a partial one, because SQLite partial indexes cannot look at another
  table's `revoked_at` column — and a rule enforced only in Java is a rule that gets skipped.
- **A NusaID may gather several UUIDs.** That is the history a rename leaves behind, and it is what an administrator
  reads when someone reports that their claims vanished.
- **Names are lower-cased for lookup.** `BebekDape` and `bebekdape` are the same account name.

## Commands

| Command | Node | What it does |
|---|---|---|
| `/nusaid` | `nusacore.identity.view` | Prints your own id, creating it on first use |
| `/nusaid look <player>` | `nusacore.identity.view` | Resolves an online player's id, and lists how many accounts it has linked |
| `/nusaid relink <player> <nusaid>` | `nusacore.identity.admin` | Moves that player's account to an existing identity |
| `/nusaid revoke <nusaid>` | `nusacore.identity.admin` | Revokes an identity; its links are detached and the history is kept |

`nusacore.identity.admin` is not implied by any other node. It is the power to say "this account belongs to that
identity", which is the same power an attacker wants.

## What a relink does, and does not do

`/nusaid relink` moves **the account link**. It does not move money, claims, guild rows or quest progress, because
every one of those is still keyed by the UUID.

This is the honest limitation of the current slice, and it has a practical consequence:

- A player who renamed and then had their id relinked **keeps the new UUID's wallet and claims**, not the old one.
- Moving the assets across is a separate, deliberate operation that no command performs yet. It has to be, because
  merging two wallets and two claim sets is not reversible.

If what you need is "give me back the old wallet", that is a different request from "attach this account to my id".

## What a revoke does

Revoking stamps `revoked_at` and deletes the identity's links, in one transaction.

The deletes are not an oversight. The schema allows one identity per UUID, so a revoked identity that kept its links
would **block the player from ever registering again** — the opposite of what a revoke is for. Instead:

- The `player_identity` row and all name history stay, so an administrator can still answer "who was this".
- The next connection creates a fresh identity for that UUID.

## When something goes wrong

**"My claims disappeared after I renamed."** With `online-mode=false` this is expected: the rename produced a new
UUID, so the old rows are under the old UUID. `/nusaid look <name>` shows the current identity and how many accounts it
has. Recovering the old assets is not automated.

**"Someone else is using my name."** Revoke the identity the impostor is attached to, then have the real player join so
a fresh identity is created, then relink as needed. Revoking does not delete anything.

**The identity database is empty / the shop works but `/nusaid` says unavailable.** Identity storage opens beside the
economy database at server start. If the economy database could not be opened, this fails with it, and the log names
the file.

## Where an id is shown

`/nusaid` and `/nusaid look <player>` print it, and the `/menu` **Profil** page shows the viewer's own id above the
online player list. That page is a snapshot built on the server tick, so it reads a session cache filled by the join
record; a player whose record has not landed yet is shown as "NusaID belum tercatat", never as a guessed id.

## Verification

- `NusaIdsTest` — the alphabet has no ambiguous characters (`O`/`0`, `I`/`1`, `L`, `U`), a typed id is accepted in any
  case and without dashes, an ambiguous character is **refused rather than guessed**, and 20,000 generated ids do not
  collide.
- `SqlitePlayerIdentityRepositoryTest` — a new player gets an id; joining twice keeps it; a rename that keeps the UUID
  records a new name on the same identity; a rename that changes the offline UUID gets a new identity; a missing name
  does not erase the last good one; relink moves the link and leaves the original UUID alone; relinking to a
  non-existent id changes nothing; a revoked identity stops resolving **and the player can register again**; revoking
  twice reports no change; two simultaneous joins produce one identity; the identity survives a reopen.
- `IdentityCommandsTest` — the repair commands are not reachable from the bare `/nusaid`.

Run them with `gradlew test --tests "com.dave.nusacore.core.identity.*" --tests "*PlayerIdentityRepositoryTest"`.
