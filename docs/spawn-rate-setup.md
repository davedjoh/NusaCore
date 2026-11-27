# Spawn rate

How much natural mob spawning this server allows. Two dials, both optional, both fail-open.

## The config file

`config/nusacore-spawn.json`:

```json
{
  "globalChance": 0.35,
  "categoryChance": {
    "monster": 0.7,
    "creature": 0.5,
    "water_creature": 0.6,
    "water_ambient": 0.6,
    "ambient": 1.0
  },
  "maxPerChunk": {
    "monster": 26,
    "creature": 5,
    "water_creature": 3,
    "water_ambient": 12
  }
}
```

| Key | What it does |
|---|---|
| `globalChance` | Chance that one natural spawn pass survives at all. `1.0` is vanilla. |
| `categoryChance` | Extra multiplier per category, applied on top of `globalChance`. |
| `maxPerChunk` | Replaces the vanilla per-chunk cap for that category. |

Every key is optional. A missing file, a missing key, or a parse error means **vanilla**, never zero: a typo must not
empty the world of mobs.

The startup log states which of the three it chose:

```
INFO  Spawn rate is not configured: config/nusacore-spawn.json does not exist, so natural spawning is vanilla.
INFO  Spawn rate is active: global chance 0.35, per-chunk caps {monster=26, creature=5, ...}.
ERROR Spawn rate config config/nusacore-spawn.json could not be read, so natural spawning is vanilla
```

## Why two dials and not one

They do different jobs, and lowering only one gives a result the owner did not ask for.

- **`globalChance`** thins the *attempts*. The chunk still fills, just later. A player who stays in one place still
  ends up surrounded.
- **`maxPerChunk`** lowers the *ceiling*. This is the only dial that makes a night in the open less crowded than
  vanilla, and it is the one that changes how a mob farm behaves.

So a server that wants "fewer mobs all the time" lowers `maxPerChunk`. A server that wants "the same world, but the
first night is quieter" lowers `globalChance`.

Vanilla caps per chunk are 70 monsters, 10 creatures, 5 water creatures, 20 water ambient, 15 ambient, 5 axolotls,
5 underground water creatures. `maxPerChunk` may be between 1 and 512; `0` is rejected because it would silently empty
a category.

## What is *not* affected

Only the natural spawn path is touched. Every other way a mob appears is untouched on purpose:

| Path | Affected? |
|---|---|
| Night-time natural spawning | yes |
| Spawner blocks, trial spawners | no |
| Spawn eggs, `/summon`, structure spawns | no |
| Breeding, villager breeding | no |
| Patrols, raids, pillager caravans | no |
| Fish from Fishing Real / Stardew Fishing | no |
| Chunk-generation animal spawns | not thinned (`CHUNK_GENERATION` uses another path) |

That is deliberate: the goal is a harder survival world, not a broken dungeon or a player who cannot breed animals.

## Where the hooks are

- `NaturalSpawnerRateMixin` cancels `NaturalSpawner.spawnCategoryForChunk` at its head, once per chunk per category per
  tick, after one random roll. That is the only caller of the per-position spawn method in 1.21.1.
- `MobCategoryCapMixin` answers `MobCategory.getMaxInstancesPerChunk` with the configured number. Both readers of that
  value — `SpawnState.canSpawnForCategory` and `LocalMobCapCalculator.MobCounts.canSpawn` — then see the same ceiling.

Both are in the strict `nusacore.mixins.json`. A Minecraft update that renames either method fails the server at boot
rather than quietly restoring vanilla rates.

## Interaction with other spawn mods

- **Serene Seasons** changes biome temperature and crop fertility, not spawn counts.
- **Alex's Mobs** and **Hybrid Aquatic** add their own spawn entries. They go through the same vanilla spawner, so they
  are thinned by the same chance and the same cap.
- **`/gamerule doMobSpawning false`** still wins: nothing spawns at all, and this config never re-enables anything.

## Not implemented

- Per-biome or per-dimension rates. One number covers the Overworld, the Nether, and the End.
- A cap on total mobs rather than per chunk.
- Thinning chunk-generation animal spawns, which is why a fresh chunk still arrives with its vanilla animals.
