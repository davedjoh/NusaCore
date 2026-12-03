package com.dave.nusacore.client;

import com.dave.nusacore.core.message.PanelText;
import com.dave.nusacore.core.panel.PanelAction;
import com.dave.nusacore.core.panel.PanelPage;
import com.dave.nusacore.core.ui.MenuLayout;
import com.dave.nusacore.network.PanelPayload;
import com.dave.nusacore.network.PanelProtocol;
import net.minecraft.SharedConstants;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ClaimPanelClickTest {
    private static final PanelPayload.Claim CLAIM =
            new PanelPayload.Claim("minecraft:overworld", -16, 24, -1, 39, 0, 0, false);
    private static final PanelPayload.Claim OTHER =
            new PanelPayload.Claim("minecraft:overworld", 24, 24, 35, 35, 0, 0, false);

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void releaseUsesTheDrawnButtonAndSendsOnlyAfterConfirmation() {
        var view = new View(640, 360, CLAIM);
        view.draw();
        view.click(String.format(PanelText.CLAIMS_AREA, 16, 16));
        view.draw();
        view.click(PanelText.CLAIMS_RELEASE);

        verifyNoInteractions(view.actions);
        view.draw();
        view.click(PanelText.CLAIMS_RELEASE_CONFIRM);
        view.click(PanelText.CLAIMS_RELEASE_CONFIRM); // A second mouse event before the next frame sees the same hitbox.
        verify(view.actions).panel(PanelAction.CLAIM_RELEASE, "minecraft:overworld|-16|24|-1|39");
        verifyNoMoreInteractions(view.actions);
    }

    @Test
    void trustButtonOpensTheFormInsteadOfCollapsingTheClaim() {
        var view = new View(640, 360, CLAIM);
        view.draw();
        view.click(String.format(PanelText.CLAIMS_AREA, 16, 16));
        view.draw();
        view.click(PanelText.CLAIMS_TRUST_ADD);

        assertTrue(view.pages.formOpen());
        assertEquals(PanelAction.CLAIM_TRUST, view.pages.formAction());
        assertEquals("minecraft:overworld|-16|24|-1|39|", view.pages.formTarget());
        verifyNoInteractions(view.actions);
    }

    @Test
    void theBottomVisibleClaimCanStillBeReleasedInACompactWindow() {
        var view = new View(320, 240, CLAIM, OTHER);
        view.draw();
        view.click(String.format(PanelText.CLAIMS_AREA, 12, 12));
        view.draw();
        view.click(PanelText.CLAIMS_RELEASE);
        view.draw();
        view.click(PanelText.CLAIMS_RELEASE_CONFIRM);

        verify(view.actions).panel(PanelAction.CLAIM_RELEASE, "minecraft:overworld|24|24|35|35");
        verifyNoMoreInteractions(view.actions);
    }

    private static final class View {
        private record TextPoint(int x, int y) { }

        private final PanelPages pages = new PanelPages();
        private final PanelPages.Actions actions = mock(PanelPages.Actions.class);
        private final GuiGraphics graphics = mock(GuiGraphics.class);
        private final Font font = mock(Font.class);
        private final Map<String, TextPoint> drawnText = new HashMap<>();
        private final MenuLayout layout;
        private final PanelPayload payload;

        View(int width, int height, PanelPayload.Claim... claims) {
            layout = MenuLayout.at(width, height);
            payload = new PanelPayload(PanelProtocol.PROTOCOL_VERSION, 1, 1, (byte) PanelPage.CLAIMS.ordinal(),
                    PanelPayload.READY, PanelPayload.Guild.empty(), PanelPayload.Quest.empty(), PanelPayload.Tax.empty(),
                    new PanelPayload.Claims(256, 256, 5, true, 0, false, 0, List.of(claims)));
            pages.actions(actions);
            when(font.width(anyString())).thenAnswer(call -> call.getArgument(0, String.class).length() * 4);
            when(graphics.drawString(eq(font), anyString(), anyInt(), anyInt(), anyInt(), eq(false)))
                    .thenAnswer(call -> {
                        drawnText.put(call.getArgument(1), new TextPoint(call.getArgument(2), call.getArgument(3)));
                        return 0;
                    });
        }

        void draw() {
            drawnText.clear();
            pages.draw(graphics, font, layout, payload, 0, 0);
        }

        void click(String label) {
            TextPoint point = drawnText.get(label);
            assertNotNull(point, "Not drawn: " + label + "; drawn: " + drawnText.keySet());
            assertTrue(pages.click(point.x() + 1, point.y() + 1), "Not clickable: " + label);
        }
    }
}
