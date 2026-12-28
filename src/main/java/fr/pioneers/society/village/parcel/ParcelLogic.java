package fr.pioneers.society.village.parcel;

import fr.pioneers.society.village.hall.PlayerVillages;
import fr.pioneers.society.village.hall.TownHallBlock;
import fr.pioneers.society.village.hall.VillageAccess;
import fr.pioneers.society.village.hall.VillageClaims;
import fr.pioneers.society.village.hall.VillageRules;
import fr.pioneers.society.village.job.JobBlock;
import fr.pioneers.society.village.job.ZoneBlock;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongList;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

/**
 * 1.1.0 (lot 2) : ce qui se passe quand une parcelle nait, change de type ou disparait (regles du monde autour de {@link ParcelRules}) :
 * chunks du village, chevauchements, hauteurs par defaut du type, rattachement des parcelles de travail au batiment compatible le plus
 * proche (48 blocs), liste envoyee au client pour le dessin des contours.
 */
public final class ParcelLogic {

    public static final int ATTACH_RANGE = 48;
    /** Batiment qui accepte chaque parcelle de travail. */
    public static final Map<ParcelType, Set<String>> ACCEPTS = Map.of(
          ParcelType.FIELD, Set.of("farm"), ParcelType.PEN, Set.of(), ParcelType.GROVE, Set.of("lumber_camp"),
          ParcelType.QUARRY, Set.of("quarry_hut"), ParcelType.FISHERY, Set.of("fishing_hut"), ParcelType.SHAFT, Set.of("mine"));

    private ParcelLogic() {
    }

    /** Resultat d'un trace : la parcelle, ou la raison du refus ; chunks pris au passage ; {@code redrawn} : une parcelle existante a change de taille. */
    public record Drawn(@Nullable Parcel parcel, @Nullable String fault, int chunks, boolean redrawn) {
        static Drawn no(String fault) {
            return new Drawn(null, fault, 0, false);
        }
    }

    /** Raison pour laquelle on ne peut pas tracer cette parcelle dans les chunks actuels du village, ou null. */
    @Nullable
    public static String createFault(ServerLevel level, PlayerVillages.Village v, Parcel q) {
        String size = ParcelRules.sizeFault(q.width(), q.depth());
        if (size != null) {
            return size;
        }
        if (outside(v, q)) {
            return "outside_village";
        }
        for (Parcel o : ParcelData.get(level).touching(q)) {
            if (!ParcelRules.inMine(q, o)) {
                return "overlap";
            }
        }
        return null;
    }

