package com.dave.nusacore.core.message;

import com.dave.nusacore.core.guild.Guild;
import com.dave.nusacore.core.guild.GuildResult;

import net.minecraft.network.chat.Component;

/**
 * Renders a {@link GuildResult} as player-facing text.
 *
 * <p>Every status has exactly one sentence, so a command does not build its own wording and a new status cannot ship
 * without text. The rendering lives here rather than on the enum so the enum stays free of Minecraft types.
 */
public final class GuildText {

    private GuildText() {
    }

    /** One line for a guild result. */
    public static Component of(GuildResult result) {
        String guildName = result.guild() == null ? "" : result.guild().name();
        String detail = result.detail() == null ? "" : result.detail();
        return switch (result.status()) {
            case CREATED -> MessageText.component(Messages.GUILD_CREATED, guildName, result.amount());
            case DISBANDED -> MessageText.component(Messages.GUILD_DISBANDED, guildName, result.amount());
            case RENAMED -> MessageText.component(Messages.GUILD_RENAMED, guildName, result.amount());
            case DESCRIPTION_CHANGED -> MessageText.component(Messages.GUILD_DESCRIPTION_CHANGED, result.amount());
            case INVITED -> MessageText.component(Messages.GUILD_INVITED, detail, guildName);
            case JOINED -> MessageText.component(Messages.GUILD_JOINED, guildName);
            case DECLINED -> MessageText.component(Messages.GUILD_DECLINED, guildName);
            case LEFT -> MessageText.component(Messages.GUILD_LEFT, guildName);
            case KICKED -> MessageText.component(Messages.GUILD_KICKED, detail, guildName);
            case OWNERSHIP_TRANSFERRED ->
                    MessageText.component(Messages.GUILD_OWNERSHIP_TRANSFERRED, detail, guildName);
            case NOT_CONFIGURED -> MessageText.component(Messages.GUILD_NOT_CONFIGURED, detail);
            case NOT_READY -> MessageText.component("unavailable".equals(detail)
                    ? Messages.GUILD_STORAGE_UNAVAILABLE : Messages.GUILD_STORAGE_LOADING);
            case STORAGE_ERROR -> MessageText.component(Messages.GUILD_STORAGE_ERROR);
            case NAME_INVALID -> MessageText.component(Messages.GUILD_NAME_INVALID);
            case NAME_TAKEN -> MessageText.component(Messages.GUILD_NAME_TAKEN, detail);
            case NAME_UNCHANGED -> MessageText.component(Messages.GUILD_NAME_UNCHANGED);
            case DESCRIPTION_INVALID -> MessageText.component(Messages.GUILD_DESCRIPTION_INVALID);
            case DESCRIPTION_UNCHANGED -> MessageText.component(Messages.GUILD_DESCRIPTION_UNCHANGED);
            case ALREADY_IN_GUILD -> MessageText.component(Messages.GUILD_ALREADY_IN_GUILD);
            case NO_GUILD -> MessageText.component(Messages.GUILD_NO_GUILD);
            case NOT_OWNER -> MessageText.component(Messages.GUILD_NOT_OWNER, detail);
            case GUILD_FULL -> MessageText.component(Messages.GUILD_FULL, guildName, result.amount());
            case INSUFFICIENT_FUNDS -> MessageText.component(Messages.GUILD_INSUFFICIENT_FUNDS, result.amount());
            case INVITE_SELF -> MessageText.component(Messages.GUILD_INVITE_SELF);
            case ALREADY_INVITED -> MessageText.component(Messages.GUILD_ALREADY_INVITED);
            case NO_INVITE -> MessageText.component(Messages.GUILD_NO_INVITE);
            case OWNER_CANNOT_LEAVE -> MessageText.component(Messages.GUILD_OWNER_CANNOT_LEAVE);
            case CANNOT_KICK_SELF -> MessageText.component(Messages.GUILD_CANNOT_KICK_SELF);
            case TARGET_NOT_MEMBER -> MessageText.component(Messages.GUILD_TARGET_NOT_MEMBER);
            case TRANSFER_SELF -> MessageText.component(Messages.GUILD_TRANSFER_SELF);
            case TARGET_IN_GUILD -> MessageText.component(Messages.GUILD_TARGET_IN_GUILD);
            case ALREADY_APPLIED -> MessageText.component(Messages.GUILD_ALREADY_APPLIED);
        };
    }

    /** The heading line of a guild view. */
    public static Component header(Guild guild) {
        return MessageText.component(Messages.GUILD_INFO_HEADER, guild.name(), guild.memberCount());
    }

    /** The owner line, with the owner's display name supplied by the caller. */
    public static Component owner(String ownerName) {
        return MessageText.component(Messages.GUILD_INFO_OWNER, ownerName);
    }

    /** The description line, or nothing when the guild has no description yet. */
    public static Component description(Guild guild) {
        return MessageText.component(Messages.GUILD_INFO_DESCRIPTION, guild.description());
    }

    /** The member list, already joined into one line by the caller. */
    public static Component members(String joined) {
        return MessageText.component(Messages.GUILD_INFO_MEMBERS, joined);
    }

    /** The pending invite list, already joined into one line by the caller. */
    public static Component invites(String joined) {
        return MessageText.component(Messages.GUILD_INFO_INVITES, joined);
    }

    /** One entry of the guild list. */
    public static Component listEntry(Guild guild) {
        return MessageText.component(Messages.GUILD_LIST_ENTRY, guild.name(), guild.memberCount());
    }

    /** The guild list when no guild exists. */
    public static Component listEmpty() {
        return MessageText.component(Messages.GUILD_LIST_EMPTY);
    }

    /** The hint shown after an invite so the target knows the next command. */
    public static Component inviteHint(String guildName) {
        return MessageText.component(Messages.GUILD_INVITE_HINT, guildName);
    }
}
