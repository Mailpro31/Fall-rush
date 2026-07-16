package com.fallrush.mob;

import org.bukkit.entity.Blaze;
import org.bukkit.entity.Creeper;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Skeleton;
import org.bukkit.entity.Warden;
import org.bukkit.entity.Zombie;

/** Types de mobs spawnables par commande (section 4). */
public enum MobType {
    CREEPER(Creeper.class),
    ZOMBIE(Zombie.class),
    SKELETON(Skeleton.class),
    WARDEN(Warden.class),
    BLAZE(Blaze.class);

    public final Class<? extends LivingEntity> clazz;

    MobType(Class<? extends LivingEntity> clazz) {
        this.clazz = clazz;
    }
}
