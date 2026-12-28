package fr.pioneers.society.village.parcel;

import fr.pioneers.Pioneers;
import fr.pioneers.society.village.hall.PlayerVillages;
import fr.pioneers.society.village.job.JobTile;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.jetbrains.annotations.NotNull;

/**
 * 1.1.0 (lot 2) : les PARCELLES d'une dimension (sauvegarde du monde). Index par chunk (une parcelle est inscrite dans chaque chunk qu'elle
 * couvre) ; aucun balayage : les blocs metier et de zone s'inscrivent a la pose ({@link #register}), les lits sont recomptes par les points
 * d'interet quand un lit est pose ou casse dans la parcelle (au tick suivant).
 */
@Mod.EventBusSubscriber(modid = Pioneers.MODID)
public final class ParcelData extends SavedData {

    public static final String NAME = "pioneers_parcels";

    private final Map<Integer, Parcel> parcels = new LinkedHashMap<>();
    private final Map<Long, IntArrayList> index = new HashMap<>();
    private int nextId = 1;
    private static final Map<ServerLevel, Set<Integer>> BED_RECOUNT = new HashMap<>();

    public static ParcelData get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(ParcelData::load, ParcelData::new, NAME);
    }

    public Collection<Parcel> all() {
        return parcels.values();
    }

    public Map<Integer, Parcel> map() {
        return parcels;
    }

    @Nullable
    public Parcel get(int id) {
        return parcels.get(id);
    }

    /** Parcelle la plus petite qui contient ce point (le Puits avant sa Mine), ou null. */
    @Nullable
    public Parcel at(BlockPos pos) {
        IntArrayList ids = index.get(ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4));
        if (ids == null) {
            return null;
        }
        Parcel best = null;
        for (int i = 0; i < ids.size(); i++) {
            Parcel p = parcels.get(ids.getInt(i));
            if (p != null && p.contains(pos) && (best == null || p.volume() < best.volume())) {
                best = p;
            }
        }
        return best;
    }

    /** Parcelles qui touchent ce volume au sol (pour les chevauchements), sans doublon. */
    public List<Parcel> touching(Parcel q) {
        Set<Integer> seen = new HashSet<>();
        List<Parcel> out = new ArrayList<>();
        for (int cx = q.x0 >> 4; cx <= q.x1 >> 4; cx++) {
            for (int cz = q.z0 >> 4; cz <= q.z1 >> 4; cz++) {
                IntArrayList ids = index.get(ChunkPos.asLong(cx, cz));
                if (ids == null) {
                    continue;
                }
                for (int i = 0; i < ids.size(); i++) {
                    int id = ids.getInt(i);
                    Parcel p = parcels.get(id);
                    if (p != null && id != q.id && seen.add(id) && p.overlaps(q)) {
                        out.add(p);
                    }
                }
            }
        }
        return out;
    }

    /** 1.1.0 (lot 18) : parcelle ou ce bloc est inscrit, ou null. */
    @Nullable
    public Parcel owner(BlockPos pos) {
        IntArrayList ids = index.get(ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4));
        for (int i = 0; ids != null && i < ids.size(); i++) {
            Parcel p = parcels.get(ids.getInt(i));
            if (p != null && p.blocks.containsKey(pos)) {
                return p;
            }
        }
        return null;
    }

    public List<Parcel> of(UUID village) {
        List<Parcel> out = new ArrayList<>();
        for (Parcel p : parcels.values()) {
            if (p.village.equals(village)) {
                out.add(p);
            }
        }
        return out;
    }

    public List<Parcel> near(BlockPos pos, int radius) {
        List<Parcel> out = new ArrayList<>();
        for (Parcel p : parcels.values()) {
            if (Math.abs(p.center().getX() - pos.getX()) <= radius + p.width() / 2 && Math.abs(p.center().getZ() - pos.getZ()) <= radius + p.depth() / 2) {
                out.add(p);
            }
        }
        return out;
    }

    public Parcel add(UUID village, int x0, int y0, int z0, int x1, int y1, int z1, int base) {
        Parcel p = new Parcel(nextId++, village, x0, y0, z0, x1, y1, z1, base);
        parcels.put(p.id, p);
        indexAdd(p);
        setDirty();
        return p;
    }

    public void remove(Parcel p) {
        parcels.remove(p.id);
        for (IntArrayList l : index.values()) {
            l.rem(p.id);
        }
        for (Parcel o : parcels.values()) {
            if (o.attached == p.id) {
                o.attached = -1;
            }
        }
        setDirty();
    }

    /** Une parcelle a change de taille au sol : reindexer. */
    public void reindex(Parcel p) {
        for (IntArrayList l : index.values()) {
            l.rem(p.id);
        }
        indexAdd(p);
        setDirty();
    }

    private void indexAdd(Parcel p) {
        for (int cx = p.x0 >> 4; cx <= p.x1 >> 4; cx++) {
            for (int cz = p.z0 >> 4; cz <= p.z1 >> 4; cz++) {
                index.computeIfAbsent(ChunkPos.asLong(cx, cz), k -> new IntArrayList()).add(p.id);
            }
        }
    }

    /** Lits de la parcelle, par les points d'interet (tete des lits). */
    public static int countBeds(ServerLevel level, Parcel p) {
        int r = Math.max(p.width(), p.depth()) / 2 + 2;
        return (int) level.getPoiManager().getInRange(t -> t.is(PoiTypes.HOME), p.center(), r, PoiManager.Occupancy.ANY)
              .filter(rec -> p.contains(rec.getPos())).count();
    }

    // ------------------------------------------------------------------ blocs inscrits (blocs metier, blocs de zone)

    /** Un bloc metier ou de zone pose : il s'inscrit dans la parcelle qui le contient (et elle change de type). */
    public static void register(ServerLevel level, BlockPos pos, String id) {
        ParcelData d = get(level);
        Parcel p = d.at(pos);
        if (p != null && !id.equals(p.blocks.get(pos))) {
            p.blocks.put(pos.immutable(), id);
            ParcelLogic.typeChanged(level, d, p);
            d.setDirty();
        }
    }

    public static void unregister(ServerLevel level, BlockPos pos) {
        ParcelData d = get(level);
        Parcel p = d.owner(pos);
        if (p != null && p.blocks.remove(pos) != null) {
            if (p.auto && p.blocks.isEmpty() && p.name.isEmpty()) {
                //1.1.0 (lot 18) : tracee avec le bloc, elle part avec lui (des lits dedans : elle reste une Maison)
                p.beds = countBeds(level, p);
                if (p.beds == 0) {
                    d.remove(p);
                    return;
                }
            }
            ParcelLogic.typeChanged(level, d, p);
            d.setDirty();
        }
    }

    @SubscribeEvent
    public static void onPlace(BlockEvent.EntityPlaceEvent event) {
        if (event.getLevel() instanceof ServerLevel sl && event.getPlacedBlock().getBlock() instanceof BedBlock) {
            bedChanged(sl, event.getPos());
        }
        if (event.getLevel() instanceof ServerLevel sl && event.getPlacedBlock().is(JobTile.CONTAINER)) {
            JobTile t = storageChanged(sl, event.getPos());
            //1.1.0 (lot 18) : le coffre pose dit a quel stockage il sert
            if (t != null && event.getEntity() instanceof ServerPlayer p) {
                p.displayClientMessage(Component.translatable("parcel.pioneers.msg.storage", t.getBlockState().getBlock().getName()), true);
            }
        }
    }

    /** Un conteneur pose ou casse : le bloc metier de sa parcelle (ou du batiment de sa parcelle de travail) relit son stockage. */
    @Nullable
    private static JobTile storageChanged(ServerLevel level, BlockPos pos) {
        ParcelData d = get(level);
        Parcel p = d.at(pos);
        Parcel b = p == null || p.jobBlock() != null ? p : d.get(p.attached);
        if (b != null && b.jobBlock() != null && level.isLoaded(b.jobBlock()) && level.getBlockEntity(b.jobBlock()) instanceof JobTile t) {
            t.rereadStorage();
            return t;
        }
        return null;
    }

    @SubscribeEvent
    public static void onBreak(BlockEvent.BreakEvent event) {
        if (event.getLevel() instanceof ServerLevel sl && event.getState().getBlock() instanceof BedBlock) {
            bedChanged(sl, event.getPos());
        }
        if (event.getLevel() instanceof ServerLevel sl && event.getState().is(JobTile.CONTAINER)) {
            storageChanged(sl, event.getPos());
        }
    }

    private static void bedChanged(ServerLevel level, BlockPos pos) {
        Parcel p = get(level).at(pos);
        if (p != null) {
            BED_RECOUNT.computeIfAbsent(level, k -> new HashSet<>()).add(p.id);
        }
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || BED_RECOUNT.isEmpty()) {
            return;
        }
        for (Map.Entry<ServerLevel, Set<Integer>> e : BED_RECOUNT.entrySet()) {
            ParcelData d = get(e.getKey());
            for (int id : e.getValue()) {
                Parcel p = d.get(id);
                if (p != null) {
                    p.beds = countBeds(e.getKey(), p);
                    d.setDirty();
                }
            }
        }
        BED_RECOUNT.clear();
    }

    // ------------------------------------------------------------------ sauvegarde

    public static ParcelData load(CompoundTag tag) {
        ParcelData d = new ParcelData();
        d.nextId = Math.max(1, tag.getInt("next"));
        for (Tag x : tag.getList("parcels", Tag.TAG_COMPOUND)) {
            Parcel p = Parcel.load((CompoundTag) x);
            d.parcels.put(p.id, p);
            d.indexAdd(p);
            d.nextId = Math.max(d.nextId, p.id + 1);
        }
        return d;
    }

    @Override
    public @NotNull CompoundTag save(@NotNull CompoundTag tag) {
        tag.putInt("next", nextId);
        ListTag l = new ListTag();
        for (Parcel p : parcels.values()) {
            l.add(p.save());
        }
        tag.put("parcels", l);
        return tag;
    }

    /** Village (de joueur) auquel appartient la parcelle, s'il existe encore. */
    @Nullable
    public static PlayerVillages.Village village(ServerLevel level, Parcel p) {
        return PlayerVillages.get(level.getServer()).of(p.village);
    }
}
