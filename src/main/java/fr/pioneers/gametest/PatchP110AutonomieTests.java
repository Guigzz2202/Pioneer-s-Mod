package fr.pioneers.gametest;

import com.mojang.authlib.GameProfile;
import fr.pioneers.society.village.job.JobKind;
import fr.pioneers.society.village.job.JobTile;
import fr.pioneers.society.village.job.MineActivity;
import fr.pioneers.society.village.job.Supply;
import fr.pioneers.society.village.parcel.Parcel;
import fr.pioneers.society.village.parcel.ParcelType;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * 1.1.0 (lot 13, autonomie des metiers) : la provenance des manques, le depot depuis l'inventaire du joueur, l'ouvrier bloque qui va chercher
 * ce qui manque chez un autre bloc metier, l'artisan qui fait lui-meme une entree qui lui manque (recette non cochee), la commande « faire N »
 * et le minerai vise de la Mine. Chaque test fixe l'heure (Hamlet : 8 h) et nettoie.
 */
@GameTestHolder("pioneers")
@PrefixGameTestTemplate(false)
public final class PatchP110AutonomieTests {

    private PatchP110AutonomieTests() {
    }

    static int countAt(GameTestHelper h, BlockPos chest, Predicate<ItemStack> m) {
        ChestBlockEntity c = (ChestBlockEntity) h.getLevel().getBlockEntity(h.absolutePos(chest));
        int n = 0;
        for (int i = 0; i < c.getContainerSize(); i++) {
            if (m.test(c.getItem(i))) {
                n += c.getItem(i).getCount();
            }
        }
        return n;
    }

    static Item item(String id) {
        return BuiltInRegistries.ITEM.get(new ResourceLocation(id));
    }

