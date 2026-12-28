package fr.pioneers.society.village.map;

import fr.pioneers.core.profile.RpActions;
import fr.pioneers.core.profile.RpNet;
import fr.pioneers.society.habitant.HabitantEntity;
import fr.pioneers.society.village.hall.PlayerVillages;
import fr.pioneers.society.village.hall.VillageAccess;
import fr.pioneers.society.village.job.FarmActivity;
import fr.pioneers.society.village.job.JobKind;
import fr.pioneers.society.village.job.JobRecords;
import fr.pioneers.society.village.job.JobStatus;
import fr.pioneers.society.village.job.JobTile;
import fr.pioneers.society.village.parcel.Parcel;
import fr.pioneers.society.village.parcel.ParcelData;
import fr.pioneers.society.village.parcel.ParcelLogic;
import fr.pioneers.society.village.parcel.ParcelType;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;

/**
 * 1.1.0 (lot 11) : le PLAN DU VILLAGE et son TABLEAU DE BORD (specification phase 2, Plan du village, Gestion et automatisation). Sur
 * demande ({@code VILLAGE_MAP_REQUEST} 373) le serveur envoie ({@code VILLAGE_MAP} 372) : chunks du village, parcelles (type, contour,
 * bloc metier, niveau, etat), et en vue complete ({@code full}) les habitants charges (position, metier, bulle, objet qui manque), la
 * liste « Ce qui bloque » (du plus grave au moins grave), le tableau de bord (population, lits, humeur, jours de nourriture, production du
 * jour) et la production de chaque bloc sur 7 jours. La minimap demande la vue legere toutes les 10 s, le plan la vue complete toutes les
 * 2 s : rien n'est calcule sans demande.
 */
public final class VillageMapService {

    private VillageMapService() {
    }

    public static void init() {
        RpNet.onServer(RpActions.VILLAGE_MAP_REQUEST, VillageMapService::request);
    }

    static void request(ServerPlayer p, CompoundTag t) {
        CompoundTag out = answer(p, t);
        if (out != null) {
            RpNet.send(p, RpActions.VILLAGE_MAP, out);
        }
    }

    /**
     * Reponse a une demande du plan : le village demande ({@code founder}), sinon celui du joueur, celui ou il se tient, ou le premier
     * village de son clan qu'il gere ; {@code none} s'il n'en a aucun ou n'y a pas de droits.
     */
    @Nullable
    public static CompoundTag answer(ServerPlayer p, CompoundTag t) {
        if (!(p.level() instanceof ServerLevel level)) {
            return null;
        }
        PlayerVillages data = PlayerVillages.get(level.getServer());
        PlayerVillages.Village v = t.hasUUID("founder") ? data.of(t.getUUID("founder")) : null;
        if (v == null) {
            v = data.of(p.getUUID());
        }
        if (v == null) {
            v = data.at(level, p.blockPosition());
        }
        if (v == null) {
            for (PlayerVillages.Village c : data.all()) {
                if (VillageAccess.manage(level.getServer(), p.getUUID(), c)) {
                    v = c;
                    break;
                }
            }
        }
        if (v == null || !(p.getUUID().equals(v.founder) || VillageAccess.build(level.getServer(), p.getUUID(), v))) {
            CompoundTag none = new CompoundTag();
            none.putBoolean("none", true);
            return none;
        }
        //le village peut etre dans une autre dimension que le joueur : sa vue vient de son propre monde
        ServerLevel home = level.getServer().getLevel(v.dim);
        return map(home == null ? level : home, v, t.getBoolean("full"));
    }

