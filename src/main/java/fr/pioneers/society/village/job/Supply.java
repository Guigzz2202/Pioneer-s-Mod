package fr.pioneers.society.village.job;

import fr.pioneers.logistics.warehouse.CounterTile;
import fr.pioneers.society.village.parcel.Parcel;
import fr.pioneers.society.village.parcel.ParcelData;
import fr.pioneers.tech.bronze.bench.BenchRecipe;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.items.IItemHandler;

/**
 * 1.1.0 (lot 13) : l'approvisionnement du village (specification, Autonomie des metiers). Chaque manque d'un bloc metier a une provenance,
 * montree dans son ecran : en route (un Coursier le porte), a l'Entrepot (une sortie le tient), chez un autre bloc metier qui en a de trop,
 * fait au village (une recolte ou une recette d'artisan), ou a apporter (personne n'en fait : le joueur le depose depuis l'ecran). Un ouvrier
 * bloque par un manque va le chercher lui-meme (sortie de l'Entrepot, sinon le bloc metier qui en a de trop) et le range au stockage de son
 * bloc ; un artisan fait pour le village ce qu'on y demande quand il en a la recette ({@link CraftActivity}). Les demandes de base du village
 * (sans les entrees des recettes faites pour lui : aucune recursion) sont gardees 2 s par village.
 */
public final class Supply {

    /** D'ou viendra un manque. */
    public enum Where {
        /** un Coursier le porte vers ce bloc */
        CARRIED,
        /** une sortie de l'Entrepot le tient */
        WAREHOUSE,
        /** un autre bloc metier en a de trop dans son stockage */
        STOCKED,
        /** un bloc metier du village en fait (recolte, recette d'artisan) */
        MADE,
        /** personne : au joueur de l'apporter */
        PLAYER;

        public String id() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    /** Un manque : objet, nombre, provenance et bloc d'ou il viendra (bloc metier, Entrepot) s'il y en a un. */
    public record Need(Item item, int missing, Where where, @Nullable BlockPos from) {
    }

    private record Cached(long at, Map<Item, Integer> map) {
    }

    private static final Map<String, Cached> CACHE = new HashMap<>();
    /** Demandes du village gardees 2 s ; un trajet d'ouvrier : au plus 4 piles ; geste de prise ou de depot. */
    static final int CACHE_TICKS = 40, TRIP = 4, GESTURE = 20;
    /** Manques montres dans l'ecran d'un bloc metier. */
    public static final int SHOWN = 12;

    private Supply() {
    }

    /** Village (fondateur) d'un bloc metier : celui de la parcelle de son batiment. */
    @Nullable
    public static UUID village(ServerLevel level, JobTile t) {
        Parcel b = t.building(level);
        return b == null ? null : b.village;
    }

    /** Blocs metier charges du village (ordre des parcelles : le premier Entrepot est celui du village). */
    public static List<JobTile> jobs(ServerLevel level, @Nullable UUID village) {
        List<JobTile> out = new ArrayList<>();
        if (village == null) {
            return out;
        }
        for (Parcel p : ParcelData.get(level).of(village)) {
            BlockPos jb = p.jobBlock();
            if (jb != null && level.isLoaded(jb) && level.getBlockEntity(jb) instanceof JobTile t && t.kind() != null && !out.contains(t)) {
                out.add(t);
            }
        }
        return out;
    }

    @Nullable
    static JobTile warehouse(List<JobTile> jobs) {
        for (JobTile t : jobs) {
            if (t.kind() == JobKind.VILLAGE_WAREHOUSE) {
                return t;
            }
        }
        return null;
    }

    /** Interfaces de sortie de l'Entrepot (vide sans Entrepot ou sans batiment). */
    static List<CounterTile> outlets(ServerLevel level, @Nullable JobTile wh) {
        Parcel b = wh == null ? null : wh.building(level);
        return b == null ? List.of() : VillageWarehouse.interfaces(level, b, CounterTile.Role.OUTLET);
    }

    // ------------------------------------------------------------------ produits et surplus