    /** Une Ferme (1,1)-(4,4) et son Champ (7,1)-(11,5), une terre labouree vide : elle demande 16 graines de ble. */
    static void farm(PatchP110MetiersTests.Hamlet m, GameTestHelper h) {
        m.job(JobKind.FARM, 1, 1, 4, 4, new ItemStack(Items.STONE_HOE));
        m.parcel(7, 1, 11, 5, ParcelType.UNTYPED);
        m.zone("field", 7, 1);
        h.setBlock(new BlockPos(9, 1, 3), Blocks.WATER);
        h.setBlock(new BlockPos(10, 1, 3), Blocks.FARMLAND);
    }

    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_provenance", timeoutTicks = 40)
    public static void p110_provenance(GameTestHelper h) {
        Gt.begin(h);
        PatchP110MetiersTests.Hamlet m = new PatchP110MetiersTests.Hamlet(h, Gt.BORDER_SIZE);
        farm(m, h);
        JobTile farm = m.tile;
        //un autre bloc metier (Atelier du carrier) a 20 graines de ble qui ne lui servent a rien
        m.job(JobKind.QUARRY_HUT, 1, 8, 4, 11, new ItemStack(Items.STONE_PICKAXE));
        m.chestTile().setItem(0, new ItemStack(PatchP110MetiersTests.seeds(), 20));
        JobTile quarry = m.tile;
        h.runAfterDelay(5, () -> {
            List<Supply.Need> ns = Supply.needs(h.getLevel(), farm);
            Supply.Need seeds = null, hoe = null;
            for (Supply.Need n : ns) {
                if (n.item() == PatchP110MetiersTests.seeds()) {
                    seeds = n;
                } else if (n.item() == JobKind.FARM.spareTool()) {
                    hoe = n;
                }
            }
            Gt.check(seeds != null, "graines demandees (" + ns + ")");
            Gt.equal(16, seeds.missing(), "16 graines manquent");
            Gt.equal(Supply.Where.STOCKED, seeds.where(), "graines chez l'Atelier du carrier");
            Gt.equal(quarry.getBlockPos(), seeds.from(), "depuis l'Atelier du carrier");
            Gt.check(hoe != null && hoe.where() == Supply.Where.PLAYER, "houe de rechange : personne n'en fait (" + ns + ")");
            m.clean();
            h.succeed();
        });
    }

    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_depot_main", timeoutTicks = 40)
    public static void p110_depot_main(GameTestHelper h) {
        Gt.begin(h);
        PatchP110MetiersTests.Hamlet m = new PatchP110MetiersTests.Hamlet(h, Gt.BORDER_SIZE);
        farm(m, h);
        FakePlayer p = FakePlayerFactory.get(h.getLevel(), new GameProfile(UUID.randomUUID(), "gt_depot"));
        p.getInventory().clearContent();
        p.getInventory().add(new ItemStack(PatchP110MetiersTests.seeds(), 20));
        p.getInventory().add(new ItemStack(Items.DIRT, 10));
        int n = Supply.deposit(h.getLevel(), m.tile, p.getInventory());
        Gt.equal(16, n, "16 graines deposees (le manque, pas plus)");
        Gt.equal(16, m.count(s -> s.is(PatchP110MetiersTests.seeds())), "graines au coffre de la Ferme");
        Gt.equal(4, p.getInventory().countItem(PatchP110MetiersTests.seeds()), "le reste dans l'inventaire");
        Gt.equal(10, p.getInventory().countItem(Items.DIRT), "rien d'autre n'est pris");
        p.getInventory().clearContent();
        m.clean();
        h.succeed();
    }

    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_va_chercher", timeoutTicks = 900)
    public static void p110_va_chercher(GameTestHelper h) {
        Gt.begin(h);
        PatchP110MetiersTests.Hamlet m = new PatchP110MetiersTests.Hamlet(h, Gt.BORDER_SIZE);
        farm(m, h);
        JobTile farm = m.tile;
        BlockPos farmChest = m.chest;
        m.job(JobKind.QUARRY_HUT, 1, 8, 4, 11, new ItemStack(Items.STONE_PICKAXE));
        BlockPos quarryChest = m.chest;
        m.chestTile().setItem(0, new ItemStack(PatchP110MetiersTests.seeds(), 20));
        //le Fermier n'a pas de graine : il va les chercher a l'Atelier du carrier, les range, puis seme
        m.tile = farm;
        m.chest = farmChest;
        m.spawn(5, 5);
        h.succeedWhen(() -> {
            Gt.check(countAt(h, quarryChest, s -> s.is(PatchP110MetiersTests.seeds())) == 4, "16 graines prises chez le carrier (" + m.why() + ", carrier "
                                                                                  + countAt(h, quarryChest, s -> s.is(PatchP110MetiersTests.seeds())) + ", ferme "
                                                                                  + m.count(s -> s.is(PatchP110MetiersTests.seeds())) + ", porte "
                                                                                  + m.worker.getInventory().countItem(PatchP110MetiersTests.seeds()) + ", sautes "
                                                                                  + farm.skip.keySet() + ", manques " + Supply.needs(h.getLevel(), farm)
                                                                                  + ", journal " + journal(farm) + ")");
            Gt.check(h.getBlockState(new BlockPos(10, 2, 3)).getBlock() instanceof net.minecraft.world.level.block.CropBlock, "ble seme");
            m.clean();
        });
    }

    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_artisan_chaine", timeoutTicks = 900)
    public static void p110_artisan_chaine(GameTestHelper h) {
        Gt.begin(h);
        PatchP110MetiersTests.Hamlet m = new PatchP110MetiersTests.Hamlet(h, Gt.BORDER_SIZE);
        m.job(JobKind.CARPENTER_WORKSHOP, 1, 1, 4, 4, new ItemStack(item("pioneers:iron_saw")));
        //dalles cochees (garder 6) ; aucune planche, deux buches : il fait les planches lui-meme (recette non cochee), puis les dalles
        int[] slab = m.tile.product("pioneers:vanilla/oak_slab");
        slab[0] = 1;
        slab[1] = 6;
        m.chestTile().setItem(0, new ItemStack(Items.OAK_LOG, 2));
        m.spawn(5, 5);
        h.succeedWhen(() -> {
            Gt.check(m.count(s -> s.is(Items.OAK_SLAB)) >= 6, "dalles faites (" + m.why() + ", planches " + m.count(s -> s.is(Items.OAK_PLANKS)) + ")");
            m.clean();
        });
    }

    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_faire_n", timeoutTicks = 900)
    public static void p110_faire_n(GameTestHelper h) {
        Gt.begin(h);
        PatchP110MetiersTests.Hamlet m = new PatchP110MetiersTests.Hamlet(h, Gt.BORDER_SIZE);
        m.job(JobKind.CARPENTER_WORKSHOP, 1, 1, 4, 4, new ItemStack(item("pioneers:iron_saw")));
        //aucune recette cochee : la commande « faire 2 » de planches, puis plus rien
        m.tile.make.put("pioneers:bronze/bench/planks_oak", 2);
        m.chestTile().setItem(0, new ItemStack(Items.OAK_LOG, 3));
        m.spawn(5, 5);
        h.succeedWhen(() -> {
            Gt.equal(12, m.count(s -> s.is(Items.OAK_PLANKS)), "deux fabrications (" + m.why() + ")");
            Gt.check(m.tile.make.isEmpty(), "commande terminee");
            Gt.equal(1, m.count(s -> s.is(Items.OAK_LOG)), "une buche reste");
            m.clean();
        });
    }

    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_mine_cible", timeoutTicks = 40)
    public static void p110_mine_cible(GameTestHelper h) {
        Gt.begin(h);
        PatchP110MetiersTests.Hamlet m = new PatchP110MetiersTests.Hamlet(h, Gt.BORDER_SIZE);
        m.job(JobKind.MINE, 1, 1, 4, 4, new ItemStack(Items.STONE_PICKAXE));
        Parcel s = m.parcel(7, 1, 11, 5, ParcelType.UNTYPED);
        //1.1.0 (lot 17) : la Mine rend les objets du mod qui remplacent les minerais vanilla
        Item rawGold = net.minecraft.core.registries.BuiltInRegistries.ITEM.get(fr.pioneers.Pioneers.rl("raw_gold"));
        Item rawIron = net.minecraft.core.registries.BuiltInRegistries.ITEM.get(fr.pioneers.Pioneers.rl("raw_iron"));
        int gold = weight(MineActivity.weighted(h.getLevel(), m.tile, s, -20), rawGold);
        Gt.equal(20, gold, "or : poids 20 au fond sans minerai vise");
        m.tile.settings.putString("ore", "pioneers:raw_gold");
        Gt.equal(rawGold, MineActivity.target(m.tile), "minerai vise");
        //un reglage d'avant (minerai vanilla) vise l'objet du mod qui le remplace
        m.tile.settings.putString("ore", "minecraft:raw_gold");
        Gt.equal(rawGold, MineActivity.target(m.tile), "minerai vise d'avant (vanilla)");
        Gt.equal(20 * MineActivity.TARGET_WEIGHT, weight(MineActivity.weighted(h.getLevel(), m.tile, s, -20), rawGold), "or vise : poids x3");
        Gt.equal(30, weight(MineActivity.weighted(h.getLevel(), m.tile, s, -20), rawIron), "le fer garde son poids");
        m.clean();
        h.succeed();
    }

    static String journal(JobTile t) {
        StringBuilder b = new StringBuilder();
        for (fr.pioneers.society.village.job.JobRecords.Entry e : t.records.log()) {
            b.append(e.key()).append(e.args()).append(' ');
        }
        return b.toString();
    }

    static int weight(List<MineActivity.Ore> t, Item it) {
        for (MineActivity.Ore o : t) {
            if (o.item() == it) {
                return o.weight();
            }
        }
        return -1;
    }
}
