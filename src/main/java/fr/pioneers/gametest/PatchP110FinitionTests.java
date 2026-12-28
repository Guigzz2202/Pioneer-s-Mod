package fr.pioneers.gametest;

import com.mojang.authlib.GameProfile;
import fr.pioneers.Pioneers;
import fr.pioneers.society.habitant.HabitantOrders;
import fr.pioneers.society.village.job.CraftActivity;
import fr.pioneers.society.village.job.JobKind;
import fr.pioneers.society.village.job.JobService;
import fr.pioneers.society.village.job.JobStatus;
import fr.pioneers.society.village.job.JobTile;
import fr.pioneers.society.village.job.JobTools;
import fr.pioneers.tech.bronze.bench.BenchRecipe;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.ItemStackHandler;

/** 1.1.0 (lot 20, Guillaume : « la case outils ne marche pas du tout : on ne peut pas donner l'outil au villageois »). */
@GameTestHolder(Pioneers.MODID)
@PrefixGameTestTemplate(false)
public class PatchP110FinitionTests {

    private static CompoundTag op(PatchP110MetiersTests.Hamlet m, String op, int slot) {
        CompoundTag t = new CompoundTag();
        t.put("pos", NbtUtils.writeBlockPos(m.tile.getBlockPos()));
        t.putString("op", op);
        t.putInt("slot", slot);
        return t;
    }

    /** Toutes les haches du mod vont au Bucheron ; depuis l'ecran : poser, changer, reprendre ; a l'habitant : un simple clic droit. */
    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_case_outil", timeoutTicks = 40)
    public static void p110_case_outil(GameTestHelper h) {
        Gt.begin(h);
        PatchP110MetiersTests.Hamlet m = new PatchP110MetiersTests.Hamlet(h, Gt.BORDER_SIZE);
        try {
            m.job(JobKind.LUMBER_CAMP, 1, 1, 4, 4, ItemStack.EMPTY);
            m.spawn(5, 5);
            int axes = 0;
            for (Item it : BuiltInRegistries.ITEM) {
                if (it instanceof AxeItem) {
                    axes++;
                    Gt.check(JobTools.fits(JobKind.LUMBER_CAMP, 0, new ItemStack(it)), "hache refusee : " + it);
                    Gt.check(new ItemStack(it).is(net.minecraft.tags.ItemTags.AXES), "hors de minecraft:axes : " + it);
                }
            }
            Gt.check(axes > 10, "haches du mod : " + axes);
            for (JobKind k : JobKind.values()) {
                for (int slot : JobTools.slots(m.level, k)) {
                    Gt.check(!JobTools.example(k, slot).isEmpty() && JobTools.fits(k, slot, JobTools.example(k, slot)), "outil d'exemple refuse : " + k.id() + " " + slot);
                }
            }
            FakePlayer p = PatchP110JoueurTests.founder(h, m);
            Item flint = BuiltInRegistries.ITEM.get(Pioneers.rl("flint_axe")), steel = BuiltInRegistries.ITEM.get(Pioneers.rl("steel_axe"));
            p.getInventory().setItem(3, new ItemStack(flint));
            p.getInventory().setItem(20, new ItemStack(steel));
            CompoundTag put = op(m, "tool_put", 0);
            put.putInt("from", 3);
            JobService.edit(p, put);
            Gt.check(m.tile.tool.getStackInSlot(0).is(flint), "hache de silex posee depuis l'ecran");
            Gt.check(p.getInventory().getItem(3).isEmpty(), "prise dans l'inventaire");
            put.putInt("from", 20);
            JobService.edit(p, put);
            Gt.check(m.tile.tool.getStackInSlot(0).is(steel), "changee pour l'acier");
            Gt.equal(1, p.getInventory().countItem(flint), "l'ancienne est rendue");
            JobService.edit(p, op(m, "tool_take", 0));
            Gt.check(!m.tile.hasTool() && p.getInventory().countItem(steel) == 1, "reprise");
            //une pierre ne passe pas
            p.getInventory().setItem(5, new ItemStack(Items.STONE));
            put.putInt("from", 5);
            JobService.edit(p, put);
            Gt.check(!m.tile.hasTool(), "un objet quelconque est refuse");
            m.worker.data().village = m.village.founder;
            m.worker.data().job = m.tile.getBlockPos();
            ItemStack held = new ItemStack(steel);
            Gt.check(HabitantOrders.wantsTool(m.level, m.worker, held), "il attend sa hache");
            Gt.equal("habitant.pioneers.gift.tool", HabitantOrders.give(m.level, p, m.worker, held), "donnee a l'habitant");
            Gt.check(m.tile.tool.getStackInSlot(0).is(steel) && held.isEmpty(), "dans sa case");
            Gt.check(!HabitantOrders.wantsTool(m.level, m.worker, new ItemStack(steel)), "servi : le clic droit rouvre sa fiche");
            m.worker.data().job = null;
            Gt.equal("habitant.pioneers.gift.no_job", HabitantOrders.give(m.level, p, m.worker, new ItemStack(steel)), "sans metier : c'est dit");
            h.succeed();
        } finally {
            m.clean();
        }
    }

