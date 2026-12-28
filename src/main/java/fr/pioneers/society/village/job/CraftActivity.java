package fr.pioneers.society.village.job;

import fr.pioneers.tech.bronze.PiBronze;
import fr.pioneers.tech.bronze.bench.BenchRecipe;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeManager;

/**
 * 1.1.0 (lot 6) : un ARTISAN (Charpentier, Macon, Potier-verrier, Tanneur, Cuisinier). Ses produits sont les recettes de l'etabli du meme
 * metier, aux memes entrees et sorties (specification, decision 3) ; la Cuisine ne garde que les recettes de l'etabli agricole qui donnent a
 * manger. Il enchaine les produits coches, chacun jusqu'a son « garder N », en tournant de l'un a l'autre : entrees prises au stockage
 * (ce qui manque est une demande a l'Entrepot), outil de la case Outil s'il est exige (il s'use), geste de 5 s au niveau 1 (20 s pour une
 * piece de 5 sortes d'entrees ou plus), produit et restes au stockage. Plus lent qu'une machine, a dessein.
 * <p>
 * 1.1.0 (lot 13) : d'abord les commandes « faire N » (le joueur, une fabrication de plus par clic) ; puis les recettes cochees, jusqu'a leur
 * « garder N » augmente de ce que le village demande de ce produit ; et, sauf reglage « no_answer », une recette NON cochee qui donne un objet
 * que le village (ou lui-meme, pour une autre recette) demande : sa recette de reference ({@link #maker}), jusqu'a la demande.
 */
public final class CraftActivity implements Activity {

    static final CraftActivity INSTANCE = new CraftActivity();
    static final int SIMPLE = 100, COMPLEX = 400, TRIES = 24;
    private static RecipeManager cachedFor;
    private static final Map<JobKind, List<BenchRecipe>> CACHE = new EnumMap<>(JobKind.class);
    private static final Map<JobKind, Map<net.minecraft.world.item.Item, BenchRecipe>> MAKERS = new EnumMap<>(JobKind.class);

    private CraftActivity() {
    }

    /** Recettes d'etabli du metier, dans un ordre stable (identifiant de recette) ; relues quand les recettes du serveur changent. */
    public static synchronized List<BenchRecipe> recipes(ServerLevel level, JobKind k) {
        RecipeManager rm = level.getRecipeManager();
        if (rm != cachedFor) {
            cachedFor = rm;
            CACHE.clear();
            MAKERS.clear();
            FAMILIES.clear();
        }
        return CACHE.computeIfAbsent(k, kk -> {
            List<BenchRecipe> out = new ArrayList<>();
            for (BenchRecipe r : rm.getAllRecipesFor(PiBronze.BENCH.get())) {
                if (r.bench() == kk.bench && !r.result().isEmpty() && (kk != JobKind.VILLAGE_KITCHEN || r.result().isEdible())
                    && (kk != JobKind.MILL || milling(r))) {
                    out.add(r);
                }
            }
            out.sort((a, b) -> a.getId().toString().compareTo(b.getId().toString()));
            return out;
        });
    }

    /** 1.1.0 (lot 7) : une recette du Moulin = une recette de l'etabli agricole faite au mortier (mouture, pressage). */
    static boolean milling(BenchRecipe r) {
        for (net.minecraft.world.item.crafting.Ingredient t : r.tools()) {
            for (ItemStack s : t.getItems()) {
                if (s.is(net.minecraft.tags.ItemTags.create(new net.minecraft.resources.ResourceLocation("pioneers", "tools/mortars")))) {
                    return true;
                }
            }
        }
        return false;
    }

