package com.dave.nusacore.core.guild;

import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * An immutable snapshot of every guild, the player-to-guild index, and the pending invites.
 *
 * <p>The service keeps one of these as its committed view and replaces it wholesale after a durable write, the same
 * way the claim cache is replaced after a commit. A mutation therefore never edits a shared object, and a reader on
 * the game thread always sees a complete state rather than a half-applied one.
 *
 * <p>{@link #guildByPlayer} is what makes GQ-018 true in memory; the database enforces the same rule with a unique
 * index, so the two cannot drift.
 */
public final class GuildState {
    private final Map<UUID, Guild> guilds;
    private final Map<UUID, UUID> guildByPlayer;
    private final Map<String, UUID> guildByNameKey;
    private final Map<UUID, Set<UUID>> invitesByPlayer;

    private GuildState(Map<UUID, Guild> guilds, Map<UUID, Set<UUID>> invitesByPlayer) {
        this.guilds = Map.copyOf(guilds);
        Map<UUID, UUID> byPlayer = new HashMap<>();
        Map<String, UUID> byName = new HashMap<>();
        for (Guild guild : this.guilds.values()) {
            byName.put(guild.nameKey(), guild.id());
            for (UUID member : guild.members().keySet()) {
                UUID previous = byPlayer.put(member, guild.id());
                if (previous != null) {
                    throw new IllegalArgumentException("player " + member + " belongs to two guilds");
                }
            }
        }
        this.guildByPlayer = Map.copyOf(byPlayer);
        this.guildByNameKey = Map.copyOf(byName);
        Map<UUID, Set<UUID>> invites = new HashMap<>();
        invitesByPlayer.forEach((player, guildIds) -> invites.put(player, Set.copyOf(guildIds)));
        this.invitesByPlayer = Map.copyOf(invites);
    }

    /** No guilds and no invites. */
    public static GuildState empty() {
        return new GuildState(Map.of(), Map.of());
    }

    /** A state built from persisted rows. A player in two guilds is a corrupt read and is rejected. */
    public static GuildState of(Collection<Guild> guilds, Map<UUID, Set<UUID>> invitesByPlayer) {
        Objects.requireNonNull(guilds, "guilds");
        Objects.requireNonNull(invitesByPlayer, "invitesByPlayer");
        Map<UUID, Guild> byId = new HashMap<>();
        for (Guild guild : guilds) {
            byId.put(guild.id(), guild);
        }
        return new GuildState(byId, invitesByPlayer);
    }

    /** Every guild. */
    public Collection<Guild> guilds() {
        return guilds.values();
    }

    /** Guilds sorted by name, for listings. */
    public List<Guild> guildsByName() {
        return guilds.values().stream().sorted((first, second) -> first.nameKey().compareTo(second.nameKey())).toList();
    }

    /** A guild by id. */
    public Optional<Guild> guild(UUID id) {
        return Optional.ofNullable(guilds.get(Objects.requireNonNull(id, "id")));
    }

    /** The guild a player belongs to, if any. */
    public Optional<Guild> guildOf(UUID player) {
        UUID id = guildByPlayer.get(Objects.requireNonNull(player, "player"));
        return id == null ? Optional.empty() : guild(id);
    }

    /** A guild by name, case-insensitively. */
    public Optional<Guild> byName(String name) {
        Objects.requireNonNull(name, "name");
        UUID id = guildByNameKey.get(GuildNames.key(name.trim()));
        return id == null ? Optional.empty() : guild(id);
    }

    /** The guilds that invited one player, in no particular order. */
    public Set<UUID> invitesOf(UUID player) {
        return invitesByPlayer.getOrDefault(Objects.requireNonNull(player, "player"), Set.of());
    }

    /** True when the guild has a pending invite for that player. */
    public boolean hasInvite(UUID guildId, UUID player) {
        return invitesOf(player).contains(guildId);
    }

    /** Every invite, grouped by player. */
    public Map<UUID, Set<UUID>> invitesByPlayer() {
        return Collections.unmodifiableMap(invitesByPlayer);
    }

    /** This state with one guild added or replaced. */
    public GuildState withGuild(Guild guild) {
        Objects.requireNonNull(guild, "guild");
        Map<UUID, Guild> next = new HashMap<>(guilds);
        next.put(guild.id(), guild);
        return new GuildState(next, invitesByPlayer);
    }

    /** This state without one guild. */
    public GuildState withoutGuild(UUID guildId) {
        Objects.requireNonNull(guildId, "guildId");
        if (!guilds.containsKey(guildId)) {
            return this;
        }
        Map<UUID, Guild> next = new HashMap<>(guilds);
        next.remove(guildId);
        Map<UUID, Set<UUID>> invites = new HashMap<>();
        invitesByPlayer.forEach((player, guildIds) -> {
            Set<UUID> kept = new LinkedHashSet<>(guildIds);
            kept.remove(guildId);
            if (!kept.isEmpty()) {
                invites.put(player, kept);
            }
        });
        return new GuildState(next, invites);
    }

    /** This state with one pending invite added. */
    public GuildState withInvite(UUID guildId, UUID player) {
        Objects.requireNonNull(guildId, "guildId");
        Objects.requireNonNull(player, "player");
        Map<UUID, Set<UUID>> invites = new HashMap<>(invitesByPlayer);
        Set<UUID> existing = new LinkedHashSet<>(invites.getOrDefault(player, Set.of()));
        existing.add(guildId);
        invites.put(player, existing);
        return new GuildState(guilds, invites);
    }

    /** This state without one pending invite. */
    public GuildState withoutInvite(UUID guildId, UUID player) {
        Objects.requireNonNull(guildId, "guildId");
        Objects.requireNonNull(player, "player");
        Set<UUID> existing = invitesByPlayer.get(player);
        if (existing == null || !existing.contains(guildId)) {
            return this;
        }
        Map<UUID, Set<UUID>> invites = new HashMap<>(invitesByPlayer);
        Set<UUID> kept = new LinkedHashSet<>(existing);
        kept.remove(guildId);
        if (kept.isEmpty()) {
            invites.remove(player);
        } else {
            invites.put(player, kept);
        }
        return new GuildState(guilds, invites);
    }

    /** This state without every invite for one player, which is what joining does. */
    public GuildState withoutInvitesFor(UUID player) {
        Objects.requireNonNull(player, "player");
        if (!invitesByPlayer.containsKey(player)) {
            return this;
        }
        Map<UUID, Set<UUID>> invites = new HashMap<>(invitesByPlayer);
        invites.remove(player);
        return new GuildState(guilds, invites);
    }
}