    /** Chaque recette de chaque artisan est faisable avec les cases de son bloc ; l'outil d'un ancien bloc (une seule case) est garde. */
    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_outils_artisans", timeoutTicks = 60)
    public static void p110_outils_artisans(GameTestHelper h) {
        Gt.begin(h);
        PatchP110MetiersTests.Hamlet m = new PatchP110MetiersTests.Hamlet(h, Gt.BORDER_SIZE);
        try {
            List<String> bad = new ArrayList<>();
            int two = 0;
            for (JobKind k : JobKind.values()) {
                if (k.bench == null || k == JobKind.MILL) {
                    continue;
                }
                List<Integer> slots = JobTools.slots(m.level, k);
                for (BenchRecipe r : CraftActivity.recipes(m.level, k)) {
                    two += r.tools().size() > 1 ? 1 : 0;
                    java.util.Set<Integer> used = new java.util.HashSet<>();
                    for (Ingredient i : r.tools()) {
                        boolean ok = false;
                        for (int s : slots) {
                            for (ItemStack t : i.getItems()) {
                                ok |= JobTools.fits(k, s, t) && used.add(s);
                            }
                        }
                        if (!ok) {
                            bad.add(k.id() + " " + r.getId());
                        }
                    }
                }
            }
            Gt.check(bad.isEmpty(), "recettes sans case Outil : " + bad.size() + " " + bad.subList(0, Math.min(5, bad.size())));
            Gt.check(two > 100, "recettes a plusieurs outils : " + two);
            m.job(JobKind.CARPENTER_WORKSHOP, 1, 1, 4, 4, ItemStack.EMPTY);
            ItemStackHandler old = new ItemStackHandler(1);
            ItemStack saw = new ItemStack(BuiltInRegistries.ITEM.get(Pioneers.rl("flint_saw")));
            old.setStackInSlot(0, saw.copy());
            CompoundTag tag = m.tile.saveWithoutMetadata();
            tag.put("tool", old.serializeNBT());
            m.tile.load(tag);
            int s = JobTools.slotFor(m.level, m.tile, saw);
            Gt.check(m.tile.tool.getSlots() == JobTools.FAMILIES.size() && m.tile.tool.getStackInSlot(s).is(saw.getItem()), "la scie d'avant est dans sa case");
            h.succeed();
        } finally {
            m.clean();
        }
    }

    /** Un forgeron fait une recette a DEUX outils, poses au coffre ; l'etat dit ce qui manque avant. */
    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_deux_outils", timeoutTicks = 700)
    public static void p110_deux_outils(GameTestHelper h) {
        Gt.begin(h);
        PatchP110MetiersTests.Hamlet m = new PatchP110MetiersTests.Hamlet(h, Gt.BORDER_SIZE);
        m.level.setDayTime(3000L);
        JobKind kind = null;
        BenchRecipe pick = null;
        for (JobKind k : JobKind.values()) {
            if (k.bench == null || k == JobKind.MILL || pick != null) {
                continue;
            }
            for (BenchRecipe r : CraftActivity.recipes(m.level, k)) {
                if (r.tools().size() == 2 && r.ingredients().size() <= 2 && r.result().getMaxStackSize() > 1
                    && r.ingredients().stream().allMatch(c -> c.ingredient().getItems().length > 0)) {
                    kind = k;
                    pick = r;
                    break;
                }
            }
        }
        Gt.check(pick != null, "une recette a deux outils");
        final BenchRecipe r = pick;
        m.job(kind, 1, 1, 8, 8, ItemStack.EMPTY);
        m.tile.product(r.getId().toString())[0] = 1;
        Gt.equal(2, JobTools.missing(m.level, m.tile).size(), "deux outils manquent");
        JobStatus.Check c = JobStatus.checks(m.level, m.tile).stream().filter(x -> x.id().equals("tool")).findFirst().orElseThrow();
        Gt.equal(JobStatus.BAD, c.state(), "case Outil en rouge");
        ChestBlockEntity chest = m.chestTile();
        int slot = 0;
        for (BenchRecipe.Counted in : r.ingredients()) {
            chest.setItem(slot++, in.ingredient().getItems()[0].copyWithCount(Math.min(64, in.count() * 2)));
        }
        for (Ingredient i : r.tools()) {
            chest.setItem(slot++, i.getItems()[0].copy());
        }
        m.spawn(5, 5);
        h.succeedWhen(() -> {
            Gt.check(m.count(s -> ItemStack.isSameItemSameTags(s, r.result())) >= r.result().getCount(), "produit au coffre (" + r.getId() + " ; " + m.why() + ")");
            Gt.check(JobTools.missing(m.level, m.tile).isEmpty(), "les deux outils sont dans leurs cases");
            m.clean();
        });
    }
}