    public static CompoundTag map(ServerLevel level, PlayerVillages.Village v, boolean full) {
        CompoundTag t = new CompoundTag();
        t.putUUID("founder", v.founder);
        t.putString("name", v.displayName());
        t.putString("dim", v.dim.location().toString());
        t.putBoolean("full", full);
        t.putBoolean("here", v.dim == level.dimension());
        if (v.hall != null) {
            t.put("hall", NbtUtils.writeBlockPos(v.hall));
        }
        t.putLongArray("chunks", v.chunks.toLongArray());
        t.put("settings", v.settings.save());
        if (v.dim != level.dimension()) {
            return t;
        }
        List<CompoundTag> problems = new ArrayList<>();
        ListTag ps = new ListTag();
        List<JobTile> tiles = new ArrayList<>();
        int beds = 0;
        for (Parcel q : ParcelData.get(level).of(v.founder)) {
            CompoundTag c = new CompoundTag();
            c.putInt("id", q.id);
            ParcelType type = q.type();
            c.putString("type", type.id());
            c.putString("name", q.name);
            c.putIntArray("b", new int[]{q.x0, q.z0, q.x1, q.z1});
            String fault = ParcelLogic.fault(level, q);
            if (fault != null) {
                c.putString("fault", fault);
                problems.add(problem(JobStatus.BAD, parcelName(q).copy().append(" : ").append(Component.translatable("parcel.pioneers.fault." + fault)),
                      "parcel", q.id, null));
            } else if (type.work() && q.attached < 0 && q.jobId() == null) {
                problems.add(problem(JobStatus.WARN, parcelName(q).copy().append(" : ").append(Component.translatable("parcel.pioneers.state.unattached")),
                      "parcel", q.id, null));
            }
            if (type == ParcelType.HOUSE) {
                beds += q.beds;
            }
            if (type == ParcelType.FIELD) {
                c.putString("crop", BuiltInRegistries.ITEM.getKey(FarmActivity.seedOf(q, 0)).toString());
            }
            BlockPos jb = q.jobBlock();
            if (jb != null && level.isLoaded(jb) && level.getBlockEntity(jb) instanceof JobTile tile && tile.kind() != null) {
                JobKind k = tile.kind();
                tiles.add(tile);
                c.putString("job", k.id());
                c.put("jp", NbtUtils.writeBlockPos(jb));
                c.putInt("lvl", tile.level());
                c.putInt("w", tile.workers.size());
                c.putInt("mw", tile.maxWorkers());
                int st = JobStatus.phraseState(tile);
                c.putByte("st", (byte) st);
                if (k == JobKind.CONSTRUCTION_SITE) {
                    //1.1.0 (lot 16) : emprise du chantier en cours et son avancement (contour orange sur le plan)
                    fr.pioneers.society.village.job.BuildSite site = fr.pioneers.society.village.job.SiteData.get(level).site(jb);
                    net.minecraft.world.phys.AABB box = site == null ? null : site.plan.bounds();
                    if (box != null) {
                        c.putIntArray("site", new int[]{(int) Math.floor(box.minX), (int) Math.floor(box.minZ), (int) Math.floor(box.maxX),
                              (int) Math.floor(box.maxZ), site.phase == fr.pioneers.society.village.job.BuildSite.SURVEYING ? 0 : site.pct()});
                        c.putString("siteName", site.name);
                    }
                }
                if (full) {
                    Component ph = JobStatus.phrase(tile);
                    c.putString("ph", Component.Serializer.toJson(ph));
                    if (st == JobStatus.BAD || tile.workers.isEmpty()) {
                        problems.add(problem(tile.workers.isEmpty() ? JobStatus.WARN : JobStatus.BAD,
                              Component.translatable("block.pioneers." + k.id()).append(" : ").append(ph), "job", -1, jb));
                    }
                    //1.1.0 (lot 13) : un manque que personne au village ne fait (a apporter par le joueur)
                    if (!tile.workers.isEmpty()) {
                        for (fr.pioneers.society.village.job.Supply.Need n : fr.pioneers.society.village.job.Supply.needs(level, tile)) {
                            if (n.where() == fr.pioneers.society.village.job.Supply.Where.PLAYER) {
                                problems.add(problem(JobStatus.WARN, Component.translatable("village.pioneers.problem.supply", n.missing(),
                                      new net.minecraft.world.item.ItemStack(n.item()).getHoverName(), Component.translatable("block.pioneers." + k.id())),
                                      "job", -1, jb));
                                break;
                            }
                        }
                    }
                }
            }
            ps.add(c);
        }
        t.put("parcels", ps);
        //tableau de bord (vue legere aussi : le Carnet l'affiche)
        int adults = 0, children = 0, unemployed = 0, mood = 0;
        for (CompoundTag h : v.habitants.values()) {
            if ("child".equals(h.getString("age"))) {
                children++;
            } else {
                adults++;
                if ("unemployed".equals(h.getString("role"))) {
                    unemployed++;
                }
            }
            mood += h.getInt("mood");
        }
        CompoundTag dash = new CompoundTag();
        dash.putInt("adults", adults);
        dash.putInt("children", children);
        dash.putInt("unemployed", unemployed);
        dash.putInt("beds", beds);
        dash.putInt("mood", v.habitants.isEmpty() ? 0 : Math.round(mood / (float) v.habitants.size()));
        int food = food(level, tiles), kitchens = 0;
        for (JobTile tile : tiles) {
            if (tile.kind() == JobKind.VILLAGE_KITCHEN) {
                kitchens++;
            }
        }
        int pop = adults + children;
        dash.putInt("food", food);
        dash.putInt("kitchens", kitchens);
        //sans Cuisine, le besoin Nourriture reste neutre (HabitantNeeds.food) : pas de jours de repas a compter
        dash.putInt("foodDays", pop == 0 || kitchens == 0 ? -1 : food / pop);
        if (pop > beds && beds >= 0) {
            problems.add(problem(JobStatus.WARN, Component.translatable("village.pioneers.problem.beds", pop - beds), "hall", -1, v.hall));
        }
        if (pop > 0 && kitchens > 0 && food < pop) {
            problems.add(problem(JobStatus.BAD, Component.translatable("village.pioneers.problem.food"), "hall", -1, v.hall));
        } else if (pop > 0 && kitchens == 0) {
            problems.add(problem(JobStatus.INFO, Component.translatable("village.pioneers.problem.no_kitchen"), "hall", -1, v.hall));
        }
        if (unemployed > 0 && free(tiles) > 0) {
            problems.add(problem(JobStatus.INFO, Component.translatable("village.pioneers.problem.unemployed", unemployed), "hall", -1, v.hall));
        }
        //1.1.0 (lot 14) : habitants malheureux (ils quittent le village au troisieme soir)
        for (CompoundTag h : v.habitants.values()) {
            int low = h.getInt("low");
            if (low > 0) {
                Component name = Component.Serializer.fromJson(h.getString("name"));
                problems.add(problem(low >= 2 ? JobStatus.BAD : JobStatus.WARN, Component.translatable("village.pioneers.problem.unhappy",
                      name == null ? Component.literal("?") : name, low, fr.pioneers.society.habitant.HabitantNeeds.LEAVE_DAYS), "hall", -1, v.hall));
            }
        }
        problems.sort((a, b) -> Integer.compare(sev(b.getByte("sev")), sev(a.getByte("sev"))));
        dash.putInt("problems", problems.size());
        t.put("dash", dash);
        if (!full) {
            return t;
        }
        ListTag pl = new ListTag();
        pl.addAll(problems);
        t.put("problems", pl);
        habitants(level, v, t);
        stats(level, tiles, t);
        return t;
    }