    /** 1.1.0 (lot 13) : la recette de reference du metier qui donne cet objet (la premiere dans l'ordre stable), ou null. */
    @Nullable
    public static BenchRecipe maker(ServerLevel level, JobKind k, net.minecraft.world.item.Item it) {
        if (k.bench == null) {
            return null;
        }
        List<BenchRecipe> rs = recipes(level, k);
        synchronized (CraftActivity.class) {
            return MAKERS.computeIfAbsent(k, kk -> {
                Map<net.minecraft.world.item.Item, BenchRecipe> m = new java.util.HashMap<>();
                for (BenchRecipe r : rs) {
                    m.putIfAbsent(r.result().getItem(), r);
                }
                return m;
            }).get(it);
        }
    }

    @Nullable
    public static BenchRecipe recipe(ServerLevel level, JobKind k, String id) {
        for (BenchRecipe r : recipes(level, k)) {
            if (r.getId().toString().equals(id)) {
                return r;
            }
        }
        return null;
    }

    /**
     * Le veut-il fabriquer ? Commande « faire N » en cours ; recette cochee sous son « garder N » (0 = sans limite) augmente de la demande du
     * village ; recette non cochee : seulement pour une demande, jusqu'a la demande.
     */
    static boolean wants(Ctx c, BenchRecipe r, Map<net.minecraft.world.item.Item, Integer> demand) {
        String id = r.getId().toString();
        if (c.tile.make.getOrDefault(id, 0) > 0) {
            return true;
        }
        int[] v = c.tile.peek(id);
        int dem = demand.getOrDefault(r.result().getItem(), 0);
        if (v[0] != 0 && v[1] <= 0) {
            return true;
        }
        int have = c.tile.count(c.level, s -> ItemStack.isSameItemSameTags(s, r.result()));
        return v[0] != 0 ? have < v[1] + dem : dem > 0 && have < dem;
    }

    /** Demande que l'artisan peut servir : celle du village (de base) et ses propres manques (entrees de ses autres recettes). */
    static Map<net.minecraft.world.item.Item, Integer> demand(Ctx c) {
        if (c.tile.settings.getBoolean("no_answer")) {
            return Map.of();
        }
        Map<net.minecraft.world.item.Item, Integer> d = new java.util.HashMap<>(Supply.openDemands(c.level, Supply.village(c.level, c.tile)));
        VillageWarehouse.deficits(c.level, c.tile).forEach((it, n) -> d.merge(it, n, Math::max));
        return d;
    }

    /** Entrees au stockage pour une fabrication ? */
    static boolean hasInputs(Ctx c, BenchRecipe r) {
        for (BenchRecipe.Counted in : r.ingredients()) {
            if (c.tile.count(c.level, in.ingredient()) < in.count()) {
                return false;
            }
        }
        return true;
    }

    /** L'outil exige est-il dans la case Outil ? (une recette sans outil n'en demande pas) */
    static boolean toolOk(Ctx c, BenchRecipe r) {
        //1.1.0 (lot 7) : au Moulin, la meule remplace le mortier
        if (r.tools().isEmpty() || c.kind == JobKind.MILL) {
            return true;
        }
        //1.1.0 (lot 20) : chaque outil exige est dans la case de sa famille
        for (net.minecraft.world.item.crafting.Ingredient i : r.tools()) {
            int f = JobTools.family(i);
            if (f < 0 || !i.test(c.tile.tool.getStackInSlot(f))) {
                return false;
            }
        }
        return true;
    }

    private static final Map<JobKind, List<Integer>> FAMILIES = new java.util.EnumMap<>(JobKind.class);

    /** 1.1.0 (lot 20) : familles d'outils que demandent les recettes de cet artisan (rangs de {@link JobTools#FAMILIES}, relues avec elles). */
    static List<Integer> families(ServerLevel level, JobKind k) {
        List<BenchRecipe> all = recipes(level, k);
        return FAMILIES.computeIfAbsent(k, kk -> {
            java.util.TreeSet<Integer> set = new java.util.TreeSet<>();
            for (BenchRecipe r : all) {
                for (net.minecraft.world.item.crafting.Ingredient i : r.tools()) {
                    int f = JobTools.family(i);
                    if (f >= 0) {
                        set.add(f);
                    }
                }
            }
            return List.copyOf(set);
        });
    }

