package com.fallrush.notify;

/**
 * Table de classification et sons par commande (section 8).
 *
 * <p>{@code subtitle} = nom de l'action affiche ; {@code positive} pilote la
 * couleur (vert si positif, rouge si negatif) ; {@code sound} est la cle
 * vanilla du son (indicative).</p>
 */
public enum Action {
    CREEPER("CREEPER", false, "entity.creeper.primed"),
    ZOMBIE("ZOMBIE", false, "entity.zombie.ambient"),
    TOILE("TOILE", false, "block.web.place"),
    TNT("TNT", false, "entity.tnt.primed"),
    ADD_BLOCK("+1 BLOC", true, "block.stone.place"),
    ICE("ICE PLATEFORME", false, "block.snow.place"),
    SQUELETTE("SQUELETTE", false, "entity.skeleton.ambient"),
    SWORD("SWORD", true, "item.armor.equip_iron"),
    JETPACK("JETPACK", true, "entity.firework_rocket.launch"),
    FIRE("FIRE BLOC", false, "block.fire.ambient"),
    WARDEN("WARDEN", false, "entity.warden.roar"),
    BLAZE("BLAZE", false, "entity.blaze.shoot"),
    PLATFORM_ADD("PLATEFORME +1", true, "entity.player.levelup"),
    PLATFORM_REMOVE("PLATEFORME -1", false, "block.anvil.land"),
    REPAIR_ALL("REPARATION", true, "entity.player.levelup"),
    FREEZE("FREEZE", true, "entity.player.hurt_freeze"),
    KILL_MOBS("ERADICATION", true, "ui.toast.challenge_complete");

    public final String subtitle;
    public final boolean positive;
    public final String sound;

    Action(String subtitle, boolean positive, String sound) {
        this.subtitle = subtitle;
        this.positive = positive;
        this.sound = sound;
    }
}
