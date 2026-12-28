package fr.pioneers.society.village.job;

import fr.pioneers.tech.bronze.bench.BenchRecipe;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraftforge.common.Tags;

/**
 * 1.1.0 (lot 20, Guillaume : « la case outils ne marche pas du tout : on ne peut pas donner l'outil au villageois ») : les cases Outil d'un bloc
 * metier. Un metier de recolte en a UNE (rang 0, {@link JobKind#tool}). Un artisan en a une PAR SORTE d'outil que ses recettes demandent (marteau
 * et lime du forgeron, couteau et cisailles du tanneur) : une seule case rendait infaisables les 160 recettes a deux ou trois outils. Le rang de
 * la case d'un artisan est celui de la famille ({@link #FAMILIES}), le meme pour tous les blocs.
 */
public final class JobTools {

    /** Une sorte d'outil d'artisan : nom (langue {@code job.pioneers.family.*}), ce qu'elle accepte, l'outil simple montre et demande. */
    public record Family(String id, Predicate<ItemStack> test, String example) {
        public ItemStack icon() {
            Item it = BuiltInRegistries.ITEM.get(new ResourceLocation(example));
            return it == Items.AIR ? ItemStack.EMPTY : new ItemStack(it);
        }
    }

    public static final List<Family> FAMILIES = List.of(
          family("hammers", "pioneers:stone_hammer"), family("saws", "pioneers:flint_saw"), family("knives", "pioneers:flint_knife"),
          family("files", "pioneers:copper_file"), family("mortars", "pioneers:stone_mortar"),
          new Family("wrench", s -> s.is(ItemTags.create(new ResourceLocation("forge", "tools/wrench"))), "pioneers:copper_wrench"),
          new Family("shears", s -> s.is(Items.SHEARS) || s.is(Tags.Items.SHEARS), "minecraft:shears"));

    private JobTools() {
    }

    private static Family family(String id, String example) {
        var tag = ItemTags.create(new ResourceLocation("pioneers", "tools/" + id));
        return new Family(id, s -> s.is(tag), example);
    }

    /** Accepte par une case Outil d'artisan, quelle qu'elle soit. */
    static boolean any(ItemStack s) {
        for (Family f : FAMILIES) {
            if (f.test.test(s)) {
                return true;
            }
        }
        return false;
    }

    /** Rang de la famille que cet ingredient demande, ou -1. */
    static int family(Ingredient i) {
        for (ItemStack s : i.getItems()) {
            for (int f = 0; f < FAMILIES.size(); f++) {
                if (FAMILIES.get(f).test.test(s)) {
                    return f;
                }
            }
        }
        return -1;
    }

    /** Rangs des cases Outil de ce metier, dans l'ordre affiche : {0} pour une recolte, les familles de ses recettes pour un artisan. */
    public static List<Integer> slots(ServerLevel level, JobKind k) {
        if (k.bench == null) {
            return k.spareTool() == null ? List.of() : List.of(0);
        }
        return k == JobKind.MILL ? List.of() : CraftActivity.families(level, k);
    }

    /** Ce que la case de ce rang accepte. */
    public static boolean fits(JobKind k, int slot, ItemStack s) {
        return !s.isEmpty() && (k.bench == null ? slot == 0 && k.tool.test(s) : slot >= 0 && slot < FAMILIES.size() && FAMILIES.get(slot).test.test(s));
    }

    /** La case ou va cet outil (une vide d'abord), ou -1. */
    public static int slotFor(ServerLevel level, JobTile t, ItemStack s) {
        JobKind k = t.kind();
        int full = -1;
        if (k != null) {
            for (int i : slots(level, k)) {
                if (fits(k, i, s)) {
                    if (t.tool.getStackInSlot(i).isEmpty()) {
                        return i;
                    }
                    full = full < 0 ? i : full;
                }
            }
        }
        return full;
    }

    /** Outil montre (case vide) et demande a l'Entrepot pour ce rang. */
    public static ItemStack example(JobKind k, int slot) {
        if (k.bench != null) {
            return FAMILIES.get(slot).icon();
        }
        Item it = k.spareTool();
        return it == null ? ItemStack.EMPTY : new ItemStack(it);
    }

    /** Rangs vides dont l'ouvrier a besoin MAINTENANT : la case d'une recolte ; pour un artisan, les outils de ses recettes cochees ou commandees. */
    public static List<Integer> missing(ServerLevel level, JobTile t) {
        JobKind k = t.kind();
        List<Integer> out = new ArrayList<>();
        if (k == null) {
            return out;
        }
        List<Integer> slots = slots(level, k);
        if (k.bench == null) {
            if (!slots.isEmpty() && t.tool.getStackInSlot(0).isEmpty()) {
                out.add(0);
            }
            return out;
        }
        if (slots.isEmpty()) {
            return out;
        }
        for (BenchRecipe r : CraftActivity.recipes(level, k)) {
            String id = r.getId().toString();
            if (!t.on(id) && t.make.getOrDefault(id, 0) <= 0) {
                continue;
            }
            for (Ingredient i : r.tools()) {
                int f = family(i);
                if (f >= 0 && t.tool.getStackInSlot(f).isEmpty() && !out.contains(f)) {
                    out.add(f);
                }
            }
        }
        return out;
    }

    /** Pose l'outil (un seul) dans sa case ; rend celui qui y etait (vide sinon). A n'appeler qu'avec un rang de {@link #slotFor}. */
    public static ItemStack put(JobTile t, int slot, ItemStack one) {
        ItemStack old = t.tool.getStackInSlot(slot).copy();
        t.tool.setStackInSlot(slot, one);
        t.setChanged();
        return old;
    }

    /** L'ouvrier prend au stockage les outils qui lui manquent (deposes la, ou livres par le Coursier). */
    public static void refill(ServerLevel level, JobTile t) {
        JobKind k = t.kind();
        for (int slot : missing(level, t)) {
            ItemStack spare = t.take(level, s -> fits(k, slot, s), 1);
            if (!spare.isEmpty()) {
                t.tool.setStackInSlot(slot, spare);
                t.records.add(level, "tool_spare", spare.getHoverName());
            }
        }
    }
}
