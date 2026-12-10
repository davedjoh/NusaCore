package com.dave.nusacore.server.shop;

import com.dave.nusacore.core.message.MessageText;
import com.dave.nusacore.core.message.Messages;
import com.dave.nusacore.core.permission.PermissionNodes;
import com.dave.nusacore.core.shop.BulkPricing;
import com.dave.nusacore.core.shop.ShopCatalog;
import com.dave.nusacore.core.shop.ShopService;
import com.dave.nusacore.server.command.Suggestions;
import com.dave.nusacore.server.storage.ShopStorageLifecycle;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Map;
import java.util.Optional;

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
                .then(LiteralArgumentBuilder.<CommandSourceStack>literal("quote")
                        .then(RequiredArgumentBuilder.<CommandSourceStack, ResourceLocation>argument("item",
                                        ResourceLocationArgument.id())
                                .suggests(catalogItems())
                                .then(RequiredArgumentBuilder.<CommandSourceStack, Integer>argument("count",
                                                IntegerArgumentType.integer(1, BulkPricing.MAX_UNITS))
                                        .executes(ShopCommands::quote))))
                .then(LiteralArgumentBuilder.<CommandSourceStack>literal("admin")
                        .executes(ShopCommands::admin)
                        .then(LiteralArgumentBuilder.<CommandSourceStack>literal("undo")
                                .executes(ShopCommands::undoPreview)
                                .then(LiteralArgumentBuilder.<CommandSourceStack>literal("confirm")
                                        .executes(ShopCommands::undoConfirm))))
                .then(LiteralArgumentBuilder.<CommandSourceStack>literal("npc")
                        .then(LiteralArgumentBuilder.<CommandSourceStack>literal("spawn")
                                .executes(ShopCommands::spawn))
                        .then(LiteralArgumentBuilder.<CommandSourceStack>literal("remove")
                                .executes(ShopCommands::remove)));
    }

    /** The items this shop currently buys, so a quote cannot be typed as an id that silently matches nothing. */
    private static com.mojang.brigadier.suggestion.SuggestionProvider<CommandSourceStack> catalogItems() {
        return Suggestions.of(() -> {
            ShopService service = ShopStorageLifecycle.service().orElse(null);
            if (service == null || !service.ready()) return List.of();
            ShopCatalog catalog = service.catalog().orElse(null);
            return catalog == null ? List.of() : List.copyOf(catalog.prices().keySet());
        });
    }

    private static int undoPreview(CommandContext<CommandSourceStack> context) {
        ServerPlayer player = context.getSource().getPlayer();
        if (player == null) {
            context.getSource().sendFailure(Messages.playersOnly());
            return 0;
        }
        return ShopAdminRuntime.undoPreview(player) ? Command.SINGLE_SUCCESS : 0;
    }

    private static int undoConfirm(CommandContext<CommandSourceStack> context) {
        ServerPlayer player = context.getSource().getPlayer();
        if (player == null) {
            context.getSource().sendFailure(Messages.playersOnly());
            return 0;
        }
        return ShopAdminRuntime.undoConfirm(player) ? Command.SINGLE_SUCCESS : 0;
    }

    /** A read-only estimate: uses the seller's own penalty but never takes items or writes the ledger. */
    private static int quote(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        if (!PermissionNodes.check(source, PermissionNodes.SHOP_SELL)) {
            source.sendFailure(Messages.noPermission());
            return 0;
        }
        ServerPlayer player = source.getPlayer();
        if (player == null) {
            source.sendFailure(Messages.playersOnly());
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
        if (service.catalog().isEmpty()) {
            source.sendFailure(MessageText.component(Messages.SHOP_NOT_CONFIGURED));
            return 0;
        }
        String itemId = ResourceLocationArgument.getId(context, "item").toString();
        int count = IntegerArgumentType.getInteger(context, "count");
        String name = itemName(itemId);
        Optional<com.dave.nusacore.core.shop.SaleQuote> quoted = service.quote(player.getUUID(), itemId, count,
                service.now());
        if (quoted.isEmpty()) {
            source.sendFailure(MessageText.component(Messages.SHOP_ITEM_NOT_BUYABLE, name));
            return 0;
        }
        var quote = quoted.get();
        if (quote.total() < 1) {
            source.sendFailure(MessageText.component(Messages.SHOP_QUOTE_TOO_SMALL, name));
            return 0;
        }
        source.sendSuccess(() -> MessageText.component(Messages.SHOP_QUOTE_LINE, name, count, quote.total(),
                quote.unitPrice(), quote.effectivePercent()), false);
        return Command.SINGLE_SUCCESS;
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
        return ShopInventory.displayName(itemId);
    }
}