    @Override
    public @Nullable Task next(Ctx c) {
        List<BenchRecipe> all = recipes(c.level, c.kind);
        Map<net.minecraft.world.item.Item, Integer> demand = demand(c);
        List<BenchRecipe> ordered = new ArrayList<>(), on = new ArrayList<>();
        for (BenchRecipe r : all) {
            String id = r.getId().toString();
            if (c.tile.make.getOrDefault(id, 0) > 0) {
                ordered.add(r);
            } else if (c.tile.on(id) || demand.containsKey(r.result().getItem()) && maker(c.level, c.kind, r.result().getItem()) == r) {
                on.add(r);
            }
        }
        if (on.isEmpty() && ordered.isEmpty()) {
            c.status = "no_product";
            return null;
        }
        if (!JobEnergy.has(c.level, c.tile.getBlockPos(), c.kind.energy)) {
            c.status = "no_energy_" + c.kind.energy.id();
            return null;
        }
        String why = "enough";
        //commandes « faire N » d'abord, dans leur ordre
        for (BenchRecipe r : ordered) {
            Task t = attempt(c, r);
            if (t != null) {
                return t;
            }
            if (c.status.equals("storage_full")) {
                return null;
            }
            why = c.status;
        }
        for (int i = 0; i < on.size() && i < TRIES; i++) {
            BenchRecipe r = on.get(Math.floorMod(c.tile.cursor++, on.size()));
            if (!wants(c, r, demand)) {
                continue;
            }
            Task t = attempt(c, r);
            if (t != null || c.status.equals("storage_full")) {
                return t;
            }
            why = c.status;
        }
        c.status = why;
        return null;
    }

    /** Une fabrication si l'outil, les entrees et la place y sont ; sinon null et la raison dans {@code c.status}. */
    @Nullable
    static Task attempt(Ctx c, BenchRecipe r) {
        if (!toolOk(c, r)) {
            c.status = "wrong_tool";
            return null;
        }
        if (!hasInputs(c, r)) {
            c.status = "no_input";
            return null;
        }
        if (!c.tile.canStore(c.level, r.result().copy())) {
            c.status = "storage_full";
            return null;
        }
        int ticks = JobLevels.ticks(r.ingredients().size() >= 5 ? COMPLEX : SIMPLE, c.level());
        return new Task(c.tile.getBlockPos(), ticks, x -> craft(x, r));
    }

    static void craft(Ctx c, BenchRecipe r) {
        if (!hasInputs(c, r) || !toolOk(c, r)) {
            return;
        }
        for (BenchRecipe.Counted in : r.ingredients()) {
            int left = in.count();
            while (left > 0) {
                ItemStack got = c.tile.take(c.level, in.ingredient(), left);
                if (got.isEmpty()) {
                    break;
                }
                left -= got.getCount();
                if (got.hasCraftingRemainingItem()) {
                    ItemStack rem = got.getCraftingRemainingItem().copy();
                    rem.setCount(rem.getCount() * got.getCount());
                    c.store(rem);
                }
            }
        }
        JobEnergy.consume(c.level, c.tile.getBlockPos(), c.kind.energy);
        c.produce(r.result().copy());
        //1.1.0 (lot 13) : une commande « faire N » de moins
        String id = r.getId().toString();
        Integer left = c.tile.make.get(id);
        if (left != null) {
            if (left <= 1) {
                c.tile.make.remove(id);
                c.tile.records.add(c.level, "order_done", r.result().getHoverName());
            } else {
                c.tile.make.put(id, left - 1);
            }
        }
        if (!r.tools().isEmpty() && c.kind != JobKind.MILL) {
            for (net.minecraft.world.item.crafting.Ingredient i : r.tools()) {
                c.tile.wear(c.level, c.level.random, Math.max(0, JobTools.family(i)));
            }
        }
        c.tile.addXp(2);
    }
}