    static boolean outside(PlayerVillages.Village v, Parcel q) {
        for (int cx = q.x0 >> 4; cx <= q.x1 >> 4; cx++) {
            for (int cz = q.z0 >> 4; cz <= q.z1 >> 4; cz++) {
                if (!v.chunks.contains(ChunkPos.asLong(cx, cz))) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * 1.1.0 (lot 18) : trace entre deux coins au sol. Le village s'agrandit seul si la parcelle deborde ({@link VillageClaims}) ; retracer
     * autour du bloc (ou des lits) d'une parcelle existante la REDESSINE ; une parcelle vide au meme endroit est remplacee ; les blocs metier et
     * piquets deja poses dedans s'y inscrivent.
     */
    public static Drawn draw(ServerLevel level, PlayerVillages.Village v, BlockPos a, BlockPos b, UUID actor) {
        ParcelData d = ParcelData.get(level);
        int base = Math.min(a.getY(), b.getY()) + 1;
        ParcelType t = ParcelType.UNTYPED;
        Parcel q = new Parcel(-1, v.founder, a.getX(), base - t.down, a.getZ(), b.getX(), base + t.up, b.getZ(), base);
        String size = ParcelRules.sizeFault(q.width(), q.depth());
        if (size != null) {
            return Drawn.no(size);
        }
        List<Parcel> empty = new ArrayList<>(), hit = new ArrayList<>();
        for (Parcel o : d.touching(q)) {
            if (o.village.equals(v.founder) && o.blocks.isEmpty() && o.beds == 0) {
                empty.add(o);
            } else if (ParcelRules.inMine(q, o) && !q.containsXZ(o.jobBlock()) || o.type() == ParcelType.SHAFT && coversXZ(q, o)) {
                continue;
            } else {
                hit.add(o);
            }
        }
        if (hit.size() > 1 || hit.size() == 1 && !(hit.get(0).village.equals(v.founder) && holds(level, q, hit.get(0)))) {
            return Drawn.no("overlap");
        }
        Drawn out;
        if (hit.isEmpty()) {
            if (scan(level, q).values().stream().filter(x -> !"zone:shaft".equals(x)).count() > 1) {
                return Drawn.no("two_blocks");
            }
            LongList add = new LongArrayList();
            String claim = VillageClaims.plan(level, v, q.x0, q.z0, q.x1, q.z1, actor, add);
            if (claim != null) {
                return Drawn.no(claim);
            }
            VillageClaims.take(level, v, add);
            out = new Drawn(d.add(v.founder, q.x0, q.y0, q.z0, q.x1, q.y1, q.z1, base), null, add.size(), false);
        } else {
            out = reshape(level, v, hit.get(0), q.x0, q.z0, q.x1, q.z1, base, actor, empty);
        }
        if (out.parcel() != null) {
            empty.forEach(d::remove);
            settle(level, d, out.parcel());
        }
        return out;
    }

    static boolean coversXZ(Parcel q, Parcel o) {
        return q.x0 <= o.x0 && q.x1 >= o.x1 && q.z0 <= o.z0 && q.z1 >= o.z1;
    }

    /** Ce trace garde-t-il ce qui fait la parcelle {@code o} (ses blocs inscrits, ou tous ses lits) ? */
    private static boolean holds(ServerLevel level, Parcel q, Parcel o) {
        for (BlockPos p : o.blocks.keySet()) {
            if (!q.containsXZ(p)) {
                return false;
            }
        }
        return !o.blocks.isEmpty() || ParcelData.countBeds(level, q) >= o.beds;
    }

    /**
     * 1.1.0 (lot 18) : change le sol d'une parcelle (hauteurs gardees, etendues au besoin a ses blocs inscrits) ; {@code ignore} : parcelles
     * vides qui vont disparaitre. Refus : taille, chevauchement, bloc laisse dehors, chunk impossible a prendre.
     */
    public static Drawn reshape(ServerLevel level, PlayerVillages.Village v, Parcel old, int x0, int z0, int x1, int z1, int base, UUID actor,
          Collection<Parcel> ignore) {
        ParcelData d = ParcelData.get(level);
        int up = old.y1 - old.base, down = old.base - old.y0;
        Parcel q = new Parcel(old.id, v.founder, x0, base - down, z0, x1, base + up, z1, base);
        q.blocks.putAll(old.blocks);
        String size = ParcelRules.sizeFault(q.width(), q.depth());
        if (size != null) {
            return Drawn.no(size);
        }
        for (BlockPos in : old.blocks.keySet()) {
            if (!q.containsXZ(in)) {
                return Drawn.no("resize_blocks");
            }
        }
        include(q);
        for (Parcel o : d.touching(q)) {
            if (!ignore.contains(o) && !ParcelRules.nestOk(q, o) && !ParcelRules.nestOk(o, q)) {
                return Drawn.no("overlap");
            }
        }
        if (scan(level, q).keySet().stream().anyMatch(p -> !old.blocks.containsKey(p) && d.owner(p) == null)) {
            return Drawn.no("two_blocks");
        }
        LongList add = new LongArrayList();
        String claim = VillageClaims.plan(level, v, q.x0, q.z0, q.x1, q.z1, actor, add);
        if (claim != null) {
            return Drawn.no(claim);
        }
        VillageClaims.take(level, v, add);
        old.x0 = q.x0;
        old.x1 = q.x1;
        old.z0 = q.z0;
        old.z1 = q.z1;
        old.base = q.base;
        old.y0 = q.y0;
        old.y1 = q.y1;
        old.auto = false;
        d.reindex(old);
        old.beds = ParcelData.countBeds(level, old);
        return new Drawn(old, null, add.size(), true);
    }

    /** Une parcelle contient toujours ses blocs inscrits en hauteur. */
    private static void include(Parcel p) {
        for (BlockPos b : p.blocks.keySet()) {
            p.y0 = Math.min(p.y0, b.getY());
            p.y1 = Math.max(p.y1, b.getY());
        }
    }

    /** Identifiant inscrit d'un bloc qui donne son type a une parcelle (bloc metier, piquet, Hotel de ville), ou null. */
    @Nullable
    public static String idOf(BlockState s) {
        if (s.getBlock() instanceof JobBlock j) {
            return j.kind.id();
        }
        if (s.getBlock() instanceof ZoneBlock z) {
            return "zone:" + z.zone;
        }
        return s.getBlock() instanceof TownHallBlock ? ParcelRules.HALL : null;
    }

    /** Blocs de parcelle presents dans ce volume (chunks charges ; sections ecartees par leur palette). */
    static Map<BlockPos, String> scan(ServerLevel level, Parcel p) {
        Map<BlockPos, String> out = new HashMap<>();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        int lo = Math.max(level.getMinBuildHeight(), p.y0), hi = Math.min(level.getMaxBuildHeight() - 1, p.y1);
        for (int cx = p.x0 >> 4; cx <= p.x1 >> 4; cx++) {
            for (int cz = p.z0 >> 4; cz <= p.z1 >> 4; cz++) {
                if (!level.hasChunk(cx, cz)) {
                    continue;
                }
                LevelChunk ch = level.getChunk(cx, cz);
                for (int sy = lo >> 4; sy <= hi >> 4; sy++) {
                    LevelChunkSection s = ch.getSection(level.getSectionIndexFromSectionY(sy));
                    if (s.hasOnlyAir() || !s.maybeHas(st -> idOf(st) != null)) {
                        continue;
                    }
                    for (int y = Math.max(lo, sy << 4); y <= Math.min(hi, (sy << 4) + 15); y++) {
                        for (int x = Math.max(p.x0, cx << 4); x <= Math.min(p.x1, (cx << 4) + 15); x++) {
                            for (int z = Math.max(p.z0, cz << 4); z <= Math.min(p.z1, (cz << 4) + 15); z++) {
                                String id = idOf(s.getBlockState(x & 15, y & 15, z & 15));
                                if (id != null) {
                                    out.put(m.set(x, y, z).immutable(), id);
                                }
                            }
                        }
                    }
                }
            }
        }
        return out;
    }

    /**
     * 1.1.0 (lot 18) : releve d'une parcelle : ses lits, et les blocs metier et piquets VRAIMENT dedans (un bloc pose avant le trace ne s'y
     * inscrivait jamais : « Parcelle : aucune »). Un bloc qui revient a une parcelle plus petite (Puits dans la Mine) quitte la grande.
     */
    public static void settle(ServerLevel level, ParcelData d, Parcel p) {
        p.beds = ParcelData.countBeds(level, p);
        boolean changed = p.blocks.keySet().removeIf(b -> level.isLoaded(b) && idOf(level.getBlockState(b)) == null);
        for (Map.Entry<BlockPos, String> e : scan(level, p).entrySet()) {
            if (d.at(e.getKey()) != p || e.getValue().equals(p.blocks.get(e.getKey()))) {
                continue;
            }
            Parcel o = d.owner(e.getKey());
            if (o != null) {
                o.blocks.remove(e.getKey());
                typeChanged(level, d, o);
            }
            p.blocks.put(e.getKey(), e.getValue());
            changed = true;
        }
        if (changed) {
            typeChanged(level, d, p);
        }
        d.setDirty();
    }

    /**
     * 1.1.0 (lot 18) : un bloc metier, un piquet ou l'Hotel de ville vient d'etre pose par un joueur : il s'inscrit dans la parcelle libre qui
     * le contient, sinon SA PARCELLE SE TRACE TOUTE SEULE autour de lui. Faux : refus (la parcelle a deja son bloc), le bloc est rendu.
     */
    public static boolean placed(ServerLevel level, BlockPos pos, String id, ServerPlayer player) {
        ParcelData d = ParcelData.get(level);
        Parcel p = d.at(pos);
        ParcelType want = ParcelRules.type(List.of(id), 0);
        Parcel mine = p != null && want == ParcelType.SHAFT && ParcelRules.MINE.equals(p.jobId()) ? p : null;
        if (p != null && mine == null) {
            if (!p.blocks.isEmpty()) {
                say(player, "parcel.pioneers.msg.has_block", name(p.jobId() == null ? p.blocks.values().iterator().next() : p.jobId()));
                return false;
            }
            ParcelData.register(level, pos, id);
            say(player, "parcel.pioneers.msg.joined", p.width(), p.depth(), Component.translatable("parcel.pioneers.type." + p.type().id()));
            return true;
        }
        PlayerVillages.Village v = VillageClaims.here(level, pos, player.getUUID());
        if (v == null) {
            say(player, PlayerVillages.get(level.getServer()).at(level, pos) == null ? "parcel.pioneers.msg.no_village" : "parcel.pioneers.msg.no_right");
            return true;
        }
        int before = v.chunks.size();
        String claim = VillageClaims.cover(level, v, pos.getX(), pos.getZ(), pos.getX(), pos.getZ(), player.getUUID());
        if (claim != null) {
            say(player, "parcel.pioneers.msg.no_parcel", Component.translatable("parcel.pioneers.fault." + claim));
            return true;
        }
        Parcel q = mine != null ? shaft(level, v, mine, pos) : auto(level, v, pos, id);
        if (q == null) {
            say(player, mine != null ? "parcel.pioneers.msg.no_shaft" : "parcel.pioneers.msg.no_room");
            return mine == null;
        }
        say(player, "parcel.pioneers.msg.auto", q.width(), q.depth(), Component.translatable("parcel.pioneers.type." + q.type().id()));
        if (v.chunks.size() > before) {
            say(player, "parcel.pioneers.msg.grown", v.chunks.size() - before, v.chunks.size(), VillageRules.MAX_CHUNKS);
        }
        if (q.type().work() && q.jobId() == null && q.attached < 0) {
            say(player, "parcel.pioneers.msg.unattached", name(ACCEPTS.getOrDefault(q.type(), Set.of("")).iterator().next()));
        }
        ParcelService.highlight(player, q);
        SurveyorCordItem.push(level, player);
        return true;
    }

    private static void say(ServerPlayer p, String key, Object... args) {
        p.displayClientMessage(Component.translatable(key, args), false);
    }

    /** Nom du bloc inscrit sous cet identifiant. */
    public static Component name(String id) {
        return Component.translatable("block.pioneers." + (id.startsWith("zone:") ? id.substring(5) + "_marker" : id));
    }

    /**
     * Parcelle tracee d'elle-meme autour d'un bloc (cote : {@link ParcelType#autoRadius}), rognee du cote des parcelles voisines et des chunks
     * hors du village ; null s'il ne reste pas 3 x 3.
     */
    @Nullable
    public static Parcel auto(ServerLevel level, PlayerVillages.Village v, BlockPos pos, String id) {
        ParcelData d = ParcelData.get(level);
        ParcelType t = ParcelRules.type(List.of(id), 0);
        int r = ParcelRules.MINE.equals(id) ? 6 : t.autoRadius();
        Parcel q = new Parcel(-1, v.founder, pos.getX(), pos.getY() - t.down, pos.getZ(), pos.getX(), pos.getY() + t.up, pos.getZ(), pos.getY());
        if (!fits(d, v, q)) {
            return null;
        }
        //un bloc a la fois de chaque cote : la parcelle reste centree tant qu'elle peut
        for (int i = 0; i < r; i++) {
            if (q.x0 == pos.getX() - i) {
                q.x0--;
                if (!fits(d, v, q)) {
                    q.x0++;
                }
            }
            if (q.x1 == pos.getX() + i) {
                q.x1++;
                if (!fits(d, v, q)) {
                    q.x1--;
                }
            }
            if (q.z0 == pos.getZ() - i) {
                q.z0--;
                if (!fits(d, v, q)) {
                    q.z0++;
                }
            }
            if (q.z1 == pos.getZ() + i) {
                q.z1++;
                if (!fits(d, v, q)) {
                    q.z1--;
                }
            }
        }
        if (ParcelRules.sizeFault(q.width(), q.depth()) != null) {
            return null;
        }
        Parcel p = d.add(v.founder, q.x0, q.y0, q.z0, q.x1, q.y1, q.z1, q.base);
        p.auto = true;
        p.beds = ParcelData.countBeds(level, p);
        ParcelData.register(level, pos, id);
        return p;
    }

    private static boolean fits(ParcelData d, PlayerVillages.Village v, Parcel q) {
        return !outside(v, q) && d.touching(q).isEmpty();
    }

    /** Le Puits (5 x 5) d'une Mine, le piquet dans un de ses coins, sans toucher au bloc de la Mine ; null s'il n'y a pas la place. */
    @Nullable
    private static Parcel shaft(ServerLevel level, PlayerVillages.Village v, Parcel mine, BlockPos pos) {
        ParcelData d = ParcelData.get(level);
        ParcelType t = ParcelType.UNTYPED;
        for (int i = 0; i < 4; i++) {
            int x = pos.getX() + ((i & 1) == 0 ? 4 : -4), z = pos.getZ() + ((i & 2) == 0 ? 4 : -4);
            Parcel q = new Parcel(-1, v.founder, pos.getX(), mine.base - t.down, pos.getZ(), x, mine.base + t.up, z, mine.base);
            boolean free = ParcelRules.inMine(q, mine) && !q.containsXZ(mine.jobBlock());
            for (Parcel o : d.touching(q)) {
                free &= o == mine;
            }
            if (free) {
                Parcel p = d.add(v.founder, q.x0, q.y0, q.z0, q.x1, q.y1, q.z1, q.base);
                p.auto = true;
                ParcelData.register(level, pos, "zone:shaft");
                return p;
            }
        }
        return null;
    }

    /** 1.1.0 (lot 18) : l'Hotel de ville d'un village d'avant recoit sa parcelle (rien si une parcelle deja prise le contient). */
    public static void ensureHall(ServerLevel level, PlayerVillages.Village v) {
        if (v.hall == null || v.dim != level.dimension() || !level.isLoaded(v.hall) || !(level.getBlockState(v.hall).getBlock() instanceof TownHallBlock)) {
            return;
        }
        Parcel p = ParcelData.get(level).at(v.hall);
        if (p == null) {
            auto(level, v, v.hall, ParcelRules.HALL);
        } else if (p.blocks.isEmpty()) {
            ParcelData.register(level, v.hall, ParcelRules.HALL);
        }
    }

    /** Raison d'invalidite complete (regles pures, chunks du village, chevauchement), ou null. */
    @Nullable
    public static String fault(ServerLevel level, Parcel p) {
        PlayerVillages.Village v = ParcelData.village(level, p);
        if (v == null) {
            return "no_village";
        }
        if (outside(v, p)) {
            return "outside_village";
        }
        ParcelData d = ParcelData.get(level);
        for (Parcel o : d.touching(p)) {
            //1.1.0 (lot 18) : tracee dans la Mine, elle attend son piquet (ce n'est pas un chevauchement, ni la faute de la Mine)
            if (p.blocks.isEmpty() && ParcelRules.inMine(p, o)) {
                return "shaft_marker";
            }
            if (o.blocks.isEmpty() && ParcelRules.inMine(o, p)) {
                continue;
            }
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
            if (p.sized) {
                p.heights(Math.min(t.maxUp, p.y1 - p.base), Math.min(t.maxDown, p.base - p.y0));
            } else {
                p.heights(t.up, t.down);
            }
            include(p);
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

    /**
     * Ce que montre le Cordeau en main : parcelles proches (contour, nom, etat) et chunks des villages proches ({@code own} : ceux que ce joueur
     * gere, {@code others}). Lot 18 : une parcelle d'un village gere (le sien ou celui d'un membre du clan) a sa couleur.
     */
    public static CompoundTag list(ServerLevel level, ServerPlayer player) {
        CompoundTag t = new CompoundTag();
        BlockPos around = player.blockPosition();
        Set<UUID> own = new HashSet<>();
        LongArrayList mine = new LongArrayList(), others = new LongArrayList();
        int pcx = around.getX() >> 4, pcz = around.getZ() >> 4;
        for (PlayerVillages.Village v : PlayerVillages.get(level.getServer()).all()) {
            if (v.dim != level.dimension()) {
                continue;
            }
            boolean manage = VillageAccess.manage(level.getServer(), player.getUUID(), v);
            if (manage) {
                own.add(v.founder);
            }
            for (long c : v.chunks) {
                if (Math.abs(ChunkPos.getX(c) - pcx) <= 8 && Math.abs(ChunkPos.getZ(c) - pcz) <= 8) {
                    (manage ? mine : others).add(c);
                }
            }
        }
        t.putLongArray("own", mine.toLongArray());
        t.putLongArray("others", others.toLongArray());
        ListTag l = new ListTag();
        for (Parcel p : ParcelData.get(level).near(around, 96)) {
            CompoundTag c = new CompoundTag();
            c.putInt("id", p.id);
            c.putIntArray("box", p.corners());
            c.putInt("base", p.base);
            c.putString("type", p.type().id());
            String f = fault(level, p);
            if (f != null) {
                c.putString("fault", f);
            }
            c.putBoolean("mine", own.contains(p.village));
            c.putString("name", Component.Serializer.toJson(title(p)));
            l.add(c);
        }
        t.put("parcels", l);
        return t;
    }

    /** Nom d'une parcelle pour le joueur : celui qu'il lui a donne, sinon son bloc metier, sinon son type. */
    public static Component title(Parcel p) {
        return !p.name.isEmpty() ? Component.literal(p.name)
                                 : p.jobId() != null ? name(p.jobId()) : Component.translatable("parcel.pioneers.type." + p.type().id());
    }
}
