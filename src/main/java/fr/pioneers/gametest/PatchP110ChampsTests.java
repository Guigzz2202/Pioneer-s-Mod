package fr.pioneers.gametest;

import com.mojang.authlib.GameProfile;
import fr.pioneers.core.profile.RpActions;
import fr.pioneers.core.profile.RpNet;
import fr.pioneers.farm.animal.AnimalData;
import fr.pioneers.farm.animal.PiAnimals;
import fr.pioneers.society.village.job.JobKind;
import fr.pioneers.society.village.job.LumberActivity;
import fr.pioneers.society.village.parcel.Parcel;
import fr.pioneers.society.village.parcel.ParcelRules;
import fr.pioneers.society.village.parcel.ParcelType;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.entity.animal.Sheep;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * 1.1.0 (lot 12, metiers complets) : l'Enclos (bloc metier, parcelle Enclos a elle seule, ancien piquet migre), l'Eleveur (reproduction
 * d'un couple vers le troupeau voulu, traite, abattage du surplus), les essences du Bosquet, la canne a sucre et les fruits des tiges du
 * Champ, les minerais de la Carriere et les reglages des ecrans de parcelles. Chaque test fixe l'heure (Hamlet : 8 h) et nettoie.
 */
@GameTestHolder("pioneers")
@PrefixGameTestTemplate(false)
public final class PatchP110ChampsTests {

    private PatchP110ChampsTests() {
    }

    private static <T extends Animal> T animal(GameTestHelper h, EntityType<T> type, int x, int z, boolean male) {
        T a = type.create(h.getLevel());
        BlockPos at = Gt.standing(h.getLevel(), h.absolutePos(new BlockPos(x, 2, z)));
        a.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0, 0);
        h.getLevel().addFreshEntity(a);
        AnimalData d = PiAnimals.get(a);
        if (d != null) {
            //donnees deja tirees : le sexe et la minuterie du lait ne sont pas retires au premier tick
            d.init = true;
            d.male = male;
            d.hunger = 100;
            d.thirst = 100;
        }
        return a;
    }

    /** Cloture de chene autour des cases relatives (x0, z0)..(x1, z1) (sol a la hauteur 1). */
    private static void fence(GameTestHelper h, int x0, int z0, int x1, int z1) {
        for (int x = x0 - 1; x <= x1 + 1; x++) {
            for (int z = z0 - 1; z <= z1 + 1; z++) {
                if (x == x0 - 1 || x == x1 + 1 || z == z0 - 1 || z == z1 + 1) {
                    h.setBlock(new BlockPos(x, 2, z), Blocks.OAK_FENCE);
                }
            }
        }
    }

    private static List<Animal> animals(PatchP110MetiersTests.Hamlet m, Parcel pen) {
        return m.level.getEntitiesOfClass(Animal.class, pen.box(), Animal::isAlive);
    }

    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_enclos", timeoutTicks = 40)
    public static void p110_enclos(GameTestHelper h) {
        Gt.begin(h);
        PatchP110MetiersTests.Hamlet m = new PatchP110MetiersTests.Hamlet(h, Gt.BORDER_SIZE);
        m.job(JobKind.ANIMAL_PEN, 1, 1, 8, 8, ItemStack.EMPTY);
        Parcel pen = m.parcels.get(0);
        Gt.equal(ParcelType.PEN, pen.type(), "le bloc Enclos fait un Enclos");
        Gt.check(ParcelRules.fault(pen, fr.pioneers.society.village.parcel.ParcelData.get(m.level).map()) == null, "rien a rattacher");
        Gt.equal(1, m.tile.works(m.level, pen).size(), "l'Enclos est sa propre parcelle de travail");
        //un ancien piquet d'Enclos (monde d'avant) : migre au chargement
        CompoundTag old = pen.save();
        net.minecraft.nbt.ListTag bl = new net.minecraft.nbt.ListTag();
        CompoundTag e = net.minecraft.nbt.NbtUtils.writeBlockPos(h.absolutePos(new BlockPos(3, 2, 3)));
        e.putString("b", "zone:pen");
        bl.add(e);
        old.put("blocks", bl);
        old.putInt("attached", 7);
        Parcel back = Parcel.load(old);
        Gt.equal(ParcelType.PEN, back.type(), "piquet migre : Enclos");
        Gt.equal(-1, back.attached, "plus rattache a la Ferme");
        m.clean();
        h.succeed();
    }

    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_eleveur_reproduction", timeoutTicks = 900)
    public static void p110_eleveur_reproduction(GameTestHelper h) {
        Gt.begin(h);
        PatchP110MetiersTests.Hamlet m = new PatchP110MetiersTests.Hamlet(h, Gt.BORDER_SIZE);
        m.job(JobKind.ANIMAL_PEN, 1, 1, 8, 8, ItemStack.EMPTY);
        fence(h, 1, 1, 8, 8);
        Parcel pen = m.parcels.get(0);
        m.chestTile().setItem(0, new ItemStack(Items.WHEAT, 16));
        Cow a = animal(h, EntityType.COW, 4, 4, true), b = animal(h, EntityType.COW, 5, 5, false);
        m.tile.product("herd:cow")[1] = 3;
        m.spawn(3, 6);
        h.succeedWhen(() -> {
            Gt.check(animals(m, pen).size() >= 3, "un veau est ne (" + animals(m, pen).size() + " betes, " + m.tile.status + ")");
            Gt.check(m.count(s -> s.is(Items.WHEAT)) <= 14, "deux rations prises");
            a.discard();
            b.discard();
            animals(m, pen).forEach(Animal::discard);
            m.clean();
        });
    }

    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_eleveur_surplus", timeoutTicks = 900)
    public static void p110_eleveur_surplus(GameTestHelper h) {
        Gt.begin(h);
        PatchP110MetiersTests.Hamlet m = new PatchP110MetiersTests.Hamlet(h, Gt.BORDER_SIZE);
        m.job(JobKind.ANIMAL_PEN, 1, 1, 8, 8, ItemStack.EMPTY);
        fence(h, 1, 1, 8, 8);
        Parcel pen = m.parcels.get(0);
        for (int i = 0; i < 3; i++) {
            animal(h, EntityType.SHEEP, 3 + i, 4, i == 0);
        }
        Sheep named = animal(h, EntityType.SHEEP, 6, 6, false);
        named.setCustomName(net.minecraft.network.chat.Component.literal("Gaston"));
        m.tile.product("herd:sheep")[1] = 2;
        m.spawn(3, 6);
        h.succeedWhen(() -> {
            List<Animal> left = animals(m, pen);
            Gt.check(left.size() <= 2, "surplus abattu (" + left.size() + ")");
            //la bete peut avoir ete remplacee par l'entite de sa race (meme nom) : on la cherche par son nom
            Gt.check(left.stream().anyMatch(a -> a.hasCustomName() && "Gaston".equals(a.getCustomName().getString())), "la bete nommee est epargnee");
            left.forEach(Animal::discard);
            m.clean();
        });
    }

    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_eleveur_traite", timeoutTicks = 600)
    public static void p110_eleveur_traite(GameTestHelper h) {
        Gt.begin(h);
        PatchP110MetiersTests.Hamlet m = new PatchP110MetiersTests.Hamlet(h, Gt.BORDER_SIZE);
        m.job(JobKind.ANIMAL_PEN, 1, 1, 8, 8, ItemStack.EMPTY);
        fence(h, 1, 1, 8, 8);
        Parcel pen = m.parcels.get(0);
        Cow cow = animal(h, EntityType.COW, 5, 5, false);
        AnimalData d = PiAnimals.get(cow);
        Gt.check(d != null, "donnees de la vache");
        d.produce = 1;
        d.milkTimer = 0;
        m.tile.product("herd:cow")[0] = 0;
        m.chestTile().setItem(0, new ItemStack(Items.BUCKET, 2));
        m.spawn(3, 6);
        h.succeedWhen(() -> {
            Gt.check(m.count(s -> s.is(Items.MILK_BUCKET)) >= 1, "seau de lait au coffre (" + m.tile.status + ")");
            Gt.check(m.count(s -> s.is(Items.BUCKET)) <= 1, "seau vide pris");
            cow.discard();
            animals(m, pen).forEach(Animal::discard);
            m.clean();
        });
    }

    /** Un arbre mur : tronc de 4 buches sur la terre, chapeau de feuilles. */
    private static void tree(GameTestHelper h, int x, int z, net.minecraft.world.level.block.Block log, net.minecraft.world.level.block.Block leaves) {
        h.setBlock(new BlockPos(x, 1, z), Blocks.DIRT);
        for (int y = 2; y <= 5; y++) {
            h.setBlock(new BlockPos(x, y, z), log);
        }
        for (BlockPos q : BlockPos.betweenClosed(new BlockPos(x - 1, 5, z - 1), new BlockPos(x + 1, 6, z + 1))) {
            if (!(q.getX() == x && q.getZ() == z && q.getY() == 5)) {
                h.setBlock(q, leaves.defaultBlockState().setValue(LeavesBlock.PERSISTENT, false));
            }
        }
    }

    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_bosquet_essences", timeoutTicks = 900)
    public static void p110_bosquet_essences(GameTestHelper h) {
        Gt.begin(h);
        PatchP110MetiersTests.Hamlet m = new PatchP110MetiersTests.Hamlet(h, Gt.BORDER_SIZE);
        m.job(JobKind.LUMBER_CAMP, 1, 1, 4, 4, new ItemStack(Items.IRON_AXE));
        Parcel grove = m.parcel(6, 1, 12, 7, ParcelType.UNTYPED);
        m.zone("grove", 6, 1);
        tree(h, 8, 4, Blocks.OAK_LOG, Blocks.OAK_LEAVES);
        tree(h, 11, 4, Blocks.BIRCH_LOG, Blocks.BIRCH_LEAVES);
        Gt.equal(Items.BIRCH_SAPLING, LumberActivity.saplingFor(Blocks.BIRCH_LOG.defaultBlockState()), "pousse du bouleau");
        net.minecraft.nbt.ListTag fell = new net.minecraft.nbt.ListTag();
        fell.add(net.minecraft.nbt.StringTag.valueOf("minecraft:birch_sapling"));
        grove.settings.put("fell", fell);
        grove.settings.putBoolean("no_reforest", true);
        m.spawn(5, 5);
        h.succeedWhen(() -> {
            Gt.check(m.count(s -> s.is(Items.BIRCH_LOG)) >= 4, "bouleau abattu (" + m.tile.status + ")");
            h.assertBlockPresent(Blocks.OAK_LOG, new BlockPos(8, 2, 4));
            Gt.equal(0, m.count(s -> s.is(Items.OAK_LOG)), "le chene reste sur pied");
            m.clean();
        });
    }

    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_champ_canne", timeoutTicks = 900)
    public static void p110_champ_canne(GameTestHelper h) {
        Gt.begin(h);
        PatchP110MetiersTests.Hamlet m = new PatchP110MetiersTests.Hamlet(h, Gt.BORDER_SIZE);
        m.job(JobKind.FARM, 1, 1, 4, 4, new ItemStack(Items.STONE_HOE));
        Parcel field = m.parcel(7, 1, 11, 5, ParcelType.UNTYPED);
        m.zone("field", 7, 1);
        field.settings.putString("crop", "minecraft:sugar_cane");
        h.setBlock(new BlockPos(9, 1, 3), Blocks.WATER);
        //de la terre, pas du sable (le sable tomberait sous le gabarit)
        h.setBlock(new BlockPos(10, 1, 3), Blocks.DIRT);
        for (int y = 2; y <= 4; y++) {
            h.setBlock(new BlockPos(10, y, 3), Blocks.SUGAR_CANE);
        }
        //une pumpkin mure sur la terre (fruit d'une tige) : cueillie aussi, le Champ change de plante
        h.setBlock(new BlockPos(8, 2, 5), Blocks.PUMPKIN);
        m.spawn(5, 5);
        h.succeedWhen(() -> {
            Gt.check(m.count(s -> s.is(Items.SUGAR_CANE)) >= 2, "canne coupee (" + m.tile.status + ")");
            h.assertBlockPresent(Blocks.SUGAR_CANE, new BlockPos(10, 2, 3));
            h.assertBlockNotPresent(Blocks.SUGAR_CANE, new BlockPos(10, 3, 3));
            Gt.check(m.count(s -> s.is(Items.PUMPKIN)) >= 1, "citrouille cueillie");
            m.clean();
        });
    }

    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_carriere_minerai", timeoutTicks = 1200)
    public static void p110_carriere_minerai(GameTestHelper h) {
        Gt.begin(h);
        PatchP110MetiersTests.Hamlet m = new PatchP110MetiersTests.Hamlet(h, Gt.BORDER_SIZE);
        m.job(JobKind.QUARRY_HUT, 1, 1, 4, 4, new ItemStack(Items.IRON_PICKAXE));
        Parcel q = m.parcel(7, 1, 10, 4, ParcelType.UNTYPED);
        m.zone("quarry", 7, 1);
        q.heights(2, 0);
        for (BlockPos p : BlockPos.betweenClosed(new BlockPos(8, 2, 2), new BlockPos(9, 2, 3))) {
            h.setBlock(p, Blocks.STONE);
        }
        h.setBlock(new BlockPos(9, 2, 3), Blocks.IRON_ORE);
        m.spawn(5, 5);
        h.succeedWhen(() -> {
            //le fer brut vanilla devient celui du mod (pioneers:raw_iron) : on compte par son nom
            Gt.check(m.count(s -> net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(s.getItem()).getPath().equals("raw_iron")) >= 1, "minerai garde (" + m.tile.status + ", bloc " + h.getBlockState(new BlockPos(9, 2, 3))
                                                              + ", pierre " + m.count(s -> s.is(Items.COBBLESTONE)) + ", parcelle " + q.y0 + ".." + q.y1
                                                              + " base " + q.base + " type " + q.type() + ")");
            m.clean();
        });
    }

    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_parcelles_metiers", timeoutTicks = 40)
    public static void p110_parcelles_metiers(GameTestHelper h) {
        Gt.begin(h);
        PatchP110MetiersTests.Hamlet m = new PatchP110MetiersTests.Hamlet(h, Gt.BORDER_SIZE);
        m.job(JobKind.LUMBER_CAMP, 1, 1, 4, 4, ItemStack.EMPTY);
        Parcel grove = m.parcel(6, 1, 12, 7, ParcelType.UNTYPED);
        m.zone("grove", 6, 1);
        FakePlayer p = FakePlayerFactory.get(m.level, new GameProfile(m.village.founder, "gt_maire"));
        CompoundTag t = new CompoundTag();
        t.putInt("id", grove.id);
        t.putString("op", "flag");
        t.putString("name", "leaves");
        RpNet.dispatch(p, RpActions.PARCEL_EDIT, t);
        Gt.check(grove.settings.getBoolean("leaves"), "feuillage aux cisailles");
        CompoundTag f = new CompoundTag();
        f.putInt("id", grove.id);
        f.putString("op", "flag");
        f.putString("name", "fertilize");
        RpNet.dispatch(p, RpActions.PARCEL_EDIT, f);
        Gt.check(!grove.settings.contains("fertilize"), "reglage d'un autre type refuse");
        CompoundTag sp = new CompoundTag();
        sp.putInt("id", grove.id);
        sp.putString("op", "species");
        sp.putString("item", "minecraft:spruce_sapling");
        RpNet.dispatch(p, RpActions.PARCEL_EDIT, sp);
        Gt.equal(1, grove.settings.getList("fell", net.minecraft.nbt.Tag.TAG_STRING).size(), "une essence cochee");
        RpNet.dispatch(p, RpActions.PARCEL_EDIT, sp);
        Gt.equal(0, grove.settings.getList("fell", net.minecraft.nbt.Tag.TAG_STRING).size(), "decochee");
        CompoundTag pl = new CompoundTag();
        pl.putInt("id", grove.id);
        pl.putString("op", "plant");
        pl.putString("item", "minecraft:dark_oak_sapling");
        RpNet.dispatch(p, RpActions.PARCEL_EDIT, pl);
        Gt.equal("minecraft:dark_oak_sapling", grove.settings.getString("plant"), "pousse du reboisement");
        Gt.check(fr.pioneers.society.village.job.FarmActivity.isSeed(Items.SUGAR_CANE) && fr.pioneers.society.village.job.FarmActivity.isSeed(Items.MELON_SEEDS)
                 && fr.pioneers.society.village.job.FarmActivity.isSeed(Items.SWEET_BERRIES) && fr.pioneers.society.village.job.FarmActivity.isSeed(Items.BAMBOO),
              "graines du Champ : canne, tiges, baies, bambou");
        m.clean();
        h.succeed();
    }
}
