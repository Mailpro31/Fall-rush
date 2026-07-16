package com.fallrush.client.hud;

import com.fallrush.client.HudState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.util.math.MatrixStack;

/**
 * Rendu du HUD FALL RUSH (section 3) : colonne d'etages a droite, compteur WIN +
 * multiplicateur et chrono centres en haut, zone Title/Subtitle centree. Tout le
 * contenu vient du serveur ; ce rendu ne fait qu'afficher.
 */
public final class HudRenderer {

    private static final int TURQUOISE = 0x40E0D0;
    private static final int GOLD = 0xFFFFD700;
    private static final int BROWN = 0xFF6B4423;
    private static final int LIGHT_BORDER = 0xFFEFFFFF;

    private static final int CASE_W = 14;
    private static final int CASE_H = 8;
    private static final int GAP = 2;
    private static final int MARKER_H = 9;
    private static final int WINDOW_RADIUS = 3;

    private HudRenderer() {}

    public static void render(DrawContext ctx) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null) return;
        if (client.options.hudHidden) return;
        HudState s = HudState.INSTANCE;
        if (!s.hasData) return;

        TextRenderer tr = client.textRenderer;
        int sw = client.getWindow().getScaledWidth();
        int sh = client.getWindow().getScaledHeight();

        drawFloorColumn(ctx, sw, sh, s);
        drawWin(ctx, tr, sw, 4, 1.4f, s);
        drawChrono(ctx, tr, sw, 22, 1.15f, s);
        if (s.nextRoundSeconds >= 0) {
            drawScaledCentered(ctx, tr, "Prochaine manche dans " + s.nextRoundSeconds + "s",
                    sw / 2, 38, 0xFFFFFF55, 1.0f);
        }
        drawNotification(ctx, tr, sw, sh, s);
    }

    // --- Colonne d'etages (section 3) ---

    private static void drawFloorColumn(DrawContext ctx, int sw, int sh, HudState s) {
        int total = Math.max(1, s.floorTotal);
        int current = Math.max(0, Math.min(total - 1, s.floorCurrent));

        int hi = Math.min(total - 1, current + WINDOW_RADIUS);
        int lo = Math.max(0, current - WINDOW_RADIUS);
        int rows = hi - lo + 1;

        int x = sw - CASE_W - 6;
        int columnHeight = MARKER_H + GAP + rows * (CASE_H + GAP) + MARKER_H;
        int y = (sh - columnHeight) / 2;

        // Couronne (sommet / objectif final).
        drawCrown(ctx, x, y, CASE_W);
        y += MARKER_H + GAP;

        // Cases d'etage, du plus haut au plus bas.
        for (int f = hi; f >= lo; f--) {
            int distance = Math.abs(f - current);
            if (f == current) {
                ctx.fill(x - 1, y - 1, x + CASE_W + 1, y + CASE_H + 1, LIGHT_BORDER);
                ctx.fill(x, y, x + CASE_W, y + CASE_H, 0xFF000000 | TURQUOISE);
            } else {
                int alpha = Math.max(40, 235 - distance * 55);
                ctx.fill(x, y, x + CASE_W, y + CASE_H, (alpha << 24) | TURQUOISE);
            }
            y += CASE_H + GAP;
        }

        // Caca (base / zone d'elimination = le sol).
        drawPoop(ctx, x, y, CASE_W);
    }

    private static void drawCrown(DrawContext ctx, int x, int y, int w) {
        ctx.fill(x, y + 4, x + w, y + MARKER_H, GOLD);          // bandeau
        ctx.fill(x, y, x + 3, y + 4, GOLD);                     // pointe gauche
        ctx.fill(x + w / 2 - 1, y, x + w / 2 + 2, y + 4, GOLD); // pointe centre
        ctx.fill(x + w - 3, y, x + w, y + 4, GOLD);             // pointe droite
    }

    private static void drawPoop(DrawContext ctx, int x, int y, int w) {
        ctx.fill(x + 1, y + 4, x + w - 1, y + MARKER_H, BROWN); // base large
        ctx.fill(x + 3, y + 1, x + w - 3, y + 4, BROWN);        // etage
        ctx.fill(x + w / 2 - 2, y - 1, x + w / 2 + 2, y + 1, BROWN); // pointe
    }

    // --- Compteur WIN + multiplicateur (section 3) ---

    private static void drawWin(DrawContext ctx, TextRenderer tr, int sw, int y, float scale, HudState s) {
        String winStr = "WIN : " + s.winValue + "/" + s.winObjective;
        String multiStr = multiSuffix(s);

        MatrixStack m = ctx.getMatrices();
        m.push();
        m.scale(scale, scale, 1f);
        int wWin = tr.getWidth(winStr);
        int wMulti = tr.getWidth(multiStr);
        int cx = Math.round((sw / 2f) / scale);
        int lx = cx - (wWin + wMulti) / 2;
        int ly = Math.round(y / scale);
        drawOutlined(ctx, tr, winStr, lx, ly, s.winColor);
        if (!multiStr.isEmpty()) {
            drawOutlined(ctx, tr, multiStr, lx + wWin, ly, 0xFFFFFFFF);
        }
        m.pop();
    }

    private static String multiSuffix(HudState s) {
        if (s.multiState == HudState.MULTI_TIMED) {
            return " / x" + s.multiplier + " : " + s.multiSeconds + "s";
        }
        if (s.multiState == HudState.MULTI_INFINITE) {
            return " / x" + s.multiplier;
        }
        return "";
    }

    // --- Chrono (section 3) ---

    private static void drawChrono(DrawContext ctx, TextRenderer tr, int sw, int y, float scale, HudState s) {
        int m = Math.max(0, s.timerSeconds) / 60;
        int sec = Math.max(0, s.timerSeconds) % 60;
        String time = m + ":" + (sec < 10 ? "0" + sec : String.valueOf(sec));
        if (s.timerPaused) time += "  PAUSE";
        int color = s.timerFrozen ? 0xFFAAAAAA : 0xFFFFFFFF;
        drawScaledCentered(ctx, tr, time, sw / 2, y, color, scale);
    }

    // --- Zone Title/Subtitle (section 3) ---

    private static void drawNotification(DrawContext ctx, TextRenderer tr, int sw, int sh, HudState s) {
        long now = System.currentTimeMillis();
        Notif n = s.notifications.poll(now);
        if (n == null) return;
        float a = s.notifications.alpha(now);
        int alpha = Math.max(0, Math.min(255, Math.round(a * 255)));
        if (alpha <= 0) return;

        int baseY = Math.round(sh * 0.30f);
        boolean hasTitle = n.title() != null && !n.title().isEmpty();
        if (hasTitle) {
            drawScaledCentered(ctx, tr, n.title(), sw / 2, baseY, applyAlpha(n.titleColor(), alpha), 3.0f);
        }
        if (n.subtitle() != null && !n.subtitle().isEmpty()) {
            int subY = hasTitle ? baseY + Math.round(9 * 3.0f) + 6 : baseY;
            drawScaledCentered(ctx, tr, n.subtitle(), sw / 2, subY, applyAlpha(n.subtitleColor(), alpha), 1.6f);
        }
    }

    // --- Helpers de dessin ---

    private static void drawScaledCentered(DrawContext ctx, TextRenderer tr, String text,
                                           int cx, int y, int color, float scale) {
        if (text == null || text.isEmpty()) return;
        MatrixStack m = ctx.getMatrices();
        m.push();
        m.scale(scale, scale, 1f);
        int w = tr.getWidth(text);
        int lx = Math.round(cx / scale) - w / 2;
        int ly = Math.round(y / scale);
        drawOutlined(ctx, tr, text, lx, ly, color);
        m.pop();
    }

    /** Texte avec contour noir epais (meme alpha que la couleur). */
    private static void drawOutlined(DrawContext ctx, TextRenderer tr, String text, int x, int y, int color) {
        int alpha = (color >>> 24) & 0xFF;
        int outline = alpha << 24; // noir a alpha equivalent
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                if (dx != 0 || dy != 0) {
                    ctx.drawText(tr, text, x + dx, y + dy, outline, false);
                }
            }
        }
        ctx.drawText(tr, text, x, y, color, false);
    }

    private static int applyAlpha(int color, int alpha) {
        return (alpha << 24) | (color & 0xFFFFFF);
    }
}
