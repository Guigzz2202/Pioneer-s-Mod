package fr.pioneers.society.habitant;

import java.util.Locale;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * 1.1.0 (lot 1) : role d'un habitant d'un village sauvage, tire de son metier vanilla (specification, section Villages sauvages) :
 * fermier, berger, boucher = Fermier ; pecheur = Pecheur ; macon = Carrier ; sans metier et niais = sans emploi ; tous les autres = Marchand.
 * Au lot 1 le role ne change que l'affichage : tous les habitants qui ont un metier echangent encore (le lot 8 reserve l'echange aux
 * Marchands). Un metier d'un autre mod = Marchand (ses villageois ne sont pas convertis, H12).
 */
public enum HabitantRole {
    FARMER, FISHER, QUARRYMAN, MERCHANT, UNEMPLOYED;

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static HabitantRole of(VillagerProfession p) {
        if (p == VillagerProfession.NONE || p == VillagerProfession.NITWIT) {
            return UNEMPLOYED;
        }
        if (p == VillagerProfession.FARMER || p == VillagerProfession.SHEPHERD || p == VillagerProfession.BUTCHER) {
            return FARMER;
        }
        if (p == VillagerProfession.FISHERMAN) {
            return FISHER;
        }
        if (p == VillagerProfession.MASON) {
            return QUARRYMAN;
        }
        return MERCHANT;
    }

    /** Metier d'un autre mod (espace de noms different de minecraft). */
    public static boolean foreign(VillagerProfession p) {
        var key = ForgeRegistries.VILLAGER_PROFESSIONS.getKey(p);
        return key != null && !"minecraft".equals(key.getNamespace());
    }
}
