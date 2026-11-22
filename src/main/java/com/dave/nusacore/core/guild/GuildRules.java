package com.dave.nusacore.core.guild;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * The guild rules, as pure functions over a {@link GuildState}.
 *
 * <p>Nothing here reads a database or a game object, so every rule can be exercised directly. The same function is
 * what the repository runs inside its transaction, which is why a request carries raw input and not a decision: the
 * answer is always computed against the state that is about to be written, not against a snapshot the caller saw
 * earlier.
 *
 * <p>Only rules that the guild/quest decision log actually fixes are implemented. Referral rewards, officer roles,
 * guild trees, GP, quests, tax, and guild treasuries are open or deferred, so no field for them exists.
 */
public final class GuildRules {

    private GuildRules() {
    }

    /**
     * A decided request.
     *
     * @param result the answer to report
     * @param write the request to apply, or {@code null} when nothing may change
     * @param guild the guild the write touches, or {@code null} for a refusal
     * @param amount the Scrip figure or count the answer needs, 0 when it needs none
     * @param at the time the change is recorded with
     */
    public record Decision(GuildResult result, GuildRequest write, Guild guild, long amount, Instant at) {
        public Decision {
            Objects.requireNonNull(result, "result");
            Objects.requireNonNull(at, "at");
        }

        /** True when the request may be written. */
        public boolean allowed() {
            return write != null;
        }

        private static Decision refuse(GuildResult result, Instant at) {
            return new Decision(result, null, null, result.amount(), at);
        }

        private static Decision allow(GuildResult result, GuildRequest write, Guild guild, long amount, Instant at) {
            return new Decision(result, write, guild, amount, at);
        }
    }

    /** Decides one request against one state. */
    public static Decision decide(GuildRequest request, GuildState state, GuildConfig config, Instant now) {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(config, "config");
        Objects.requireNonNull(now, "now");
        return switch (request) {
            case GuildRequest.Create create -> create(create, state, config, now);
            case GuildRequest.Rename rename -> rename(rename, state, config, now);
            case GuildRequest.Describe describe -> describe(describe, state, config, now);
            case GuildRequest.Disband disband -> disband(disband, state, config, now);
            case GuildRequest.Invite invite -> invite(invite, state, config, now);
            case GuildRequest.Accept accept -> accept(accept, state, config, now);
            case GuildRequest.Decline decline -> decline(decline, state, now);
            case GuildRequest.Leave leave -> leave(leave, state, now);
            case GuildRequest.Kick kick -> kick(kick, state, now);
            case GuildRequest.Transfer transfer -> transfer(transfer, state, now);
        };
    }

    private static Decision create(GuildRequest.Create request, GuildState state, GuildConfig config, Instant now) {
        if (!config.createEnabled()) {
            return Decision.refuse(GuildResult.of(GuildResult.Status.NOT_CONFIGURED,
                    config.creationPrice().isEmpty() ? "creationPrice" : "memberCap"), now);
        }
        Optional<String> name = GuildNames.normalise(request.name());
        if (name.isEmpty()) {
            return Decision.refuse(GuildResult.of(GuildResult.Status.NAME_INVALID), now);
        }
        if (state.guildOf(request.actor()).isPresent()) {
            return Decision.refuse(GuildResult.of(GuildResult.Status.ALREADY_IN_GUILD), now);
        }
        if (state.byName(name.get()).isPresent()) {
            return Decision.refuse(GuildResult.of(GuildResult.Status.NAME_TAKEN, name.get()), now);
        }
        long price = config.creationPrice().orElseThrow();
        Map<UUID, GuildRole> members = new LinkedHashMap<>();
        members.put(request.actor(), GuildRole.OWNER);
        Guild guild = new Guild(request.guildId(), name.get(), GuildNames.key(name.get()), "", members, price,
                request.operationId(), now);
        return Decision.allow(GuildResult.guild(GuildResult.Status.CREATED, guild, price),
                new GuildRequest.Create(request.actor(), name.get(), request.guildId(), request.operationId()),
                guild, price, now);
    }

