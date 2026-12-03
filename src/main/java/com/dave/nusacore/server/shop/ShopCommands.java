package com.dave.nusacore.server.shop;

import com.dave.nusacore.core.message.MessageText;
import com.dave.nusacore.core.message.Messages;
import com.dave.nusacore.core.permission.PermissionNodes;
import com.dave.nusacore.core.shop.ShopCatalog;
import com.dave.nusacore.core.shop.ShopService;
import com.dave.nusacore.server.storage.ShopStorageLifecycle;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import org.slf4j.LoggerFactory;

import java.util.Map;

/**
 * {@code /shop} and its admin half.
 *
 * <p>Selling is the keeper's right click: that is the only thing that opens the screen, and the screen's Jual button
 * is the only thing that sells. {@code /shop} therefore does not open anything — it tells the player where to go, so a
 * player who types it is not left wondering whether the command is broken. {@code /shop prices} lists buy prices;
 * {@code /shop admin} opens the separate staff catalog editor and cannot initiate a sale.
 */
public final class ShopCommands {
    public static final String COMMAND = "shop";
    private static final int PRICES_SHOWN = 12;

    private ShopCommands() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        if (dispatcher.getRoot().getChild(COMMAND) != null) {
            LoggerFactory.getLogger("nusacore").warn("Command /{} is already registered; NusaCore will not replace it",
                    COMMAND);
            return;
        }
        dispatcher.register(builder());
    }

    /** The command tree, exposed so a test can register it on a bare dispatcher. */
    public static LiteralArgumentBuilder<CommandSourceStack> builder() {
        return LiteralArgumentBuilder.<CommandSourceStack>literal(COMMAND)
                .executes(ShopCommands::where)
                .then(LiteralArgumentBuilder.<CommandSourceStack>literal("prices")
                        .executes(ShopCommands::prices))
                .then(LiteralArgumentBuilder.<CommandSourceStack>literal("admin")
                        .executes(ShopCommands::admin))
                .then(LiteralArgumentBuilder.<CommandSourceStack>literal("npc")
                        .then(LiteralArgumentBuilder.<CommandSourceStack>literal("spawn")
                                .executes(ShopCommands::spawn))
                        .then(LiteralArgumentBuilder.<CommandSourceStack>literal("remove")
                                .executes(ShopCommands::remove)));
    }

    private static int admin(CommandContext<CommandSourceStack> context) {
        var source = context.getSource();
        if (!PermissionNodes.check(source, PermissionNodes.SHOP_CATALOG)) {
            source.sendFailure(Messages.noPermission());
            return 0;
        }
        var player = source.getPlayer();
        if (player == null) {
            source.sendFailure(Messages.playersOnly());
            return 0;
        }
        return ShopAdminRuntime.open(player) ? Command.SINGLE_SUCCESS : 0;
    }

    /** Answers where the shop is, because the shop itself is a keeper and not a command. */
    private static int where(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        if (!PermissionNodes.check(source, PermissionNodes.SHOP_SELL)) {
            source.sendFailure(Messages.noPermission());
            return 0;
        }
        if (source.getPlayer() == null) {
            source.sendFailure(Messages.playersOnly());
            return 0;
        }
        source.sendSuccess(() -> MessageText.component(Messages.SHOP_USE_KEEPER), false);
        return Command.SINGLE_SUCCESS;
    }

    private static int prices(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        if (!PermissionNodes.check(source, PermissionNodes.SHOP_SELL)) {
            source.sendFailure(Messages.noPermission());
            return 0;
        }
        ShopService service = ShopStorageLifecycle.service().orElse(null);
        if (service == null || service.unavailable()) {
            source.sendFailure(MessageText.component(Messages.SHOP_STORAGE_UNAVAILABLE));
            return 0;
        }
        if (!service.ready()) {
            source.sendFailure(MessageText.component(Messages.SHOP_STORAGE_LOADING));
            return 0;
        }
        ShopCatalog catalog = service.catalog().orElse(null);
        if (catalog == null) {
            source.sendFailure(MessageText.component(Messages.SHOP_NOT_CONFIGURED));
            return 0;
        }
        if (catalog.size() == 0) {
            source.sendSuccess(() -> MessageText.component(Messages.SHOP_PRICE_NONE), false);
            return Command.SINGLE_SUCCESS;
        }
        int shown = 0;
        for (Map.Entry<String, Long> entry : catalog.prices().entrySet()) {
            if (shown++ >= PRICES_SHOWN) break;
            String name = itemName(entry.getKey());
            source.sendSuccess(() -> MessageText.component(Messages.SHOP_PRICE_LINE, name, entry.getValue(), 100), false);
        }
        return Command.SINGLE_SUCCESS;
    }

    private static int spawn(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        if (!PermissionNodes.check(source, PermissionNodes.SHOP_ADMIN)) {
            source.sendFailure(Messages.noPermission());
            return 0;
        }
        ServerPlayer player = source.getPlayer();
        if (player == null) {
            source.sendFailure(Messages.playersOnly());
            return 0;
        }
        return ShopNpc.spawn(player, ShopMenuRuntime.KEEPER_NAME).map(keeper -> {
            String where = keeper.blockPosition().getX() + ", " + keeper.blockPosition().getY() + ", "
                    + keeper.blockPosition().getZ();
            source.sendSuccess(() -> MessageText.component(Messages.SHOP_NPC_SPAWNED, where), true);
            return Command.SINGLE_SUCCESS;
        }).orElseGet(() -> {
            source.sendFailure(MessageText.component(Messages.SHOP_NPC_NONE, (int) ShopNpc.REMOVE_RADIUS));
            return 0;
        });
    }

    private static int remove(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        if (!PermissionNodes.check(source, PermissionNodes.SHOP_ADMIN)) {
            source.sendFailure(Messages.noPermission());
            return 0;
        }
        ServerPlayer player = source.getPlayer();
        if (player == null) {
            source.sendFailure(Messages.playersOnly());
            return 0;
        }
        int removed = ShopNpc.removeNearby(player);
        if (removed == 0) {
            source.sendFailure(MessageText.component(Messages.SHOP_NPC_NONE, (int) ShopNpc.REMOVE_RADIUS));
            return 0;
        }
        source.sendSuccess(() -> MessageText.component(Messages.SHOP_NPC_REMOVED, removed), true);
        return Command.SINGLE_SUCCESS;
    }

    /** A readable name for a registry id, falling back to the id so an unknown entry is still visible. */
    private static String itemName(String itemId) {
        return ShopInventory.itemOf(itemId)
                .map(item -> Component.translatable(item.getDescriptionId()).getString())
                .orElse(itemId);
    }
}
