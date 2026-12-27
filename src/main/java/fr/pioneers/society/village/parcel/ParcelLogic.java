package fr.pioneers.society.village.parcel;

import fr.pioneers.society.village.hall.PlayerVillages;
import java.util.Map;
import java.util.Set;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;

/**
 * 1.1.0 (lot 2) : ce qui se passe quand une parcelle nait, change de type ou disparait (regles du monde autour de {@link ParcelRules}) :
 * chunks du village, chevauchements, hauteurs par defaut du type, rattachement des parcelles de travail au batiment compatible le plus
 * proche (48 blocs), liste envoyee au client pour le dessin des contours.
 */
public final class ParcelLogic {

    public static final int ATTACH_RANGE = 48;
    /** Batiment qui accepte chaque parcelle de travail. */
    public static final Map<ParcelType, Set<String>> ACCEPTS = Map.of(
          ParcelType.FIELD, Set.of("farm"), ParcelType.PEN, Set.of("farm"), ParcelType.GROVE, Set.of("lumber_camp"),
          ParcelType.QUARRY, Set.of("quarry_hut"), ParcelType.FISHERY, Set.of("fishing_hut"), ParcelType.SHAFT, Set.of("mine"));

    private ParcelLogic() {
    }

    /** Raison pour laquelle on ne peut pas tracer cette parcelle, ou null. */
    @Nullable
    public static String createFault(ServerLevel level, PlayerVillages.Village v, Parcel q) {
        String size = ParcelRules.sizeFault(q.width(), q.depth());
        if (size != null) {
            return size;
        }
        for (int cx = q.x0 >> 4; cx <= q.x1 >> 4; cx++) {
            for (int cz = q.z0 >> 4; cz <= q.z1 >> 4; cz++) {
                if (!v.chunks.contains(ChunkPos.asLong(cx, cz))) {
                    return "outside_village";
                }
            }
        }
        for (Parcel o : ParcelData.get(level).touching(q)) {
            if (!MINE_ROOM.test(o)) {
                return "overlap";
            }
        }
        return null;
    }

    /** Seule une Mine accepte une parcelle dedans (son Puits) : la verification du type du Puits se fait quand son bloc est pose. */
    private static final java.util.function.Predicate<Parcel> MINE_ROOM = o -> ParcelRules.MINE.equals(o.jobId());

    /** Raison d'invalidite complete (regles pures, chunks du village, chevauchement), ou null. */
    @Nullable
    public static String fault(ServerLevel level, Parcel p) {
        PlayerVillages.Village v = ParcelData.village(level, p);
        if (v == null) {
            return "no_village";
        }
        for (int cx = p.x0 >> 4; cx <= p.x1 >> 4; cx++) {
            for (int cz = p.z0 >> 4; cz <= p.z1 >> 4; cz++) {
                if (!v.chunks.contains(ChunkPos.asLong(cx, cz))) {
                    return "outside_village";
                }
            }
        }
        ParcelData d = ParcelData.get(level);
        for (Parcel o : d.touching(p)) {
            boolean nested = ParcelRules.nestOk(p, o) || ParcelRules.nestOk(o, p);
            if (!nested) {
                return "overlap";
            }
        }
        if (p.type() == ParcelType.SHAFT) {
            Parcel outer = null;
            for (Parcel o : d.touching(p)) {
                if (ParcelRules.nestOk(p, o)) {
                    outer = o;
                }
            }
            if (outer == null) {
                return "shaft_outside_mine";
            }
        }
        return ParcelRules.fault(p, d.map());
    }

    /** Le type a change : hauteurs par defaut (si la parcelle venait d'un type sans hauteur propre) et rattachement. */
    public static void typeChanged(ServerLevel level, ParcelData d, Parcel p) {
        ParcelType t = p.type();
        if (t != ParcelType.INVALID && t != ParcelType.SHAFT && t != ParcelType.UNTYPED) {
            p.heights(t.up, t.down);
        }
        if (t.work()) {
            attach(d, p, t);
        }
        if (t == ParcelType.BUILDING) {
            //les parcelles de travail sans batiment cherchent ce nouveau batiment
            for (Parcel o : d.all()) {
                ParcelType ot = o.type();
                if (ot.work() && o.attached < 0 && o.village.equals(p.village)) {
                    attach(d, o, ot);
                }
            }
        }
    }

    /** Rattache une parcelle de travail au batiment compatible le plus proche du meme village. */
    public static void attach(ParcelData d, Parcel p, ParcelType t) {
        Parcel cur = d.get(p.attached);
        Set<String> ok = ACCEPTS.getOrDefault(t, Set.of());
        if (cur != null && cur.jobId() != null && ok.contains(cur.jobId())) {
            return;
        }
        //1.1.0 (lot 10) : detachee a la main : elle reste sans batiment tant que le joueur ne la rattache pas
        if (p.pinned && p.attached < 0) {
            return;
        }
        p.pinned = false;
        Parcel best = null;
        double bd = (double) ATTACH_RANGE * ATTACH_RANGE;
        for (Parcel o : d.all()) {
            if (o.id == p.id || !o.village.equals(p.village) || o.jobId() == null || !ok.contains(o.jobId())) {
                continue;
            }
            double dist = o.center().distSqr(p.center());
            if (dist <= bd) {
                bd = dist;
                best = o;
            }
        }
        p.attached = best == null ? -1 : best.id;
    }

    /** Liste des parcelles proches pour le client (contours du Cordeau). */
    public static CompoundTag list(ServerLevel level, BlockPos around, @Nullable java.util.UUID mine) {
        CompoundTag t = new CompoundTag();
        ListTag l = new ListTag();
        for (Parcel p : ParcelData.get(level).near(around, 96)) {
            CompoundTag c = new CompoundTag();
            c.putInt("id", p.id);
            c.putIntArray("box", new int[]{p.x0, p.y0, p.z0, p.x1, p.y1, p.z1});
            c.putString("type", p.type().id());
            String f = fault(level, p);
            if (f != null) {
                c.putString("fault", f);
            }
            c.putBoolean("mine", p.village.equals(mine));
            String job = p.jobId();
            if (job != null) {
                c.putString("job", job);
            }
            l.add(c);
        }
        t.put("parcels", l);
        return t;
    }
}