    /**
     * Ce que ce bloc metier produit (le Coursier le ramasse ; un autre bloc peut le lui prendre) : produits coches, recettes cochees ou
     * commandees, recoltes de ses Champs, et tout ce qu'il a produit cette semaine (journal de production : oeufs, laine, lait de l'Enclos,
     * fabrications faites pour le village...).
     */
    public static Predicate<ItemStack> outputs(ServerLevel level, JobTile t) {
        JobKind k = t.kind();
        if (k == null || k == JobKind.VILLAGE_WAREHOUSE) {
            return s -> false;
        }
        Set<Item> items = new HashSet<>();
        List<Predicate<ItemStack>> preds = new ArrayList<>();
        if (k.bench != null) {
            for (BenchRecipe r : CraftActivity.recipes(level, k)) {
                String id = r.getId().toString();
                if (t.on(id) || t.make.getOrDefault(id, 0) > 0) {
                    items.add(r.result().getItem());
                }
            }
        } else {
            for (JobKind.Product p : k.products) {
                if (t.on(p.id)) {
                    preds.add(p.match);
                }
            }
            if (k == JobKind.FARM) {
                for (Item seed : FarmActivity.crops(level, t)) {
                    if (t.on(FarmActivity.cropId(seed))) {
                        items.add(FarmActivity.produceOf(level, seed));
                        items.add(seed);
                    }
                }
            }
        }
        items.addAll(t.records.today().keySet());
        for (Map<Item, Integer> d : t.records.history()) {
            items.addAll(d.keySet());
        }
        return s -> {
            if (items.contains(s.getItem())) {
                return true;
            }
            for (Predicate<ItemStack> p : preds) {
                if (p.test(s)) {
                    return true;
                }
            }
            return false;
        };
    }

    /** Ce qu'un bloc metier peut ceder d'un objet : son stock moins ses propres besoins (jamais l'Entrepot, jamais son outil). */
    static int surplus(ServerLevel level, JobTile t, Item it, Map<JobTile, Map<Item, Integer>> needsCache) {
        if (t.kind() == null || t.kind() == JobKind.VILLAGE_WAREHOUSE || !t.hasStorage(level)) {
            return 0;
        }
        int have = t.count(level, s -> s.is(it) && !s.isDamaged());
        if (have <= 0) {
            return 0;
        }
        Integer need = needsCache.computeIfAbsent(t, x -> VillageWarehouse.needs(level, x)).get(it);
        return Math.max(0, have - (need == null ? 0 : need));
    }

    /** Le bloc metier (autre que {@code t}) le plus proche qui a de trop de cet objet, ou null. */
    @Nullable
    static JobTile supplier(ServerLevel level, List<JobTile> jobs, JobTile t, Item it, Map<JobTile, Map<Item, Integer>> needsCache, long now) {
        JobTile best = null;
        double bd = Double.MAX_VALUE;
        for (JobTile j : jobs) {
            if (j == t || t.skipped(j.getBlockPos(), now) || surplus(level, j, it, needsCache) <= 0) {
                continue;
            }
            double d = j.getBlockPos().distSqr(t.getBlockPos());
            if (d < bd) {
                bd = d;
                best = j;
            }
        }
        return best;
    }

