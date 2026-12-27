package fr.pioneers.society.village.client;

import fr.pioneers.core.profile.RpActions;
import fr.pioneers.core.profile.RpNet;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;

/**
 * 1.1.0 (lot 11) : vue du village recue du serveur ({@code VILLAGE_MAP}), gardee pour le calque Village de la minimap et l'onglet Village
 * du Carnet ; le plan ({@link VillageMapScreen}) garde sa propre vue complete. Les demandes sont espacees : vue legere toutes les 10 s au
 * plus (60 s quand le joueur n'a pas de village), vue complete a la demande du plan ou du Carnet.
 */
public final class VillageMapData {

    @Nullable
    private static CompoundTag view;
    private static int version;
    private static boolean none;
    private static long nextLight, nextFull;

    private VillageMapData() {
    }

    static void receive(CompoundTag t) {
        if (t.getBoolean("none")) {
            view = null;
            none = true;
        } else {
            view = t;
            none = false;
        }
        version++;
        if (Minecraft.getInstance().screen instanceof VillageMapScreen s) {
            s.read(t);
        }
    }

    /** Derniere vue recue (legere ou complete), ou null. */
    @Nullable
    public static CompoundTag view() {
        return view;
    }

    /** Change a chaque vue recue. */
    public static int version() {
        return version;
    }

    /** Le serveur a repondu que le joueur n'a aucun village. */
    public static boolean none() {
        return none;
    }

    public static void ask(boolean full, @Nullable UUID founder) {
        CompoundTag t = new CompoundTag();
        t.putBoolean("full", full);
        if (founder != null) {
            t.putUUID("founder", founder);
        }
        RpNet.toServer(RpActions.VILLAGE_MAP_REQUEST, t);
    }

    /** Vue legere pour la minimap : au plus toutes les 10 s (60 s sans village). */
    public static void light() {
        long now = Util.getMillis();
        if (now < nextLight) {
            return;
        }
        nextLight = now + (none ? 60000 : 10000);
        ask(false, null);
    }

    /** Vue complete pour le Carnet : au plus toutes les 5 s. */
    public static void full() {
        long now = Util.getMillis();
        if (now < nextFull) {
            return;
        }
        nextFull = now + 5000;
        nextLight = now + 10000;
        ask(true, null);
    }
}
