# Horse cap

A player may own a fixed number of horses. Two is the shape GQ-073 settled; the number itself comes from the config.

## Why a cap exists at all

The installed horse mod (`icys-better-horses`) owns the horse lifecycle — claiming, bonding, owner-only riding, the
roster, whistle, summon, and revival — but it enforces no limit. Without a cap a player can tame every horse in reach
and leave them protected from everyone else, which is the same failure a land claim has without a size limit.

## The config file

```json
{
  "maxHorses": 2
}
```

One key, no default. When the file is absent, incomplete, or unreadable, **no cap is enforced** and the startup log says
so:

```
INFO  Horse cap is not configured: config/nusacore-horses.json does not exist, so a player may own any number of horses.
INFO  Horse cap is active: 2 horse(s) per player.
INFO  Horse cap will count horses from the horse mod's roster.
```

The third line is the one to look for before a live test. It means the two calls the cap needs —
`HorseManagement.buildRoster` and `IHorseData.bh_getOwner` — both resolved against the installed horse mod. When they
cannot, the log says so instead and no horse is refused, which is a failure a server owner would otherwise only notice by
taming a third horse.

`0` is a deliberate value meaning "configured, but enforce nothing", and it is distinguishable in the log from a missing
key.

## Where the count comes from

Not from a NusaCore table. The count is the horse mod's own roster, read through
`HorseManagement.buildRoster(ServerPlayer)`, which returns one entry per horse the player owns. That is the same list the
roster screen shows, so the cap can never disagree with what the game displays.

Every horse counts:

- a horse that is **dead and waiting to be revived** still occupies a slot;
- a **foal** occupies a slot.

The first is deliberate. Excluding dead horses would let a player who lost a horse tame a replacement without ever paying
the revival fee, which turns that fee into an option rather than a cost. The consequence is stated rather than hidden: a
player whose two horses are dead must revive or release one before taming another.

## What is refused

Both ways a horse becomes owned are guarded.

### Taming

`HorseTamingMixin` cancels at the head of `AbstractHorse.tameWithName(Player)`. Cancelling before the tamed flag and the
owner are written leaves the animal exactly as it was — wild, unowned, tameable later. That is the reason the cap is not
enforced in `setOwnerUUID`: cancelling there would leave a horse marked tamed with no owner, a state the player cannot
recover from.

The mixin is declared with `priority = 1500`, so it applies after the horse mod's own creative-taming injection. A staff
member in creative mode is refused too rather than taming instantly around the cap.

### Breeding

`AnimalBreedingMixin` cancels at the head of `Animal.spawnChildFromBreeding(ServerLevel, Animal)`. At that point the foal
does not exist, so nothing is spawned, nothing is bonded, and no experience is paid. Both parents' love is reset so they
do not stand there retrying every tick.

Every player whose count would grow is checked, not only the one holding the food:

| Candidate | Why |
|---|---|
| love cause of either parent | the player who fed them; the horse mod bonds a foal to the breeder |
| owner of either parent, via `bh_getOwner` | a foal from owned stock is bonded to the owner |

An owner who is **offline** is skipped rather than guessed at. This is a stated gap: a player at the cap can have their
horses bred by somebody else while they are away. It is skipped because refusing a breeding on behalf of an absent
player would leave the two people present with an action that fails and no explanation.

## When the cap is skipped

The action passes through untouched when any of these is true:

- No cap is configured.
- The horse mod is absent, or its roster method has changed shape (logged once per session).
- The player holds `nusacore.horse.exempt`.

This is the opposite direction from claim protection, and deliberately so. A suspended claim is an inconvenience; a
player who cannot tame a horse because a database or a third-party API hiccuped is a broken game.

## Permission node

| Node | What it allows |
|---|---|
| `nusacore.horse.exempt` | Take on horses past the cap. For staff testing without releasing a horse first. |

## Ledger

None. The cap charges nothing; the only horse-related charge is the revival fee.

## Not implemented

- A stable, a shared horse, or a way to hold a horse for another player.
- Enforcing the cap for an offline owner whose horses are bred by somebody else.
- Counting horses for a player whose roster cannot be read; that case is logged and skipped.