    /** Gravite pour le tri : mauvais, attention, information. */
    private static int sev(int s) {
        return s == JobStatus.BAD ? 3 : s == JobStatus.WARN ? 2 : 1;
    }

    private static CompoundTag problem(int sev, Component text, String what, int id, @Nullable BlockPos pos) {
        CompoundTag c = new CompoundTag();
        c.putByte("sev", (byte) sev);
        c.putString("text", Component.Serializer.toJson(text));
        c.putString("what", what);
        c.putInt("id", id);
        if (pos != null) {
            c.put("pos", NbtUtils.writeBlockPos(pos));
        }
        return c;
    }

    private static Component parcelName(Parcel q) {
        return q.name.isEmpty() ? Component.translatable("parcel.pioneers.type." + q.type().id()) : Component.literal(q.name);
    }

    private static int free(List<JobTile> tiles) {
        int n = 0;
        for (JobTile t : tiles) {
            n += Math.max(0, t.maxWorkers() - t.workers.size());
        }
        return n;
    }

    /** Cuisines du village chargees (bloc metier Cuisine du village). */
    public static int kitchens(ServerLevel level, java.util.UUID founder) {
        int n = 0;
        for (JobTile t : tiles(level, founder)) {
            if (t.kind() == JobKind.VILLAGE_KITCHEN) {
                n++;
            }
        }
        return n;
    }

    /** Repas prets dans les Cuisines du village. */
    public static int food(ServerLevel level, java.util.UUID founder) {
        return food(level, tiles(level, founder));
    }

    /** Blocs metier charges du village. */
    static List<JobTile> tiles(ServerLevel level, java.util.UUID founder) {
        List<JobTile> out = new ArrayList<>();
        for (Parcel q : ParcelData.get(level).of(founder)) {
            BlockPos jb = q.jobBlock();
            if (jb != null && level.isLoaded(jb) && level.getBlockEntity(jb) instanceof JobTile t && t.kind() != null) {
                out.add(t);
            }
        }
        return out;
    }

    /** Repas prets : nourriture au stockage des Cuisines du village. */
    static int food(ServerLevel level, List<JobTile> tiles) {
        int n = 0;
        for (JobTile t : tiles) {
            if (t.kind() != JobKind.VILLAGE_KITCHEN) {
                continue;
            }
            n += t.count(level, s -> s.isEdible());
        }
        return n;
    }

