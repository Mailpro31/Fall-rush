package com.fallrush.client;

import com.fallrush.client.hud.HudRenderer;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;

/**
 * Point d'entree client du mod HUD FALL RUSH.
 *
 * <p>Enregistre le type de payload {@code fallrush:hud}, le recepteur des paquets
 * serveur -> client, un handshake de resynchronisation a la connexion, et le
 * rendu du HUD. Le client ne calcule jamais l'etat du jeu : il decode et
 * affiche (section 3 du cahier des charges).</p>
 */
public final class FallRushClient implements ClientModInitializer {

    @Override
    public void onInitializeClient() {
        // Type de payload dans les deux sens (S2C pour l'etat, C2S pour le handshake).
        PayloadTypeRegistry.playS2C().register(HudPayload.ID, HudPayload.CODEC);
        PayloadTypeRegistry.playC2S().register(HudPayload.ID, HudPayload.CODEC);

        // Reception des paquets d'etat : traitement sur le thread client.
        ClientPlayNetworking.registerGlobalReceiver(HudPayload.ID, (payload, context) ->
                context.client().execute(() -> HudState.INSTANCE.handle(payload.data())));

        // A la connexion : reset local + demande de resynchronisation complete.
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            HudState.INSTANCE.reset();
            if (ClientPlayNetworking.canSend(HudPayload.ID)) {
                ClientPlayNetworking.send(new HudPayload(new byte[]{0}));
            }
        });

        // A la deconnexion : on masque le HUD tant qu'aucune donnee n'est recue.
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> HudState.INSTANCE.reset());

        // Rendu du HUD chaque frame.
        HudRenderCallback.EVENT.register((drawContext, tickCounter) -> HudRenderer.render(drawContext));
    }
}