    private static Decision rename(GuildRequest.Rename request, GuildState state, GuildConfig config, Instant now) {
        Guild guild = state.guildOf(request.actor()).orElse(null);
        if (guild == null) {
            return Decision.refuse(GuildResult.of(GuildResult.Status.NO_GUILD), now);
        }
        if (!guild.isOwner(request.actor())) {
            return Decision.refuse(GuildResult.of(GuildResult.Status.NOT_OWNER, guild.name()), now);
        }
        if (!config.renameEnabled()) {
            return Decision.refuse(GuildResult.of(GuildResult.Status.NOT_CONFIGURED, "renamePrice"), now);
        }
        Optional<String> name = GuildNames.normalise(request.name());
        if (name.isEmpty()) {
            return Decision.refuse(GuildResult.of(GuildResult.Status.NAME_INVALID), now);
        }
        if (GuildNames.key(name.get()).equals(guild.nameKey())) {
            return Decision.refuse(GuildResult.guild(GuildResult.Status.NAME_UNCHANGED, guild), now);
        }
        Optional<Guild> taken = state.byName(name.get());
        if (taken.isPresent() && !taken.get().id().equals(guild.id())) {
            return Decision.refuse(GuildResult.of(GuildResult.Status.NAME_TAKEN, name.get()), now);
        }
        long price = config.renamePrice().orElseThrow();
        Guild renamed = guild.withName(name.get());
        return Decision.allow(GuildResult.guild(GuildResult.Status.RENAMED, renamed, price),
                new GuildRequest.Rename(request.actor(), name.get(), request.operationId()), renamed, price, now);
    }

    private static Decision describe(GuildRequest.Describe request, GuildState state, GuildConfig config,
            Instant now) {
        Guild guild = state.guildOf(request.actor()).orElse(null);
        if (guild == null) {
            return Decision.refuse(GuildResult.of(GuildResult.Status.NO_GUILD), now);
        }
        if (!guild.isOwner(request.actor())) {
            return Decision.refuse(GuildResult.of(GuildResult.Status.NOT_OWNER, guild.name()), now);
        }
        if (!config.describeEnabled()) {
            return Decision.refuse(GuildResult.of(GuildResult.Status.NOT_CONFIGURED, "descriptionPrice"), now);
        }
        Optional<String> description = GuildNames.normaliseDescription(request.description());
        if (description.isEmpty()) {
            return Decision.refuse(GuildResult.of(GuildResult.Status.DESCRIPTION_INVALID), now);
        }
        if (description.get().equals(guild.description())) {
            return Decision.refuse(GuildResult.guild(GuildResult.Status.DESCRIPTION_UNCHANGED, guild), now);
        }
        long price = config.descriptionPrice().orElseThrow();
        Guild described = guild.withDescription(description.get());
        return Decision.allow(GuildResult.guild(GuildResult.Status.DESCRIPTION_CHANGED, described, price),
                new GuildRequest.Describe(request.actor(), description.get(), request.operationId()), described,
                price, now);
    }

    private static Decision disband(GuildRequest.Disband request, GuildState state, GuildConfig config, Instant now) {
        Guild guild = state.guildOf(request.actor()).orElse(null);
        if (guild == null) {
            return Decision.refuse(GuildResult.of(GuildResult.Status.NO_GUILD), now);
        }
        if (!guild.isOwner(request.actor())) {
            return Decision.refuse(GuildResult.of(GuildResult.Status.NOT_OWNER, guild.name()), now);
        }
        if (!config.disbandEnabled()) {
            return Decision.refuse(GuildResult.of(GuildResult.Status.NOT_CONFIGURED, "disbandRefundPercent"), now);
        }
        long refund = config.refundFor(guild.purchasePrice());
        return Decision.allow(GuildResult.guild(GuildResult.Status.DISBANDED, guild, refund),
                new GuildRequest.Disband(request.actor(), request.operationId()), guild, refund, now);
    }

    private static Decision invite(GuildRequest.Invite request, GuildState state, GuildConfig config, Instant now) {
        Guild guild = state.guildOf(request.actor()).orElse(null);
        if (guild == null) {
            return Decision.refuse(GuildResult.of(GuildResult.Status.NO_GUILD), now);
        }
        if (request.target().equals(request.actor())) {
            return Decision.refuse(GuildResult.of(GuildResult.Status.INVITE_SELF), now);
        }
        if (state.guildOf(request.target()).isPresent()) {
            return Decision.refuse(GuildResult.of(GuildResult.Status.TARGET_IN_GUILD), now);
        }
        int cap = config.memberCap().orElse(0);
        if (cap > 0 && guild.memberCount() >= cap) {
            return Decision.refuse(GuildResult.guild(GuildResult.Status.GUILD_FULL, guild, cap), now);
        }
        if (state.hasInvite(guild.id(), request.target())) {
            return Decision.refuse(GuildResult.of(GuildResult.Status.ALREADY_INVITED), now);
        }
        return Decision.allow(GuildResult.guild(GuildResult.Status.INVITED, guild), request, guild, 0L, now);
    }