    private static void habitants(ServerLevel level, PlayerVillages.Village v, CompoundTag t) {
        AABB box = bounds(v, level);
        ListTag hs = new ListTag();
        if (box == null) {
            t.put("habitants", hs);
            return;
        }
        int homeless = 0;
        for (HabitantEntity h : level.getEntitiesOfClass(HabitantEntity.class, box, h -> v.founder.equals(h.data().village))) {
            CompoundTag c = new CompoundTag();
            c.putUUID("id", h.getUUID());
            c.putString("n", Component.Serializer.toJson(h.getName()));
            c.putString("r", h.role().id());
            c.putInt("x", h.getBlockX());
            c.putInt("z", h.getBlockZ());
            c.putByte("b", (byte) h.bubble());
            if (!h.need().isEmpty()) {
                c.putString("need", BuiltInRegistries.ITEM.getKey(h.need().getItem()).toString());
            }
            c.putString("s", h.data().state.id());
            if (!h.data().jobStatus.isEmpty()) {
                c.putString("js", h.data().jobStatus);
            }
            c.putBoolean("baby", h.isBaby());
            c.putInt("mood", h.mood());
            if (h.data().job != null) {
                c.put("job", NbtUtils.writeBlockPos(h.data().job));
            }
            if (!h.isBaby() && h.getBrain().getMemory(MemoryModuleType.HOME).isEmpty()) {
                homeless++;
            }
            hs.add(c);
        }
        t.put("habitants", hs);
        t.getCompound("dash").putInt("homeless", homeless);
    }

    /** Boite des chunks du village (hauteur du monde), ou null sans chunk. */
    @Nullable
    static AABB bounds(PlayerVillages.Village v, ServerLevel level) {
        if (v.chunks.isEmpty()) {
            return null;
        }
        int x0 = Integer.MAX_VALUE, z0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, z1 = Integer.MIN_VALUE;
        for (long c : v.chunks) {
            int cx = ChunkPos.getX(c), cz = ChunkPos.getZ(c);
            x0 = Math.min(x0, cx);
            z0 = Math.min(z0, cz);
            x1 = Math.max(x1, cx);
            z1 = Math.max(z1, cz);
        }
        return new AABB(x0 * 16, level.getMinBuildHeight(), z0 * 16, (x1 + 1) * 16, level.getMaxBuildHeight(), (z1 + 1) * 16);
    }

    /** Production du jour du village (les 12 objets les plus produits) et de chaque bloc sur les 7 derniers jours. */
    private static void stats(ServerLevel level, List<JobTile> tiles, CompoundTag t) {
        Map<Item, Integer> today = new LinkedHashMap<>();
        ListTag blocks = new ListTag();
        for (JobTile tile : tiles) {
            tile.records.roll(level);
            tile.records.today().forEach((it, n) -> today.merge(it, n, Integer::sum));
            CompoundTag c = new CompoundTag();
            c.putString("kind", tile.kind().id());
            c.put("pos", NbtUtils.writeBlockPos(tile.getBlockPos()));
            int[] days = new int[JobRecords.DAYS + 1];
            days[0] = sum(tile.records.today());
            int i = 1;
            for (Map<Item, Integer> d : tile.records.history()) {
                if (i > JobRecords.DAYS) {
                    break;
                }
                days[i++] = sum(d);
            }
            c.putIntArray("days", days);
            Item top = top(tile.records.today());
            if (top != null) {
                c.putString("top", BuiltInRegistries.ITEM.getKey(top).toString());
            }
            blocks.add(c);
        }
        List<Map.Entry<Item, Integer>> l = new ArrayList<>(today.entrySet());
        l.sort((a, b) -> Integer.compare(b.getValue(), a.getValue()));
        ListTag prod = new ListTag();
        for (int i = 0; i < l.size() && i < 12; i++) {
            CompoundTag c = new CompoundTag();
            c.putString("item", BuiltInRegistries.ITEM.getKey(l.get(i).getKey()).toString());
            c.putInt("n", l.get(i).getValue());
            prod.add(c);
        }
        t.put("today", prod);
        t.put("blocks", blocks);
    }

    private static int sum(Map<Item, Integer> m) {
        int n = 0;
        for (int v : m.values()) {
            n += v;
        }
        return n;
    }

    @Nullable
    private static Item top(Map<Item, Integer> m) {
        Item best = null;
        int bn = 0;
        for (Map.Entry<Item, Integer> e : m.entrySet()) {
            if (e.getValue() > bn) {
                bn = e.getValue();
                best = e.getKey();
            }
        }
        return best;
    }
}
