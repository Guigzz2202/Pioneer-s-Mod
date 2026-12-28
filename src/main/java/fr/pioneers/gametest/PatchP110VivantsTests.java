package fr.pioneers.gametest;

import fr.pioneers.Pioneers;
import fr.pioneers.society.habitant.HabitantEntity;
import fr.pioneers.society.habitant.HabitantLook;
import fr.pioneers.society.habitant.HabitantSchedule;
import fr.pioneers.society.habitant.HabitantState;
import fr.pioneers.society.habitant.HabitantTypes;
import fr.pioneers.society.habitant.HabitantVoices;
import fr.pioneers.society.habitant.ai.HabitantPlaces;
import fr.pioneers.society.village.hall.HallBlocks;
import fr.pioneers.society.village.job.JobKind;
import fr.pioneers.society.village.parcel.Parcel;
import fr.pioneers.society.village.parcel.ParcelData;
import fr.pioneers.society.village.parcel.ParcelLogic;
import fr.pioneers.society.village.parcel.ParcelRules;
import fr.pioneers.society.village.parcel.ParcelType;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** 1.1.0 (lot 19, Guillaume : « moins errants : Maison, HDV, Travail » ; voix et apparence) : ou se tient un habitant sans tache. */
@GameTestHolder(Pioneers.MODID)
@PrefixGameTestTemplate(false)
public class PatchP110VivantsTests {

    /** Le lieu de chaque moment : poste, hotel de ville, maison. */
    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_lieux", timeoutTicks = 60)
    public static void p110_lieux_de_la_journee(GameTestHelper h) {
        Gt.begin(h);
        PatchP110MetiersTests.Hamlet m = new PatchP110MetiersTests.Hamlet(h, Gt.BORDER_SIZE);
        ParcelData d = ParcelData.get(m.level);
        BlockPos hall = h.absolutePos(new BlockPos(9, 2, 9)), bed = h.absolutePos(new BlockPos(2, 2, 9));
        try {
            m.level.setDayTime(3000L);
            m.job(JobKind.FARM, 1, 1, 4, 4, ItemStack.EMPTY);
            m.spawn(3, 3);
            m.level.setBlock(hall, HallBlocks.TOWN_HALL.getBlock().defaultBlockState(), 3);
            m.village.hall = hall;
            Parcel q = ParcelLogic.auto(m.level, m.village, hall, ParcelRules.HALL);
            Gt.check(q != null && q.type() == ParcelType.HALL, "parcelle de l'hotel de ville");
            m.worker.data().village = m.village.founder;
            Gt.equal(HabitantState.AT_WORK, HabitantPlaces.of(m.level, m.worker, HabitantSchedule.Phase.WORK).state(), "travail : a son poste");
            HabitantPlaces.Place w = HabitantPlaces.of(m.level, m.worker, HabitantSchedule.Phase.WORK);
            Gt.check(w.contains(m.worker.blockPosition()) && !w.contains(hall), "zone : la parcelle du batiment");
            m.tile.release(m.worker.getUUID());
            m.worker.data().job = null;
            Gt.equal(HabitantState.AT_HALL, HabitantPlaces.of(m.level, m.worker, HabitantSchedule.Phase.WORK).state(), "sans emploi : hotel de ville");
            Gt.equal(HabitantState.AT_HALL, HabitantPlaces.of(m.level, m.worker, HabitantSchedule.Phase.MORNING).state(), "sans lit : hotel de ville");
            m.level.setBlock(bed, Blocks.RED_BED.defaultBlockState().setValue(BedBlock.PART, BedPart.HEAD), 2 | 16);
            m.worker.getBrain().setMemory(MemoryModuleType.HOME, GlobalPos.of(m.level.dimension(), bed));
            Gt.equal(HabitantState.AT_HOME, HabitantPlaces.of(m.level, m.worker, HabitantSchedule.Phase.MORNING).state(), "matin : chez lui");
            Gt.equal(HabitantState.AT_HOME, HabitantPlaces.of(m.level, m.worker, HabitantSchedule.Phase.MEAL).state(), "repas : chez lui");
            m.level.setDayTime(14500L);
            Gt.equal(HabitantState.AT_HOME, HabitantPlaces.of(m.level, m.worker, HabitantSchedule.Phase.LEISURE).state(), "avant le coucher : chez lui");
            m.worker.getBrain().eraseMemory(MemoryModuleType.HOME);
        } finally {
            d.of(m.village.founder).forEach(d::remove);
            m.clean();
        }
        h.succeed();
    }