    private static Decision accept(GuildRequest.Accept request, GuildState state, GuildConfig config, Instant now) {
        Guild guild = state.guild(request.guildId()).orElse(null);
        if (guild == null || !state.hasInvite(guild.id(), request.actor())) {
            return Decision.refuse(GuildResult.of(GuildResult.Status.NO_INVITE), now);
        }
        if (state.guildOf(request.actor()).isPresent()) {
            return Decision.refuse(GuildResult.of(GuildResult.Status.ALREADY_IN_GUILD), now);
        }
        int cap = config.memberCap().orElse(0);
        if (cap > 0 && guild.memberCount() >= cap) {
            return Decision.refuse(GuildResult.guild(GuildResult.Status.GUILD_FULL, guild, cap), now);
        }
        Guild joined = guild.withMember(request.actor(), GuildRole.MEMBER);
        return Decision.allow(GuildResult.guild(GuildResult.Status.JOINED, joined), request, joined, 0L, now);
    }

    private static Decision decline(GuildRequest.Decline request, GuildState state, Instant now) {
        Guild guild = state.guild(request.guildId()).orElse(null);
        if (guild == null || !state.hasInvite(guild.id(), request.actor())) {
            return Decision.refuse(GuildResult.of(GuildResult.Status.NO_INVITE), now);
        }
        return Decision.allow(GuildResult.guild(GuildResult.Status.DECLINED, guild), request, guild, 0L, now);
    }

    private static Decision leave(GuildRequest.Leave request, GuildState state, Instant now) {
        Guild guild = state.guildOf(request.actor()).orElse(null);
        if (guild == null) {
            return Decision.refuse(GuildResult.of(GuildResult.Status.NO_GUILD), now);
        }
        if (guild.isOwner(request.actor())) {
            return Decision.refuse(GuildResult.guild(GuildResult.Status.OWNER_CANNOT_LEAVE, guild), now);
        }
        Guild left = guild.withoutMember(request.actor());
        return Decision.allow(GuildResult.guild(GuildResult.Status.LEFT, left), request, left, 0L, now);
    }

    private static Decision kick(GuildRequest.Kick request, GuildState state, Instant now) {
        Guild guild = state.guildOf(request.actor()).orElse(null);
        if (guild == null) {
            return Decision.refuse(GuildResult.of(GuildResult.Status.NO_GUILD), now);
        }
        if (!guild.isOwner(request.actor())) {
            return Decision.refuse(GuildResult.of(GuildResult.Status.NOT_OWNER, guild.name()), now);
        }
        if (request.target().equals(request.actor())) {
            return Decision.refuse(GuildResult.of(GuildResult.Status.CANNOT_KICK_SELF), now);
        }
        if (guild.roleOf(request.target()).orElse(null) != GuildRole.MEMBER) {
            return Decision.refuse(GuildResult.of(GuildResult.Status.TARGET_NOT_MEMBER), now);
        }
        Guild reduced = guild.withoutMember(request.target());
        return Decision.allow(GuildResult.guild(GuildResult.Status.KICKED, reduced), request, reduced, 0L, now);
    }

    private static Decision transfer(GuildRequest.Transfer request, GuildState state, Instant now) {
        Guild guild = state.guildOf(request.actor()).orElse(null);
        if (guild == null) {
            return Decision.refuse(GuildResult.of(GuildResult.Status.NO_GUILD), now);
        }
        if (!guild.isOwner(request.actor())) {
            return Decision.refuse(GuildResult.of(GuildResult.Status.NOT_OWNER, guild.name()), now);
        }
        if (request.target().equals(request.actor())) {
            return Decision.refuse(GuildResult.of(GuildResult.Status.TRANSFER_SELF), now);
        }
        if (guild.roleOf(request.target()).orElse(null) != GuildRole.MEMBER) {
            return Decision.refuse(GuildResult.of(GuildResult.Status.TARGET_NOT_MEMBER), now);
        }
        Guild moved = guild.withOwner(request.target());
        return Decision.allow(GuildResult.guild(GuildResult.Status.OWNERSHIP_TRANSFERRED, moved), request, moved, 0L,
                now);
    }
}
