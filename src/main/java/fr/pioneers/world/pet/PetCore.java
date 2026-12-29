package fr.pioneers.world.pet;

import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import org.jetbrains.annotations.Nullable;

/** Code commun des chiens et des chats de race : petits, et remise aux valeurs du jeu des betes d'avant la 1.0.7. */
public final class PetCore {

    private PetCore() {
    }

    /** Donnees d'avant la 1.0.7 (mode, niche, aptitudes) : lues une fois puis plus jamais ecrites. */
    public static final String OLD_DATA = "PioneersPet";

    /** Une bete d'avant la 1.0.7 gardait dans ses attributs les aptitudes de sa race : elle retrouve ceux du loup ou du chat du jeu. */
    static void vanillaStats(Pet p, CompoundTag tag) {
        if (!tag.contains(OLD_DATA)) {
            return;
        }
        TamableAnimal a = p.self();
        if (p.isCat()) {
            base(a, Attributes.ATTACK_DAMAGE, 3);
        } else {
            base(a, Attributes.MOVEMENT_SPEED, 0.3);
            base(a, Attributes.MAX_HEALTH, a.isTame() ? 20 : 8);
            base(a, Attributes.ATTACK_DAMAGE, a.isTame() ? 4 : 2);
            a.setHealth(Math.min(a.getHealth(), a.getMaxHealth()));
        }
    }

    private static void base(LivingEntity e, Attribute attr, double v) {
        AttributeInstance i = e.getAttribute(attr);
        if (i != null) {
            i.setBaseValue(v);
        }
    }

    /** Race du petit : celle des parents, ou l'une des deux. */
    static int childBreed(Pet a, @Nullable Object mate, boolean first) {
        return first || !(mate instanceof Pet m) || m.isCat() != a.isCat() ? a.breed() : m.breed();
    }

    /** Proprietaire repris du parent apprivoise (comme le jeu). */
    static void adopt(TamableAnimal parent, TamableAnimal child) {
        UUID owner = parent.getOwnerUUID();
        if (owner != null) {
            child.setOwnerUUID(owner);
            child.setTame(true);
        }
    }
}