    /** Un sans-emploi rejoint l'hotel de ville et n'en bouge plus. */
    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_moins_errant", timeoutTicks = 1200)
    public static void p110_moins_errant(GameTestHelper h) {
        Gt.begin(h);
        PatchP110MetiersTests.Hamlet m = new PatchP110MetiersTests.Hamlet(h, Gt.BORDER_SIZE);
        ParcelData d = ParcelData.get(m.level);
        m.level.setDayTime(2000L);
        BlockPos hall = h.absolutePos(new BlockPos(9, 2, 9));
        m.level.setBlock(hall, HallBlocks.TOWN_HALL.getBlock().defaultBlockState(), 3);
        m.village.hall = hall;
        Parcel q = ParcelLogic.auto(m.level, m.village, hall, ParcelRules.HALL);
        HabitantEntity e = HabitantTypes.HABITANT.get().create(m.level);
        BlockPos at = Gt.standing(m.level, h.absolutePos(new BlockPos(1, 2, 1)));
        e.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0, 0);
        e.data().village = m.village.founder;
        m.level.addFreshEntity(e);
        int[] in = {0, 0};
        h.onEachTick(() -> {
            if (q != null && e.isAlive()) {
                BlockPos p = e.blockPosition();
                boolean inside = p.getX() >= q.x0 - 3 && p.getX() <= q.x1 + 3 && p.getZ() >= q.z0 - 3 && p.getZ() <= q.z1 + 3;
                in[0] = inside ? in[0] + 1 : 0;
                if (inside && e.data().state == HabitantState.AT_HALL) {
                    in[1]++;
                }
            }
        });
        h.runAfterDelay(1000, () -> {
            String why = e.data().state + " a " + e.blockPosition() + ", dedans " + in[0] + ", etat " + in[1];
            e.discard();
            d.of(m.village.founder).forEach(d::remove);
            m.clean();
            Gt.check(in[0] >= 600, "il reste a l'hotel de ville : " + why);
            Gt.check(in[1] >= 400, "etat affiche : " + why);
            h.succeed();
        });
    }

    /** Hors de tout village : il campe la ou il est. */
    @GameTest(template = Gt.SMALL, batch = "pioneers_p110_campe", timeoutTicks = 60)
    public static void p110_campe_hors_village(GameTestHelper h) {
        Gt.begin(h);
        HabitantEntity e = HabitantTypes.HABITANT.get().create(h.getLevel());
        BlockPos at = Gt.standing(h.getLevel(), h.absolutePos(new BlockPos(4, 2, 4)));
        e.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0, 0);
        e.nextBell = Long.MAX_VALUE;
        HabitantPlaces.Place p = HabitantPlaces.of(h.getLevel(), e, HabitantSchedule.Phase.WORK);
        Gt.equal(HabitantState.AT_CAMP, p.state(), "camp");
        e.moveTo(at.getX() + 10.5, at.getY(), at.getZ() + 0.5, 0, 0);
        Gt.equal(p.pos(), HabitantPlaces.of(h.getLevel(), e, HabitantSchedule.Phase.LEISURE).pos(), "le camp ne bouge pas");
        e.moveTo(at.getX() + 60.5, at.getY(), at.getZ() + 0.5, 0, 0);
        Gt.check(!p.pos().equals(HabitantPlaces.of(h.getLevel(), e, HabitantSchedule.Phase.LEISURE).pos()), "emmene ailleurs : nouveau camp");
        //voix et tenue : toujours dans les listes, et variees
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (int i = 0; i < 400; i++) {
            HabitantLook l = HabitantLook.of(UUID.randomUUID(), false);
            for (String k : HabitantVoices.KINDS) {
                Gt.check(HabitantVoices.get(l.voice(), k) != null, "voix " + l.voice());
            }
            Gt.check(l.voice().startsWith(l.female() ? "f" : "m") && l.height() >= 0.94F && l.height() <= 1.06F, "taille et voix");
            seen.add(l.voice() + l.outfit());
        }
        Gt.equal(24, seen.size(), "six voix et quatre tenues par sexe");
        e.discard();
        h.succeed();
    }
}
