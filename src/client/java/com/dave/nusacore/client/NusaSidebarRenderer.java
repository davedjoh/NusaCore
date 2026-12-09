package com.dave.nusacore.client;

import com.dave.nusacore.core.claim.ClaimHudState;
import com.dave.nusacore.core.claim.ClaimKeys;
import com.dave.nusacore.core.claim.ClaimMenuView;
import com.dave.nusacore.core.currency.CurrencyHudState;
import com.dave.nusacore.core.message.ClaimMenuText;
import com.dave.nusacore.core.quest.QuestHudState;
import com.dave.nusacore.core.quest.QuestObjectiveKind;
import com.dave.nusacore.core.quest.QuestTracker;
import com.dave.nusacore.network.ClaimHudPayload;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import org.lwjgl.glfw.GLFW;

import java.util.concurrent.atomic.AtomicLong;

/**
 * The NusaCore sidebar: a compact, factual HUD surface for data the server already knows.
 *
 * <p>The sidebar deliberately does not invent profile level, rank, guild, or quest values. The wallet and land values
 * come from the server snapshot. The O key is a local visibility toggle; it never changes server state.
 */
final class NusaSidebarRenderer {
    private static final ClaimHudState STATE = new ClaimHudState();
    private static KeyMapping toggle;
    private static boolean visible = true;
    private static final AtomicLong EPOCH = new AtomicLong();
    private static HudPanel panel;
    private static boolean panelCompact;
    private static int panelQuestRows = -1;
    /** Set once the panel fails, so one bad frame cannot repeat the failure every tick. */
    private static boolean broken;

    private NusaSidebarRenderer() { }

    static void install() {
        toggle = KeyBindingHelper.registerKeyBinding(new KeyMapping("key.nusacore.sidebar", GLFW.GLFW_KEY_O,
                "key.categories.nusacore.main"));
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (toggle.consumeClick()) {
                if (client.player != null && client.screen == null) visible = !visible;
            }
        });
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> client.execute(() -> {
            if (client.getConnection() != handler) return;
            // The server starts pushing snapshots right after login, before the world finishes loading. Bumping the
            // epoch here would drop that first answer and the server would not resend it, because it already recorded
            // the snapshot as sent. The disconnect handler owns the reset instead.
            visible = true;
        }));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            long disconnectedEpoch = EPOCH.incrementAndGet();
            client.execute(() -> {
                if (EPOCH.get() != disconnectedEpoch
                        || client.getConnection() != null && client.getConnection() != handler) return;
                visible = true;
                STATE.reset();
            });
        });
        ClientPlayNetworking.registerGlobalReceiver(ClaimHudPayload.TYPE, (payload, context) -> {
            if (!payload.isCurrentProtocol()) return;
            var client = context.client();
            var connection = context.player().connection;
            long receivedEpoch = EPOCH.get();
            client.execute(() -> {
                if (receivedEpoch != EPOCH.get() || connection == null || client.getConnection() != connection
                        || !connection.getConnection().isConnected()) return;
                if (payload.isCleared()) {
                    STATE.reset();
                    return;
                }
                STATE.accept(payload.dimension(), payload.chunkX(), payload.chunkZ(), payload.status(),
                        payload.detail(), payload.ownedClaimCount(), payload.currencyState(), payload.scripBalance(),
                        payload.questState(), tracked(payload));
            });
        });
        HudRenderCallback.EVENT.register(NusaSidebarRenderer::render);
    }

    private static void render(GuiGraphics g, net.minecraft.client.DeltaTracker delta) {
        if (broken) return;
        try {
            renderPanel(g, delta);
        } catch (RuntimeException | LinkageError failure) {
            // The sidebar must never be able to crash the game. A missing or incompatible owo means no HUD and one log
            // line, which is a bad afternoon; a crash on the render path is a lost session.
            broken = true;
            org.slf4j.LoggerFactory.getLogger("nusacore")
                    .error("The NusaCore sidebar could not render and is now off for this session", failure);
        }
    }

    private static void renderPanel(GuiGraphics g, net.minecraft.client.DeltaTracker delta) {
        var client = Minecraft.getInstance();
        if (!visible || client.player == null || client.level == null || client.options.hideGui || client.screen != null
                || !STATE.hasAnswer()
                || STATE.status() == ClaimMenuView.Status.UNKNOWN && STATE.detail().isEmpty()) return;
        var key = ClaimKeys.at(client.player);
        boolean currentChunk = STATE.describes(ClaimKeys.dimensionOf(client.level), key.chunkX(), key.chunkZ());
        int screenWidth = g.guiWidth();
        int screenHeight = g.guiHeight();
        int margin = 5;
        if (screenWidth < 182 + margin * 2) return;
        boolean showCurrency = STATE.currencyState() != CurrencyHudState.HIDDEN;
        boolean compact = screenHeight < (showCurrency ? 172 : 126) + margin * 2;
        int desiredQuests = STATE.questState() == QuestHudState.HIDDEN ? 0
                : Math.max(1, STATE.quests().size());
        int questRows = compact ? 0 : HudPanel.fitQuestRows(screenHeight, margin, desiredQuests);

        if (panel == null || compact != panelCompact || questRows != panelQuestRows) {
            panel = HudPanel.create(compact, questRows);
            panelCompact = compact;
            panelQuestRows = questRows;
        }
        if (screenHeight < panel.height() + margin * 2) return;
        panel.place(screenWidth, margin);
        panel.update(client.player.getName().getString(), STATE.status(), STATE.detail(), currentChunk,
                STATE.ownedClaimCount(), STATE.currencyState(), STATE.scripBalance(), STATE.questState(),
                STATE.quests());
        panel.render(g, delta.getGameTimeDeltaPartialTick(true));
    }

    /** The wire row as the same core value the tracker produced on the server. */
    private static java.util.List<QuestTracker.Tracked> tracked(ClaimHudPayload payload) {
        QuestObjectiveKind[] kinds = QuestObjectiveKind.values();
        java.util.List<QuestTracker.Tracked> rows = new java.util.ArrayList<>();
        for (ClaimHudPayload.TrackedQuest quest : payload.quests()) {
            int kind = quest.kind() & 0xFF;
            if (kind >= kinds.length) continue;
            rows.add(new QuestTracker.Tracked(quest.title(), quest.progress(), quest.target(), kinds[kind],
                    quest.daily(), quest.guild(), quest.contract()));
        }
        return rows;
    }

}
