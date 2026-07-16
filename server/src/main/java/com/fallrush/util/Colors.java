package com.fallrush.util;

/**
 * Couleurs ARGB (alpha opaque) reprises telles quelles du cahier des charges
 * (sections 3 et 8). Transmises au client dans les paquets ; le client se
 * contente de les appliquer.
 */
public final class Colors {

    private Colors() {}

    public static final int OPAQUE = 0xFF000000;

    // Win (section 3)
    public static final int WIN_NEGATIVE = 0xFFFF3333; // #FF3333 rouge vif
    public static final int WIN_POSITIVE = 0xFF55FF55; // #55FF55 vert
    public static final int WIN_ZERO     = 0xFFAAAAAA; // #AAAAAA gris
    public static final int WHITE        = 0xFFFFFFFF;

    // Notifications (section 8)
    public static final int SPECTATOR_TITLE = 0xFFFFA500; // #FFA500 orange
    public static final int NEGATIVE        = 0xFFFF5555; // #FF5555 rouge
    public static final int POSITIVE        = 0xFF55FF55; // #55FF55 vert
    public static final int YELLOW          = 0xFFFFFF55; // #FFFF55 jaune (timer de fin)
    public static final int BLUE            = 0xFF5555FF; // #5555FF bleu (subtitle victoire)

    /** Convertit un hex "#RRGGBB" en ARGB opaque. */
    public static int fromHex(String hex) {
        String h = hex.startsWith("#") ? hex.substring(1) : hex;
        return OPAQUE | (Integer.parseInt(h, 16) & 0xFFFFFF);
    }
}