    /** Un bloc metier du village qui en fait : un artisan qui en a la recette (et repond aux demandes), ou qui le produit. */
    @Nullable
    static JobTile producer(ServerLevel level, List<JobTile> jobs, Item it) {
        ItemStack probe = new ItemStack(it);
        for (JobTile j : jobs) {
            JobKind k = j.kind();
            if (k == null || k == JobKind.VILLAGE_WAREHOUSE) {
                continue;
            }
            if (k.bench != null && !j.settings.getBoolean("no_answer") && CraftActivity.maker(level, k, it) != null || outputs(level, j).test(probe)) {
                return j;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ demandes du village

    /**
     * Demandes ouvertes du village : les manques de BASE de ses blocs metier (sans les entrees des recettes faites pour le village), moins ce
     * que portent les Coursiers et ce qui attend aux sorties de l'Entrepot. Gardees 2 s par village.
     */
    public static Map<Item, Integer> openDemands(ServerLevel level, @Nullable UUID village) {
        if (village == null) {
            return Map.of();
        }
        String key = level.dimension().location() + "/" + village;
        long now = level.getGameTime();
        Cached c = CACHE.get(key);
        if (c != null && now >= c.at && now - c.at < CACHE_TICKS) {
            return c.map;
        }
        Map<Item, Integer> m = new LinkedHashMap<>();
        List<JobTile> jobs = jobs(level, village);
        for (JobTile t : jobs) {
            if (t.kind() != JobKind.VILLAGE_WAREHOUSE) {
                VillageWarehouse.deficits(level, t, false).forEach((it, n) -> m.merge(it, n, Integer::sum));
            }
        }
        JobTile wh = warehouse(jobs);
        if (wh != null && !m.isEmpty()) {
            for (List<JobTile.Carry> cs : wh.carrying.values()) {
                for (JobTile.Carry x : cs) {
                    if (x.dest() != null) {
                        reduce(m, x.stack().getItem(), x.stack().getCount());
                    }
                }
            }
            for (CounterTile o : outlets(level, wh)) {
                for (Item it : new ArrayList<>(m.keySet())) {
                    reduce(m, it, o.held(new ItemStack(it)));
                }
            }
        }
        if (CACHE.size() > 64) {
            CACHE.clear();
        }
        CACHE.put(key, new Cached(now, m));
        return m;
    }

    static void reduce(Map<Item, Integer> m, Item it, int n) {
        if (n > 0) {
            m.computeIfPresent(it, (k, v) -> v - n > 0 ? v - n : null);
        }
    }

    /** Oublie les demandes gardees (un reglage ou un depot les change tout de suite). */
    public static void invalidate() {
        CACHE.clear();
    }

    // ------------------------------------------------------------------ provenance des manques

    /** Manques d'un bloc metier et d'ou ils viendront (au plus {@link #SHOWN}). */
    public static List<Need> needs(ServerLevel level, JobTile t) {
        List<Need> out = new ArrayList<>();
        Map<Item, Integer> def = VillageWarehouse.deficits(level, t);
        if (def.isEmpty()) {
            return out;
        }
        List<JobTile> jobs = jobs(level, village(level, t));
        JobTile wh = warehouse(jobs);
        List<CounterTile> outs = outlets(level, wh);
        Map<JobTile, Map<Item, Integer>> needsCache = new HashMap<>();
        long now = level.getGameTime();
        for (Map.Entry<Item, Integer> e : def.entrySet()) {
            if (out.size() >= SHOWN) {
                break;
            }
            Item it = e.getKey();
            int n = e.getValue();
            if (wh != null && carriedTo(wh, t.getBlockPos(), it) > 0) {
                out.add(new Need(it, n, Where.CARRIED, wh.getBlockPos()));
                continue;
            }
            CounterTile o = holding(outs, it);
            if (o != null) {
                out.add(new Need(it, n, Where.WAREHOUSE, wh.getBlockPos()));
                continue;
            }
            JobTile src = supplier(level, jobs, t, it, needsCache, now);
            if (src != null) {
                out.add(new Need(it, n, Where.STOCKED, src.getBlockPos()));
                continue;
            }
            JobTile mk = producer(level, jobs, it);
            out.add(mk != null ? new Need(it, n, Where.MADE, mk.getBlockPos()) : new Need(it, n, Where.PLAYER, null));
        }
        return out;
    }

    static int carriedTo(JobTile wh, BlockPos dest, Item it) {
        int n = 0;
        for (List<JobTile.Carry> cs : wh.carrying.values()) {
            for (JobTile.Carry x : cs) {
                if (dest.equals(x.dest()) && x.stack().is(it)) {
                    n += x.stack().getCount();
                }
            }
        }
        return n;
    }

    @Nullable
    static CounterTile holding(List<CounterTile> outs, Item it) {
        for (CounterTile o : outs) {
            if (o.held(new ItemStack(it)) > 0) {
                return o;
            }
        }
        return null;
    }

    /** Nom d'un bloc metier (ou de l'Entrepot) pour l'ecran : le nom de la parcelle de son batiment s'il en a un, sinon celui du bloc. */
    public static Component nameOf(ServerLevel level, @Nullable BlockPos pos) {
        if (pos == null) {
            return Component.empty();
        }
        Parcel p = ParcelData.get(level).at(pos);
        if (p != null && !p.name.isEmpty()) {
            return Component.literal(p.name);
        }
        return level.getBlockState(pos).getBlock().getName();
    }

    // ------------------------------------------------------------------ l'ouvrier va chercher ce qui manque

    /**
     * Tache utile d'un ouvrier bloque : aller chercher ce qui manque a son bloc metier, d'abord ce qui le bloque ({@code first}), a une sortie
     * de l'Entrepot sinon chez le bloc metier le plus proche qui en a de trop. Hors de ce qui le bloque, seulement ce dont il manque au moins
     * la moitie (pas de trajet pour une graine). Jamais le Coursier (sa tournee le fait), jamais si le reglage « no_fetch » est coche, jamais
     * les mains pleines (il range d'abord, {@link #bringBack}).
     */
    @Nullable
    public static Activity.Task fetch(Activity.Ctx c, @Nullable Item first) {
        if (c.kind == JobKind.VILLAGE_WAREHOUSE || c.tile.settings.getBoolean("no_fetch") || !c.h.getInventory().isEmpty()) {
            return null;
        }
        Map<Item, Integer> def = VillageWarehouse.deficits(c.level, c.tile);
        if (def.isEmpty()) {
            return null;
        }
        Map<Item, Integer> need = VillageWarehouse.needs(c.level, c.tile);
        List<Item> order = new ArrayList<>();
        for (Map.Entry<Item, Integer> e : def.entrySet()) {
            if (e.getKey() != first && e.getValue() * 2 >= need.getOrDefault(e.getKey(), 1)) {
                order.add(e.getKey());
            }
        }
        if (first != null && def.containsKey(first)) {
            order.add(0, first);
        }
        List<JobTile> jobs = jobs(c.level, village(c.level, c.tile));
        List<CounterTile> outs = outlets(c.level, warehouse(jobs));
        Map<JobTile, Map<Item, Integer>> needsCache = new HashMap<>();
        long now = c.now();
        for (Item it : order) {
            CounterTile o = holding(outs, it);
            if (o != null && !c.tile.skipped(o.getBlockPos(), now)) {
                return new Activity.Task(o.getBlockPos(), GESTURE, Supply::take);
            }
            JobTile src = supplier(c.level, jobs, c.tile, it, needsCache, now);
            if (src != null) {
                return new Activity.Task(src.getBlockPos(), GESTURE, Supply::take);
            }
        }
        return null;
    }

    /** Prise a la source (sortie de l'Entrepot ou stockage d'un bloc metier) : les manques de son bloc qu'elle tient, au plus 4 piles. */
    static void take(Activity.Ctx c) {
        SimpleContainer inv = c.h.getInventory();
        Map<Item, Integer> def = VillageWarehouse.deficits(c.level, c.tile);
        Map<JobTile, Map<Item, Integer>> needsCache = new HashMap<>();
        int stacks = 0;
        ItemStack firstGot = ItemStack.EMPTY;
        for (Map.Entry<Item, Integer> e : def.entrySet()) {
            if (stacks >= TRIP) {
                break;
            }
            Item it = e.getKey();
            int want = Math.min(e.getValue(), it.getMaxStackSize());
            ItemStack got = ItemStack.EMPTY;
            if (c.level.getBlockEntity(c.target) instanceof CounterTile o) {
                IItemHandler hd = VillageWarehouse.handler(o);
                if (hd != null) {
                    got = CourierActivity.extract(hd, new ItemStack(it), want);
                }
            } else if (c.level.getBlockEntity(c.target) instanceof JobTile src && src != c.tile) {
                int n = Math.min(want, surplus(c.level, src, it, needsCache));
                if (n > 0) {
                    got = src.take(c.level, s -> s.is(it) && !s.isDamaged(), n);
                    src.setChanged();
                }
            }
            if (got.isEmpty()) {
                continue;
            }
            ItemStack rest = inv.addItem(got);
            if (!rest.isEmpty()) {
                c.store(rest);
            }
            if (firstGot.isEmpty()) {
                firstGot = got.copy();
            }
            stacks++;
        }
        if (!firstGot.isEmpty()) {
            c.tile.records.add(c.level, "fetched", Component.literal(firstGot.getCount() + " × ").append(firstGot.getHoverName()),
                  nameOf(c.level, c.target));
            invalidate();
        } else {
            //plus rien la-bas : on n'y retourne pas avant 30 s
            c.tile.skip.put(c.target.immutable(), c.now() + 600);
        }
    }

    /** Ce qu'il porte (prise, ou objet ramasse en chemin) va au stockage de son bloc metier, s'il y a la place. Jamais le Coursier. */
    @Nullable
    public static Activity.Task bringBack(Activity.Ctx c) {
        //le Coursier porte ses livraisons ; le Batisseur (lot 16) porte ses materiaux et range lui-meme ce qui ne sert plus
        if (c.kind == JobKind.VILLAGE_WAREHOUSE || c.kind == JobKind.CONSTRUCTION_SITE) {
            return null;
        }
        SimpleContainer inv = c.h.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (!s.isEmpty()) {
                return c.tile.canStore(c.level, s) ? new Activity.Task(c.tile.getBlockPos(), 10, Supply::unload) : null;
            }
        }
        return null;
    }

    static void unload(Activity.Ctx c) {
        SimpleContainer inv = c.h.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (!s.isEmpty()) {
                inv.setItem(i, c.tile.store(c.level, s));
            }
        }
        invalidate();
    }

    // ------------------------------------------------------------------ le joueur depose ce qui manque

    /** Depose depuis l'inventaire du joueur ce qui manque au bloc metier (au plus le manque de chaque objet) ; rend le nombre depose. */
    public static int deposit(ServerLevel level, JobTile t, Inventory inv) {
        if (!t.hasStorage(level)) {
            return 0;
        }
        int moved = 0;
        for (Map.Entry<Item, Integer> e : VillageWarehouse.deficits(level, t).entrySet()) {
            int left = e.getValue();
            for (int i = 0; i < inv.items.size() && left > 0; i++) {
                ItemStack s = inv.items.get(i);
                if (s.isEmpty() || !s.is(e.getKey()) || s.isDamaged()) {
                    continue;
                }
                int n = Math.min(left, s.getCount());
                ItemStack part = s.copyWithCount(n);
                ItemStack rest = t.store(level, part);
                int done = n - rest.getCount();
                if (done <= 0) {
                    break;
                }
                s.shrink(done);
                left -= done;
                moved += done;
            }
        }
        if (moved > 0) {
            inv.setChanged();
            t.setChanged();
            invalidate();
        }
        return moved;
    }
}
