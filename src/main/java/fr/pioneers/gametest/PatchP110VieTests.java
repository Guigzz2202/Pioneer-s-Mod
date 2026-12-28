package fr.pioneers.gametest;

import fr.pioneers.society.habitant.HabitantComfort;
import fr.pioneers.society.habitant.HabitantEntity;
import fr.pioneers.society.habitant.HabitantLook;
import fr.pioneers.society.habitant.HabitantNeeds;
import fr.pioneers.society.habitant.HabitantSchedule;
import fr.pioneers.society.habitant.HabitantState;
import fr.pioneers.society.habitant.HabitantTypes;
import fr.pioneers.society.village.VillageCatalog;
import fr.pioneers.society.village.job.JobKind;
import fr.pioneers.society.village.parcel.Parcel;
import fr.pioneers.society.village.parcel.ParcelData;
import fr.pioneers.society.village.parcel.ParcelType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * 1.1.0 (lot 14, vie au village) : le confort d'une Maison, l'humeur (fete, deuil) et la vitesse du travail, le jour de repos, le depart
 * d'un habitant malheureux, le repas assis a la Cuisine et les noms par sexe. Chaque test fixe l'heure dont il depend et nettoie.
 */
@GameTestHolder("pioneers")
@PrefixGameTestTemplate(false)
public final class PatchP110VieTests {

    private PatchP110VieTests() {
    }

    static void bed(GameTestHelper h, BlockPos foot) {
        BlockState bed = Blocks.RED_BED.defaultBlockState().setValue(BedBlock.FACING, Direction.SOUTH);
        h.setBlock(foot, bed.setValue(BedBlock.PART, BedPart.FOOT));
        h.setBlock(foot.south(), bed.setValue(BedBlock.PART, BedPart.HEAD));
    }

    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_confort", timeoutTicks = 40)
    public static void p110_confort(GameTestHelper h) {
        Gt.begin(h);
        PatchP110MetiersTests.Hamlet m = new PatchP110MetiersTests.Hamlet(h, Gt.BORDER_SIZE);
        Parcel p = m.parcel(1, 1, 5, 5, ParcelType.UNTYPED);
        bed(h, new BlockPos(2, 2, 2));
        //un toit au-dessus du lit, une lanterne, une chaise, un tapis, un coffre ; pas de table
        h.setBlock(new BlockPos(2, 5, 2), Blocks.STONE);
        h.setBlock(new BlockPos(2, 5, 3), Blocks.STONE);
        h.setBlock(new BlockPos(4, 2, 4), Blocks.LANTERN);
        h.setBlock(new BlockPos(4, 2, 2), BuiltInRegistries.BLOCK.get(new ResourceLocation("pioneers", "oak_chair")));
        h.setBlock(new BlockPos(3, 2, 4), Blocks.WHITE_CARPET);
        h.setBlock(new BlockPos(5, 2, 5), Blocks.CHEST);
        p.beds = ParcelData.countBeds(h.getLevel(), p);
        Gt.equal(ParcelType.HOUSE, p.type(), "une Maison");
        HabitantComfort.Report r = HabitantComfort.report(h.getLevel(), p);
        Gt.equal(30, (int) r.got().getOrDefault(HabitantComfort.Item.BEDS, 0), "lit");
        Gt.equal(10, (int) r.got().getOrDefault(HabitantComfort.Item.LIGHT, 0), "lumiere");
        Gt.equal(10, (int) r.got().getOrDefault(HabitantComfort.Item.SEAT, 0), "siege");
        Gt.equal(0, (int) r.got().getOrDefault(HabitantComfort.Item.TABLE, 0), "pas de table");
        Gt.equal(5, (int) r.got().getOrDefault(HabitantComfort.Item.STORAGE, 0), "rangement");
        Gt.equal(10, (int) r.got().getOrDefault(HabitantComfort.Item.ROOF, 0), "toit");
        Gt.equal(5, (int) r.got().getOrDefault(HabitantComfort.Item.DECOR, 0), "decor : une sorte");
        Gt.equal(10, (int) r.got().getOrDefault(HabitantComfort.Item.SPACE, 0), "place");
        Gt.equal(80, r.score(), "confort 80");
        Gt.equal(HabitantComfort.HOMELESS, HabitantComfort.of(h.getLevel(), null), "sans lit : 20");
        m.clean();
        h.succeed();
    }

