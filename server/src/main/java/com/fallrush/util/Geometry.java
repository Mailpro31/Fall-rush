package com.fallrush.util;

import java.util.ArrayList;
import java.util.List;

/**
 * Geometrie du disque des plateformes (section 10) : 16 <= x^2+z^2 <= 121.
 *
 * <p>Les offsets relatifs (dx, dz) au centre sont calcules une fois puis
 * reutilises pour toutes les plateformes (memes coordonnees a chaque partie —
 * "generation identique").</p>
 */
public final class Geometry {

    private Geometry() {}

    /** Offset entier relatif au centre de la plateforme. */
    public record Offset(int dx, int dz) {}

    /**
     * Calcule les cellules du disque : innerR^2 <= dx^2+dz^2 <= outerR^2.
     * Avec inner=4, outer=11 -> 16 <= r^2 <= 121 (332 blocs, section 10).
     */
    public static List<Offset> disk(int innerRadius, int outerRadius) {
        int inner2 = innerRadius * innerRadius;
        int outer2 = outerRadius * outerRadius;
        List<Offset> cells = new ArrayList<>();
        for (int dx = -outerRadius; dx <= outerRadius; dx++) {
            for (int dz = -outerRadius; dz <= outerRadius; dz++) {
                int r2 = dx * dx + dz * dz;
                if (r2 >= inner2 && r2 <= outer2) {
                    cells.add(new Offset(dx, dz));
                }
            }
        }
        return cells;
    }
}
