package com.fallrush.hud;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;

/**
 * Serialisation des paquets serveur -> client du canal {@code fallrush:hud}.
 *
 * <p>Format binaire big-endian : 1er octet = type de paquet, puis les champs.
 * Le client (mod Fabric) ne calcule jamais rien lui-meme (section 3) : il
 * decode et affiche.</p>
 */
public final class Packets {

    public static final String CHANNEL = "fallrush:hud";

    // Types de paquets
    public static final byte FLOOR_UPDATE  = 1; // int floorCourant, int total
    public static final byte WIN_UPDATE    = 2; // int valeur, int objectif, int couleurARGB
    public static final byte MULTI_UPDATE  = 3; // int mult, byte etat(0 none/1 timer/2 infini), int secondes
    public static final byte TIMER_UPDATE  = 4; // int secondes, byte flags(bit0 gele, bit1 pause)
    public static final byte NOTIFICATION  = 5; // UTF title, int argb, UTF subtitle, int argb, byte flags
    public static final byte ROUND_STATE   = 6; // byte etat, int nextRoundSeconds(-1 aucun)
    public static final byte CONFIG        = 7; // int minMs, int maxMs, int fadeInMs, int fadeOutMs

    // Etats de manche (paquet ROUND_STATE)
    public static final byte STATE_IDLE        = 0;
    public static final byte STATE_PRE_ROUND   = 1;
    public static final byte STATE_IN_PROGRESS = 2;
    public static final byte STATE_ENDING      = 3;

    // Etats de multiplicateur (paquet MULTI_UPDATE)
    public static final byte MULTI_NONE     = 0;
    public static final byte MULTI_TIMED    = 1;
    public static final byte MULTI_INFINITE = 2;

    // Flags TIMER_UPDATE
    public static final byte TIMER_FROZEN = 0x1;
    public static final byte TIMER_PAUSED = 0x2;

    // Flags NOTIFICATION
    public static final byte NOTIF_SYSTEM   = 0x1; // notification systeme (pas de pseudo)
    public static final byte NOTIF_PRIORITY = 0x2; // purge la file (debut/victoire/defaite)

    private Packets() {}

    private interface Body {
        void write(DataOutputStream out) throws IOException;
    }

    private static byte[] build(byte type, Body body) {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bos)) {
            out.writeByte(type);
            body.write(out);
        } catch (IOException e) {
            throw new UncheckedIOException(e); // ByteArrayOutputStream ne leve jamais
        }
        return bos.toByteArray();
    }

    public static byte[] floor(int current, int total) {
        return build(FLOOR_UPDATE, out -> {
            out.writeInt(current);
            out.writeInt(total);
        });
    }

    public static byte[] win(int value, int objective, int colorArgb) {
        return build(WIN_UPDATE, out -> {
            out.writeInt(value);
            out.writeInt(objective);
            out.writeInt(colorArgb);
        });
    }

    public static byte[] multi(int multiplier, byte state, int seconds) {
        return build(MULTI_UPDATE, out -> {
            out.writeInt(multiplier);
            out.writeByte(state);
            out.writeInt(seconds);
        });
    }

    public static byte[] timer(int seconds, boolean frozen, boolean paused) {
        byte flags = 0;
        if (frozen) flags |= TIMER_FROZEN;
        if (paused) flags |= TIMER_PAUSED;
        final byte f = flags;
        return build(TIMER_UPDATE, out -> {
            out.writeInt(seconds);
            out.writeByte(f);
        });
    }

    public static byte[] notification(String title, int titleArgb,
                                      String subtitle, int subtitleArgb,
                                      boolean system, boolean priority) {
        byte flags = 0;
        if (system) flags |= NOTIF_SYSTEM;
        if (priority) flags |= NOTIF_PRIORITY;
        final byte f = flags;
        return build(NOTIFICATION, out -> {
            out.writeUTF(title == null ? "" : title);
            out.writeInt(titleArgb);
            out.writeUTF(subtitle == null ? "" : subtitle);
            out.writeInt(subtitleArgb);
            out.writeByte(f);
        });
    }

    public static byte[] roundState(byte state, int nextRoundSeconds) {
        return build(ROUND_STATE, out -> {
            out.writeByte(state);
            out.writeInt(nextRoundSeconds);
        });
    }

    public static byte[] config(int minMs, int maxMs, int fadeInMs, int fadeOutMs) {
        return build(CONFIG, out -> {
            out.writeInt(minMs);
            out.writeInt(maxMs);
            out.writeInt(fadeInMs);
            out.writeInt(fadeOutMs);
        });
    }
}
