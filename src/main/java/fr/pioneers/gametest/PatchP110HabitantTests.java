package fr.pioneers.gametest;

import fr.pioneers.society.habitant.HabitantData;
import fr.pioneers.society.habitant.HabitantEntity;
import fr.pioneers.society.habitant.HabitantRole;
import fr.pioneers.society.habitant.HabitantSchedule;
import fr.pioneers.society.habitant.HabitantState;
import fr.pioneers.society.habitant.HabitantTypes;
import fr.pioneers.society.habitant.VillagerConversion;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * 1.1.0 (lot 1, refonte des villageois) : l'Habitant remplace le villageois (meme UUID, meme nom, meme metier), dort dans son lit la nuit
 * et se leve le matin, va a son poste pendant les heures de travail, et ses enfants naissent Habitants. Chaque test fixe l'heure dont il
 * depend.
 */
@GameTestHolder("pioneers")
@PrefixGameTestTemplate(false)
public final class PatchP110HabitantTests {

    private PatchP110HabitantTests() {
    }

    private static HabitantEntity spawn(GameTestHelper h, BlockPos rel) {
        ServerLevel level = h.getLevel();
        HabitantEntity e = HabitantTypes.HABITANT.get().create(level);
        BlockPos abs = Gt.standing(level, h.absolutePos(rel));
        e.moveTo(abs.getX() + 0.5, abs.getY(), abs.getZ() + 0.5, 0, 0);
        level.addFreshEntity(e);
        return e;
    }

    private static BlockPos bed(GameTestHelper h, BlockPos footRel) {
        h.setBlock(footRel, Blocks.RED_BED.defaultBlockState().setValue(BedBlock.FACING, Direction.NORTH).setValue(BedBlock.PART, BedPart.FOOT));
        BlockPos headRel = footRel.north();
        h.setBlock(headRel, Blocks.RED_BED.defaultBlockState().setValue(BedBlock.FACING, Direction.NORTH).setValue(BedBlock.PART, BedPart.HEAD));
        return h.absolutePos(headRel);
    }

    @GameTest(template = Gt.SMALL, batch = "pioneers_p110_conversion", timeoutTicks = 40)
    public static void p110_conversion(GameTestHelper h) {
        Gt.begin(h);
        ServerLevel level = h.getLevel();
        Villager v = EntityType.VILLAGER.create(level);
        BlockPos abs = h.absolutePos(new BlockPos(4, 2, 4));
        v.moveTo(abs.getX() + 0.5, abs.getY(), abs.getZ() + 0.5, 0, 0);
        v.setVillagerData(v.getVillagerData().setProfession(VillagerProfession.FARMER));
        v.setCustomName(Component.literal("Testeur"));
        level.addFreshEntity(v);
        UUID id = v.getUUID();
        HabitantEntity e = VillagerConversion.convert(level, v);
        Gt.check(e != null, "conversion faite");
        Gt.check(v.isRemoved(), "villageois retire");
        Gt.equal(id, e.getUUID(), "meme UUID");
        Gt.check(level.getEntity(id) == e, "l'habitant est l'entite de cet UUID");
        Gt.equal("Testeur", e.getCustomName() == null ? null : e.getCustomName().getString(), "meme nom");
        Gt.equal(VillagerProfession.FARMER, e.getVillagerData().getProfession(), "meme metier");
        Gt.equal(HabitantRole.FARMER, e.role(), "role Fermier");
        e.discard();
        h.succeed();
    }

    @GameTest(template = Gt.SMALL, batch = "pioneers_p110_sommeil", timeoutTicks = 400)
    public static void p110_dort_la_nuit(GameTestHelper h) {
        Gt.begin(h);
        h.getLevel().setDayTime(18000L);
        BlockPos head = bed(h, new BlockPos(6, 2, 6));
        HabitantEntity e = spawn(h, new BlockPos(2, 2, 2));
        h.succeedWhen(() -> {
            Gt.check(e.isSleeping(), "endormi dans son lit");
            Gt.equal(head, e.getBrain().getMemory(MemoryModuleType.HOME).map(GlobalPos::pos).orElse(null), "lit retenu");
            Gt.equal(HabitantState.SLEEPING, e.data().state, "etat");
            e.discard();
        });
    }

