package com.dave.nusacore.core.message;

import com.dave.nusacore.core.transport.TransportRegistration;
import com.dave.nusacore.core.transport.TransportResult;

import net.minecraft.network.chat.Component;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

/**
 * Renders a {@link TransportResult} and a licence list as player-facing text.
 *
 * <p>Every status has exactly one sentence, so a command does not build its own wording and a new status cannot ship
 * without text. The rendering lives here rather than on the enum so the enum stays free of Minecraft types.
 */
public final class TransportText {
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(ZoneOffset.UTC);

    private TransportText() {
    }

    /** One line for a transport result. */
    public static Component of(TransportResult result) {
        String type = shortType(result);
        String detail = result.detail() == null ? "" : result.detail();
        return switch (result.status()) {
            case REGISTERED -> MessageText.component(Messages.TRANSPORT_REGISTERED, type, result.amount());
            case RELEASED -> MessageText.component(Messages.TRANSPORT_RELEASED, type);
            case ALREADY_REGISTERED -> MessageText.component(Messages.TRANSPORT_ALREADY_REGISTERED);
            case UNKNOWN_TRANSPORT -> MessageText.component(Messages.TRANSPORT_UNKNOWN);
            case NOT_OWNER -> MessageText.component(Messages.TRANSPORT_NOT_OWNER);
            case INSUFFICIENT_FUNDS -> MessageText.component(Messages.TRANSPORT_INSUFFICIENT_FUNDS, result.amount());
            case LIMIT_REACHED -> MessageText.component(Messages.TRANSPORT_LIMIT, result.amount());
            case NOT_CONFIGURED -> MessageText.component(Messages.TRANSPORT_NOT_CONFIGURED);
            case NOT_READY -> MessageText.component("unavailable".equals(detail)
                    ? Messages.TRANSPORT_STORAGE_UNAVAILABLE : Messages.TRANSPORT_STORAGE_LOADING);
            case STORAGE_ERROR -> MessageText.component(Messages.TRANSPORT_STORAGE_ERROR);
            case ALREADY_APPLIED -> MessageText.component(Messages.TRANSPORT_ALREADY_APPLIED);
        };
    }

    /** One line for one licence in a list. */
    public static Component entry(int index, TransportRegistration registration) {
        return MessageText.component(Messages.TRANSPORT_ENTRY,
                index,
                shortType(registration.entityType()),
                DAY.format(registration.registeredAt()));
    }

    /** The empty list. */
    public static Component none() {
        return MessageText.component(Messages.TRANSPORT_NONE);
    }

    /** The line shown when someone tries to touch an animal that belongs to another player. */
    public static Component protectedAnimal(String ownerName) {
        return MessageText.component(Messages.TRANSPORT_PROTECTED, ownerName);
    }

    /**
     * A readable name for an entity type.
     *
     * <p>{@code minecraft:horse} becomes {@code horse}. A modded id keeps its namespace only when it is not
     * {@code minecraft}, so the sentence stays short without hiding which mod the animal came from.
     */
    public static String shortType(String entityType) {
        if (entityType == null || entityType.isEmpty()) {
            return "animal";
        }
        int colon = entityType.indexOf(':');
        if (colon < 0) {
            return entityType;
        }
        String namespace = entityType.substring(0, colon);
        String path = entityType.substring(colon + 1);
        return "minecraft".equals(namespace) ? path : entityType;
    }

    private static String shortType(TransportResult result) {
        return result.registration() == null ? "animal" : shortType(result.registration().entityType());
    }

    /** Unused today; kept so a caller with a raw instant has the same formatting. */
    static String day(Instant instant) {
        return DAY.format(instant);
    }
}
