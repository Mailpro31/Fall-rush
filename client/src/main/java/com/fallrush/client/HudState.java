package com.fallrush.client;

import com.fallrush.client.hud.Notif;
import com.fallrush.client.hud.NotificationQueue;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;

/**
 * Etat du HUD cote client, decode depuis les paquets du serveur. Aucune logique
 * de jeu : on ne fait que stocker ce que le serveur envoie (section 3).
 *
 * <p>Toutes les methodes s'executent sur le thread client (le recepteur reseau
 * poste via {@code client.execute(...)}, le rendu est aussi sur ce thread), donc
 * pas de synchronisation necessaire.</p>
 */
public final class HudState {

    public static final HudState INSTANCE = new HudState();

    // Types de paquets (miroir de com.fallrush.hud.Packets).
    private static final byte FLOOR_UPDATE = 1;
    private static final byte WIN_UPDATE = 2;
    private static final byte MULTI_UPDATE = 3;
    private static final byte TIMER_UPDATE = 4;
    private static final byte NOTIFICATION = 5;
    private static final byte ROUND_STATE = 6;
    private static final byte CONFIG = 7;

    // Etats de multiplicateur.
    public static final int MULTI_NONE = 0;
    public static final int MULTI_TIMED = 1;
    public static final int MULTI_INFINITE = 2;

    // Etats de manche.
    public static final int STATE_IDLE = 0;
    public static final int STATE_PRE_ROUND = 1;
    public static final int STATE_IN_PROGRESS = 2;
    public static final int STATE_ENDING = 3;

    public boolean hasData = false;

    public int floorCurrent = 0;
    public int floorTotal = 5;

    public int winValue = 0;
    public int winObjective = 10;
    public int winColor = 0xFFAAAAAA;

    public int multiplier = 0;
    public int multiState = MULTI_NONE;
    public int multiSeconds = 0;

    public int timerSeconds = 0;
    public boolean timerFrozen = true;
    public boolean timerPaused = false;

    public int roundState = STATE_IDLE;
    public int nextRoundSeconds = -1;

    public final NotificationQueue notifications = new NotificationQueue();

    private HudState() {}

    public void reset() {
        hasData = false;
        notifications.reset();
        roundState = STATE_IDLE;
        nextRoundSeconds = -1;
    }

    /** Decode un paquet recu et met a jour l'etat. */
    public void handle(byte[] bytes) {
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes))) {
            byte type = in.readByte();
            switch (type) {
                case FLOOR_UPDATE -> {
                    floorCurrent = in.readInt();
                    floorTotal = in.readInt();
                    hasData = true;
                }
                case WIN_UPDATE -> {
                    winValue = in.readInt();
                    winObjective = in.readInt();
                    winColor = in.readInt();
                    hasData = true;
                }
                case MULTI_UPDATE -> {
                    multiplier = in.readInt();
                    multiState = in.readByte();
                    multiSeconds = in.readInt();
                    hasData = true;
                }
                case TIMER_UPDATE -> {
                    timerSeconds = in.readInt();
                    byte flags = in.readByte();
                    timerFrozen = (flags & 0x1) != 0;
                    timerPaused = (flags & 0x2) != 0;
                    hasData = true;
                }
                case NOTIFICATION -> {
                    String title = in.readUTF();
                    int titleColor = in.readInt();
                    String subtitle = in.readUTF();
                    int subColor = in.readInt();
                    byte flags = in.readByte();
                    boolean system = (flags & 0x1) != 0;
                    boolean priority = (flags & 0x2) != 0;
                    notifications.enqueue(new Notif(title, titleColor, subtitle, subColor, system, priority));
                    hasData = true;
                }
                case ROUND_STATE -> {
                    roundState = in.readByte();
                    nextRoundSeconds = in.readInt();
                    hasData = true;
                }
                case CONFIG -> {
                    int min = in.readInt();
                    int max = in.readInt();
                    int fadeIn = in.readInt();
                    int fadeOut = in.readInt();
                    notifications.setTiming(min, max, fadeIn, fadeOut);
                }
                default -> { /* type inconnu : ignore */ }
            }
        } catch (IOException ignored) {
            // Paquet malforme : ignore silencieusement (robustesse live).
        }
    }
}