    @GameTest(template = Gt.SMALL, batch = "pioneers_p110_reveil", timeoutTicks = 60)
    public static void p110_se_leve_le_matin(GameTestHelper h) {
        Gt.begin(h);
        h.getLevel().setDayTime(18000L);
        BlockPos head = bed(h, new BlockPos(6, 2, 6));
        HabitantEntity e = spawn(h, new BlockPos(6, 2, 5));
        e.startSleeping(head);
        h.runAfterDelay(5, () -> h.getLevel().setDayTime(1000L));
        h.succeedWhen(() -> {
            Gt.check(!e.isSleeping(), "reveille");
            e.discard();
        });
    }

    @GameTest(template = Gt.SMALL, batch = "pioneers_p110_poste", timeoutTicks = 400)
    public static void p110_va_a_son_poste(GameTestHelper h) {
        Gt.begin(h);
        ServerLevel level = h.getLevel();
        level.setDayTime(2000L);
        h.setBlock(new BlockPos(7, 2, 7), Blocks.COMPOSTER);
        BlockPos site = h.absolutePos(new BlockPos(7, 2, 7));
        HabitantEntity e = spawn(h, new BlockPos(1, 2, 1));
        e.setVillagerData(e.getVillagerData().setProfession(VillagerProfession.FARMER));
        e.getBrain().setMemory(MemoryModuleType.JOB_SITE, GlobalPos.of(level.dimension(), site));
        h.succeedWhen(() -> {
            Gt.check(site.closerToCenterThan(e.position(), 2.5), "au poste");
            Gt.equal(HabitantState.WORKING, e.data().state, "etat");
            e.discard();
        });
    }

    @GameTest(template = Gt.SMALL, batch = "pioneers_p110_famille", timeoutTicks = 20)
    public static void p110_enfant_habitant(GameTestHelper h) {
        Gt.begin(h);
        HabitantEntity a = spawn(h, new BlockPos(2, 2, 2));
        HabitantEntity b = spawn(h, new BlockPos(3, 2, 2));
        Villager baby = a.getBreedOffspring(h.getLevel(), b);
        Gt.check(baby instanceof HabitantEntity, "l'enfant est un Habitant");
        HabitantEntity child = (HabitantEntity) baby;
        Gt.check(child.data().parents.contains(a.getUUID()) && child.data().parents.contains(b.getUUID()), "parents notes");
        Gt.equal(b.getUUID(), a.data().spouse, "conjoints");
        Gt.check(a.data().children.contains(child.getUUID()), "enfant note");
        a.discard();
        b.discard();
        h.succeed();
    }

    @GameTest(template = Gt.SMALL, batch = "pioneers_p110_regles", timeoutTicks = 20)
    public static void p110_journee_et_traits(GameTestHelper h) {
        Gt.begin(h);
        Gt.equal(HabitantSchedule.Phase.SLEEP, HabitantSchedule.phase(18000L, false), "minuit");
        Gt.equal(HabitantSchedule.Phase.MORNING, HabitantSchedule.phase(500L, false), "6 h 30");
        Gt.equal(HabitantSchedule.Phase.WORK, HabitantSchedule.phase(1000L, false), "7 h");
        Gt.equal(HabitantSchedule.Phase.WORK, HabitantSchedule.phase(500L, true), "6 h 30 pour un Matinal");
        Gt.equal(HabitantSchedule.Phase.MEAL, HabitantSchedule.phase(6000L, false), "midi");
        Gt.equal(HabitantSchedule.Phase.LEISURE, HabitantSchedule.phase(12500L, false), "18 h 30");
        Gt.equal(HabitantSchedule.Phase.SLEEP, HabitantSchedule.phase(15000L, false), "21 h");
        for (int i = 0; i < 200; i++) {
            UUID id = new UUID(i * 7919L, i * 104729L);
            List<HabitantData.Trait> t = HabitantData.Trait.roll(id);
            Gt.check(t.size() == 2 && t.get(0) != t.get(1), "deux traits distincts");
            Gt.equal(t, HabitantData.Trait.roll(id), "traits stables");
        }
        h.succeed();
    }
}
