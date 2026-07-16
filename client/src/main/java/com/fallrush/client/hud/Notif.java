package com.fallrush.client.hud;

/** Une notification Title/Subtitle recue du serveur (section 8). */
public record Notif(String title, int titleColor, String subtitle, int subtitleColor,
                    boolean system, boolean priority) {
}
