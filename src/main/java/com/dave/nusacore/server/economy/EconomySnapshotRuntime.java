package com.dave.nusacore.server.economy;

import com.dave.nusacore.core.currency.CurrencyRepository.PlayerDay;
import com.dave.nusacore.core.currency.CurrencyService;
import com.dave.nusacore.server.storage.CurrencyStorageLifecycle;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.OptionalLong;

/**
 * Writes one daily snapshot per player, when they leave and when the server stops.
 *
 * <p>Leaving is the natural end of a play session and needs no scheduler: a row per player per day is exactly what
 * {@link com.dave.nusacore.core.economy.EconomyProgress} needs, and a player who never connected has nothing to
 * report. The row is upserted, so reconnecting on the same day replaces that day's values instead of leaving two
 * rows a report would have to choose between.
 *
 * <p>The day is the WITA (UTC+8) calendar date, not UTC: the server and its players are in one timezone and a
 * boundary at 08:00 local would be arbitrary. The counter is the vanilla lifetime {@code play_time}, so a day's row
 * carries the total and a report subtracts two snapshots instead of trusting a counter that resets on restart.
 */
public final class EconomySnapshotRuntime {
    /** The calendar the day string follows. One zone for the whole server keeps neighbours on the same day. */
    public static final ZoneId ZONE = ZoneId.of("Asia/Makassar");

    private static final Logger LOGGER = LoggerFactory.getLogger("nusacore");

    private EconomySnapshotRuntime() {
    }

    public static void install() {
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> capture(handler.getPlayer()));
        ServerLifecycleEvents.SERVER_STOPPING.register(EconomySnapshotRuntime::captureOnline);
    }

    /** The WITA date of an instant, as the {@code yyyy-MM-dd} string the snapshot table stores. */
    public static String day(Instant instant) {
        return LocalDate.ofInstant(instant, ZONE).toString();
    }

    private static void captureOnline(MinecraftServer server) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) capture(player);
    }

    private static void capture(ServerPlayer player) {
        CurrencyService service = CurrencyStorageLifecycle.service().orElse(null);
        if (service == null || !service.ready()) return;
        OptionalLong balance = service.balance(player.getUUID());
        if (balance.isEmpty()) return;
        int ticks = player.getStats().getValue(Stats.CUSTOM.get(Stats.PLAY_TIME));
        PlayerDay row = new PlayerDay(day(Instant.now()), player.getUUID(), balance.getAsLong(), ticks);
        service.recordPlayerDay(row).whenComplete((result, failure) -> {
            if (failure != null || result == null || result.failed()) {
                LOGGER.warn("Daily economy snapshot for {} was not written", player.getUUID(),
                        failure == null ? null : failure);
            }
        });
    }
}