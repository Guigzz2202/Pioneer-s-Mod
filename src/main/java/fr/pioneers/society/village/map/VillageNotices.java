package fr.pioneers.society.village.map;

import fr.pioneers.core.profile.RpActions;
import fr.pioneers.core.profile.RpNet;
import fr.pioneers.society.village.hall.PlayerVillages;
import fr.pioneers.society.village.hall.VillageAccess;
import java.util.Locale;
import javax.annotation.Nullable;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * 1.1.0 (lot 11) : ANNONCES du village (specification phase 2, Gestion et automatisation) : naissance, arrivee, depart, mort, niveau gagne
 * par un bloc metier, penurie. Une annonce part en bulle (toast) aux joueurs en ligne qui gerent le village (fondateur, chef de clan,
 * membres qui ont le droit de gerer), si sa sorte est cochee a l'Hotel de ville ({@code VillageSettings.notices}).
 */
public final class VillageNotices {

    public enum Kind {
        BIRTH, ARRIVAL, DEPARTURE, DEATH, LEVEL, SHORTAGE,
        //1.1.0 (lot 14) : en fin de liste (bits sauves)
        FESTIVAL;

        public String id() {
            return name().toLowerCase(Locale.ROOT);
        }

        public int bit() {
            return 1 << ordinal();
        }
    }

    /** Toutes les sortes cochees (reglage par defaut). */
    public static final int ALL = (1 << Kind.values().length) - 1;

    private VillageNotices() {
    }

    public static void notify(MinecraftServer server, @Nullable PlayerVillages.Village v, Kind kind, Component text) {
        if (v == null || (v.settings.notices & kind.bit()) == 0) {
            return;
        }
        CompoundTag t = new CompoundTag();
        t.putString("kind", "village");
        t.putString("notice", kind.id());
        t.putString("text", Component.Serializer.toJson(Component.translatable("village.pioneers.notice.prefix", v.displayName()).append(" ")
              .append(text)));
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (p.getUUID().equals(v.founder) || VillageAccess.manage(server, p.getUUID(), v)) {
                RpNet.send(p, RpActions.TOAST, t);
            }
        }
    }
}