    @GameTest(template = Gt.SMALL, batch = "pioneers_p110_humeur", timeoutTicks = 20)
    public static void p110_humeur(GameTestHelper h) {
        Gt.begin(h);
        Gt.equal(70, HabitantNeeds.speed(2), "malheureux : 70 %");
        Gt.equal(100, HabitantNeeds.speed(6), "humeur moyenne : 100 %");
        Gt.equal(115, HabitantNeeds.speed(10), "comble : 115 %");
        Gt.equal(143, HabitantNeeds.ticks(100, 1), "geste plus long malheureux");
        Gt.equal(87, HabitantNeeds.ticks(100, 10), "geste plus court heureux");
        int[] needs = {70, 70, 70, 70, 70};
        Gt.equal(7, HabitantNeeds.mood(needs), "humeur 7");
        Gt.equal(8, HabitantNeeds.mood(needs, true, false), "fete : +1");
        Gt.equal(5, HabitantNeeds.mood(needs, false, true), "deuil : -2");
        Gt.equal(0, HabitantNeeds.mood(new int[]{0, 0, 0, 0, 0}, false, true), "jamais sous 0");
        Gt.check(HabitantSchedule.restDay(6) && !HabitantSchedule.restDay(7) && HabitantSchedule.restDay(13), "repos : un jour sur sept");
        h.succeed();
    }

    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_depart", timeoutTicks = 40)
    public static void p110_depart(GameTestHelper h) {
        Gt.begin(h);
        PatchP110MetiersTests.Hamlet m = new PatchP110MetiersTests.Hamlet(h, Gt.BORDER_SIZE);
        m.job(JobKind.QUARRY_HUT, 1, 1, 4, 4, new ItemStack(Items.STONE_PICKAXE));
        m.spawn(5, 5);
        HabitantEntity w = m.worker;
        w.data().village = m.village.founder;
        m.village.habitants.put(w.getUUID(), new net.minecraft.nbt.CompoundTag());
        w.leave(h.getLevel());
        Gt.check(w.data().village == null && w.data().leaving, "il part");
        Gt.equal(HabitantState.LEAVING, w.data().state, "etat : quitte le village");
        Gt.check(m.tile.workers.isEmpty() && w.data().job == null, "poste rendu");
        Gt.check(!m.village.habitants.containsKey(w.getUUID()), "plus au registre du village");
        m.clean();
        h.succeed();
    }

    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_repas_assis", timeoutTicks = 600)
    public static void p110_repas_assis(GameTestHelper h) {
        Gt.begin(h);
        PatchP110MetiersTests.Hamlet m = new PatchP110MetiersTests.Hamlet(h, Gt.BORDER_SIZE);
        //midi (heure du repas) du jour 20 : une Cuisine avec une chaise et du pain. Jour 20 et non 0 : une naissance au jour 0 - 10 serait
        //negative, et une naissance negative fait retirer les traits au tick suivant (Matinal : repas une heure plus tot, test au hasard)
        h.getLevel().setDayTime(24000L * 20 + 6000L);
        m.job(JobKind.VILLAGE_KITCHEN, 1, 1, 6, 6, ItemStack.EMPTY);
        m.chestTile().setItem(0, new ItemStack(Items.BREAD, 4));
        h.setBlock(new BlockPos(3, 2, 3), BuiltInRegistries.BLOCK.get(new ResourceLocation("pioneers", "oak_chair")));
        m.spawn(8, 8);
        long today = HabitantSchedule.day(h.getLevel().getDayTime());
        //ni Matinal (repas une heure plus tot) ni traits tires plus tard ; habitant du village
        m.worker.data().bornDay = today - 10;
        m.worker.data().traits.clear();
        m.worker.data().village = m.village.founder;
        boolean[] sat = {false};
        h.onEachTick(() -> sat[0] |= m.worker.isPassenger());
        h.succeedWhen(() -> {
            Gt.check(m.worker.data().ateDay == today, "repas pris (" + m.worker.data().state + ", " + m.worker.phase() + ", matinal "
                                                      + m.worker.data().has(fr.pioneers.society.habitant.HabitantData.Trait.EARLY_BIRD) + ")");
            Gt.equal(3, m.count(s -> s.is(Items.BREAD)), "un pain mange");
            Gt.check(sat[0], "assis sur la chaise");
            m.clean();
        });
    }

    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_deuil", timeoutTicks = 40)
    public static void p110_deuil(GameTestHelper h) {
        Gt.begin(h);
        HabitantEntity a = HabitantTypes.HABITANT.get().create(h.getLevel());
        HabitantEntity b = HabitantTypes.HABITANT.get().create(h.getLevel());
        BlockPos at = Gt.standing(h.getLevel(), h.absolutePos(new BlockPos(3, 2, 3)));
        a.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0, 0);
        b.moveTo(at.getX() + 2.5, at.getY(), at.getZ() + 0.5, 0, 0);
        h.getLevel().addFreshEntity(a);
        h.getLevel().addFreshEntity(b);
        a.data().spouse = b.getUUID();
        b.data().spouse = a.getUUID();
        long today = HabitantSchedule.day(h.getLevel().getDayTime());
        int before = b.mood();
        a.die(h.getLevel().damageSources().generic());
        Gt.equal(today + 3, b.data().mournUntil, "trois jours de deuil");
        Gt.check(b.data().spouse == null, "veuf");
        Gt.equal(Math.max(0, before - 2), b.mood(), "humeur -2");
        a.discard();
        b.discard();
        h.succeed();
    }

    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_noms_par_sexe", timeoutTicks = 40)
    public static void p110_noms_par_sexe(GameTestHelper h) {
        Gt.begin(h);
        int women = 0, men = 0;
        for (int i = 0; i < 12; i++) {
            HabitantEntity e = HabitantTypes.HABITANT.get().create(h.getLevel());
            BlockPos at = Gt.standing(h.getLevel(), h.absolutePos(new BlockPos(1 + i, 2, 3)));
            e.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0, 0);
            h.getLevel().addFreshEntity(e);
            e.identity(h.getLevel());
            boolean female = HabitantLook.of(e.getUUID(), false).female();
            String name = e.hasCustomName() ? e.getCustomName().getString() : "";
            String people = fr.pioneers.society.village.VillagerLore.get(e).people;
            String voice = fr.pioneers.society.reputation.PeopleApi.model(h.getLevel().getServer(), people);
            Gt.check(VillageCatalog.names(voice, female).contains(name), "nom « " + name + " » de la liste " + (female ? "des femmes" : "des hommes"));
            if (female) {
                women++;
            } else {
                men++;
            }
            e.discard();
        }
        Gt.check(women + men == 12, "douze habitants");
        h.succeed();
    }
}
