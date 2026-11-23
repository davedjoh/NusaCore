# Transport licences

GQ-066 fixed transport as a fixed price and left the mechanism open. GQ-071 settles it as a **one-time licence** rather
than a recurring invoice, because a horse dies or wanders off and a recurring bill for an animal that no longer exists
is a bug factory rather than a tax sink.

## What a licence buys

The animal becomes yours and **nobody else may damage or mount it, wherever it stands** — inside a claim, outside one,
in the middle of the wilderness. That is the whole product, and it is also the enforcement: a licence you do not buy is
an animal you do not own.

An unregistered animal behaves exactly as vanilla does.

## What a licence does not buy

- **Immunity to the world.** Falls, lava, cacti, suffocation, and mob damage still kill the animal. Making it
  invulnerable would turn a pet into an indestructible object, and it would make the death-release path meaningless.
- **The residual vector, stated rather than hidden:** a determined griefer can still lead a mob to a registered animal.
  Blocking mob damage would be the only way to close that, and it would make the animal immortal. This is the known
  limit of this slice.

## The config file

```json
{
  "licensePrice": 500,
  "maxPerPlayer": 5
}
```

| Key | Meaning |
|---|---|
| `licensePrice` | Scrip charged once per animal. Required. |
| `maxPerPlayer` | How many animals one player may register. Optional; absent or `0` means no cap. |

No price has a default, for the same reason the guild and tax prices have none. An absent or incomplete file disables
`/transport register` and the startup log names the missing key.

The cap exists because "protected from everyone else" is a strong property: without a limit one player could register a
herd and leave unkillable animals across the map.

## Commands

```
/transport                       the animals you have registered
/transport list                  same, explicit
/transport register              buy a licence for the animal you are riding or looking at
/transport release <number>      give up the licence at that list position
```

`register` takes no argument because a player cannot read an entity UUID off a screen. Riding wins over looking; with
nothing in hand the crosshair decides, within 8 blocks.

`release` takes the number from `/transport list`, and that number is what completion suggests.

## No refunds

The price is a sink, the same rule tax follows (GQ-052). Releasing frees the cap slot and removes the protection, so a
player who wants to re-home an animal can, but the Scrip does not come back.

## When the animal dies

The licence is dropped automatically. There is no refund and no invoice — that asymmetry is exactly why this is a
one-time fee and not a recurring bill.

A registration survives a chunk unload and a server restart, because it is keyed by the entity's UUID. It does not
survive death, which is what the `AFTER_DEATH` hook handles.

## Which animals

`AbstractHorse`: horses, donkeys, mules, llamas, trader llamas, skeleton horses, zombie horses, and camels. Boats and
minecarts are not covered.

## Permission nodes

| Node | What it allows |
|---|---|
| `nusacore.transport.register` | `/transport register` |
| `nusacore.transport.release` | `/transport release` |
| `nusacore.transport.list` | `/transport`, `/transport list` |

All are default-deny like every NusaCore node. `nusacore.admin.bypass` overrides the protection, so staff can handle a
stuck or abandoned animal.

## Storage

Licences live in the economy database beside the wallet, so a purchase debits the wallet, writes one ledger row with
reason `TRANSPORT_LICENSE`, and inserts the registration in a single transaction. A retried purchase finds the existing
ledger operation and charges nothing.

## Not implemented

- Transferring a licence to another player.
- Registering a boat or a minecart.
- Protecting a registered animal from mob damage.
- A stable or ferry feature, and therefore any per-use toll.
