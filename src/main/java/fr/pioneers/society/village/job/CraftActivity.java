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
 */
public final class CraftActivity implements Activity {

    static final CraftActivity INSTANCE = new CraftActivity();
    static final int SIMPLE = 100, COMPLEX = 400, TRIES = 24;
    private static RecipeManager cachedFor;
    private static final Map<JobKind, List<BenchRecipe>> CACHE = new EnumMap<>(JobKind.class);

    private CraftActivity() {
    }

    /** Recettes d'etabli du metier, dans un ordre stable (identifiant de recette) ; relues quand les recettes du serveur changent. */
    public static synchronized List<BenchRecipe> recipes(ServerLevel level, JobKind k) {
        RecipeManager rm = level.getRecipeManager();
        if (rm != cachedFor) {
            cachedFor = rm;
            CACHE.clear();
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

    @Nullable
    public static BenchRecipe recipe(ServerLevel level, JobKind k, String id) {
        for (BenchRecipe r : recipes(level, k)) {
            if (r.getId().toString().equals(id)) {
                return r;
            }
        }
        return null;
    }

    static boolean wants(Ctx c, BenchRecipe r) {
        int[] v = c.tile.peek(r.getId().toString());
        return v[0] != 0 && (v[1] <= 0 || c.tile.count(c.level, s -> ItemStack.isSameItemSameTags(s, r.result())) < v[1]);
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
        ItemStack t = c.tile.tool.getStackInSlot(0);
        for (net.minecraft.world.item.crafting.Ingredient i : r.tools()) {
            if (!i.test(t)) {
                return false;
            }
        }
        return true;
    }

    @Override
    public @Nullable Task next(Ctx c) {
        List<BenchRecipe> all = recipes(c.level, c.kind);
        List<BenchRecipe> on = new ArrayList<>();
        for (BenchRecipe r : all) {
            if (c.tile.on(r.getId().toString())) {
                on.add(r);
            }
        }
        if (on.isEmpty()) {
            c.status = "no_product";
            return null;
        }
        if (!JobEnergy.has(c.level, c.tile.getBlockPos(), c.kind.energy)) {
            c.status = "no_energy_" + c.kind.energy.id();
            return null;
        }
        String why = "enough";
        for (int i = 0; i < on.size() && i < TRIES; i++) {
            BenchRecipe r = on.get(Math.floorMod(c.tile.cursor++, on.size()));
            if (!wants(c, r)) {
                continue;
            }
            if (!toolOk(c, r)) {
                why = "wrong_tool";
                continue;
            }
            if (!hasInputs(c, r)) {
                why = "no_input";
                continue;
            }
            ItemStack out = r.result().copy();
            if (!c.tile.canStore(c.level, out)) {
                c.status = "storage_full";
                return null;
            }
            int ticks = JobLevels.ticks(r.ingredients().size() >= 5 ? COMPLEX : SIMPLE, c.level());
            return new Task(c.tile.getBlockPos(), ticks, x -> craft(x, r));
        }
        c.status = why;
        return null;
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
        if (!r.tools().isEmpty() && c.kind != JobKind.MILL) {
            c.tile.wear(c.level, c.level.random);
        }
        c.tile.addXp(2);
    }
}
