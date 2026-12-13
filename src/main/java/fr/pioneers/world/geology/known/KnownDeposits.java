package fr.pioneers.world.geology.known;

import fr.pioneers.Pioneers;
import fr.pioneers.world.geology.Deposits;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.jetbrains.annotations.NotNull;

/**
 * 1.0.7 (Guillaume, 13/12/2026 : « un systeme entier pour la gestion des filons dans la minimap, propre et clair, avec une option de filtre
 * dans la carte ») : FILONS CONNUS de chaque joueur, par dimension (cle = region du gisement, {@link Deposits#regionKey}). Le minerai, le
 * centre, l'etendue et la reserve se relisent dans les tirages ({@link Deposits#region}) : rien d'autre n'est garde. Un filon s'ajoute
 * quand le marteau de prospecteur le nomme ou quand le scanner de gisements le trouve ; le joueur peut l'oublier depuis la carte. Le client
 * recoit la liste de sa dimension ({@link PacketKnownDeposits.Sync}) a la connexion, au changement de dimension, a chaque ajout et a
 * l'ouverture de la carte (reserves a jour). Sauvegarde du monde : donnees {@code pioneers_known_deposits} de l'Overworld.
 */
@Mod.EventBusSubscriber(modid = Pioneers.MODID)
public class KnownDeposits extends SavedData {

    private static final String NAME = "pioneers_known_deposits";
    /** Filons gardes par joueur et par dimension (les plus anciens partent au-dela). */
    public static final int MAX = 1024;

    private final Map<UUID, Map<String, LongLinkedOpenHashSet>> known = new HashMap<>();

    public static KnownDeposits get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(KnownDeposits::load, KnownDeposits::new, NAME);
    }

    private LongLinkedOpenHashSet set(UUID player, String dim) {
        return known.computeIfAbsent(player, k -> new HashMap<>()).computeIfAbsent(dim, k -> new LongLinkedOpenHashSet());
    }

    /** Ajoute ces filons (sans doublon) et envoie la liste au joueur s'il y a du nouveau ; renvoie le nombre de filons nouveaux. */
    public static int discover(ServerPlayer player, ServerLevel level, List<Deposits.Deposit> deposits) {
        if (deposits.isEmpty()) {
            return 0;
        }
        KnownDeposits data = get(level.getServer());
        LongLinkedOpenHashSet set = data.set(player.getUUID(), level.dimension().location().toString());
        int added = 0;
        for (Deposits.Deposit d : deposits) {
            if (d != null && set.add(d.region())) {
                added++;
            }
        }
        if (added > 0) {
            while (set.size() > MAX) {
                set.removeFirstLong();
            }
            data.setDirty();
            sync(player);
        }
        return added;
    }

    /** Oublie ce filon (carte du joueur). */
    public static void forget(ServerPlayer player, long region) {
        KnownDeposits data = get(player.getServer());
        if (data.set(player.getUUID(), player.serverLevel().dimension().location().toString()).remove(region)) {
            data.setDirty();
        }
        sync(player);
    }

    /** Les filons connus du joueur dans sa dimension, relus dans les tirages (minerai, centre, etendue, reserve restante). */
    public static List<PacketKnownDeposits.Entry> entries(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        KnownDeposits data = get(level.getServer());
        List<PacketKnownDeposits.Entry> out = new ArrayList<>();
        Map<String, LongLinkedOpenHashSet> dims = data.known.get(player.getUUID());
        LongLinkedOpenHashSet set = dims == null ? null : dims.get(level.dimension().location().toString());
        if (set == null) {
            return out;
        }
        for (long key : set) {
            Deposits.Deposit d = Deposits.region(level, ChunkPos.getX(key), ChunkPos.getZ(key));
            if (d != null) {
                out.add(new PacketKnownDeposits.Entry(key, d.type().id(), d.centerX(), d.centerZ(), d.radius(), d.left(level), d.reserve()));
            }
        }
        return out;
    }

    public static void sync(ServerPlayer player) {
        PacketKnownDeposits.send(player, new PacketKnownDeposits.Sync(player.serverLevel().dimension().location().toString(), entries(player)));
    }

    public static boolean knows(ServerPlayer player, long region) {
        Map<String, LongLinkedOpenHashSet> dims = get(player.getServer()).known.get(player.getUUID());
        LongLinkedOpenHashSet set = dims == null ? null : dims.get(player.serverLevel().dimension().location().toString());
        return set != null && set.contains(region);
    }

    static KnownDeposits load(CompoundTag tag) {
        KnownDeposits data = new KnownDeposits();
        for (Tag t : tag.getList("players", Tag.TAG_COMPOUND)) {
            CompoundTag p = (CompoundTag) t;
            UUID id = p.getUUID("id");
            for (Tag u : p.getList("dims", Tag.TAG_COMPOUND)) {
                CompoundTag d = (CompoundTag) u;
                LongLinkedOpenHashSet set = data.set(id, d.getString("dim"));
                for (long r : d.getLongArray("regions")) {
                    set.add(r);
                }
            }
        }
        return data;
    }

    @NotNull
    @Override
    public CompoundTag save(@NotNull CompoundTag tag) {
        ListTag players = new ListTag();
        known.forEach((id, dims) -> {
            CompoundTag p = new CompoundTag();
            p.putUUID("id", id);
            ListTag list = new ListTag();
            dims.forEach((dim, set) -> {
                if (!set.isEmpty()) {
                    CompoundTag d = new CompoundTag();
                    d.putString("dim", dim);
                    d.putLongArray("regions", set.toLongArray());
                    list.add(d);
                }
            });
            p.put("dims", list);
            players.add(p);
        });
        tag.put("players", players);
        return tag;
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            sync(player);
        }
    }

    @SubscribeEvent
    public static void onChangeDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            sync(player);
        }
    }

    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            sync(player);
        }
    }
}
