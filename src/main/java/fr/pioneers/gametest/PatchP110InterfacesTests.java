package fr.pioneers.gametest;

import com.mojang.authlib.GameProfile;
import fr.pioneers.core.profile.RpActions;
import fr.pioneers.core.profile.RpNet;
import fr.pioneers.society.village.job.JobKind;
import fr.pioneers.society.village.job.JobRecords;
import fr.pioneers.society.village.job.JobStatus;
import fr.pioneers.society.village.parcel.Parcel;
import fr.pioneers.society.village.parcel.ParcelData;
import fr.pioneers.society.village.parcel.ParcelService;
import fr.pioneers.society.village.parcel.ParcelType;
import fr.pioneers.society.village.parcel.SurveyorCordItem;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * 1.1.0 (lot 10, interfaces claires) : la liste « Ce qu'il faut » d'un bloc metier, son journal et sa production, la culture choisie dans
 * l'ecran du Champ (le Fermier la seme), les reglages d'une parcelle par son ecran, l'objet qui manque dans la bulle, l'outil pose au clic
 * droit et le redimensionnement d'une parcelle. Chaque test fixe l'heure (travail a 8 h) et nettoie son village et ses parcelles.
 */
@GameTestHolder("pioneers")
@PrefixGameTestTemplate(false)
public final class PatchP110InterfacesTests {

    private PatchP110InterfacesTests() {
    }

    private static FakePlayer founder(PatchP110MetiersTests.Hamlet m) {
        return FakePlayerFactory.get(m.level, new GameProfile(m.village.founder, "gt_maire"));
    }

    private static JobStatus.Check check(List<JobStatus.Check> cs, String id) {
        for (JobStatus.Check c : cs) {
            if (c.id().equals(id)) {
                return c;
            }
        }
        throw new AssertionError("ligne absente : " + id);
    }

    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_ecran_bloc", timeoutTicks = 40)
    public static void p110_ecran_bloc(GameTestHelper h) {
        Gt.begin(h);
        PatchP110MetiersTests.Hamlet m = new PatchP110MetiersTests.Hamlet(h, Gt.BORDER_SIZE);
        m.job(JobKind.FARM, 1, 1, 4, 4, ItemStack.EMPTY);
        List<JobStatus.Check> cs = JobStatus.checks(m.level, m.tile);
        Gt.equal(JobStatus.BAD, check(cs, "workers").state(), "sans ouvrier : ligne barree");
        Gt.check(check(cs, "workers").hint() != null, "conseil pour embaucher");
        JobStatus.Check tool = check(cs, "tool");
        Gt.equal(JobStatus.BAD, tool.state(), "sans houe : ligne barree");
        Gt.check(tool.icon().is(JobKind.FARM.spareTool()), "la houe de rechange en icone");
        Gt.equal(JobStatus.OK, check(cs, "parcel").state(), "parcelle valide");
        Gt.equal(JobStatus.OK, check(cs, "storage").state(), "un coffre");
        Gt.equal(JobStatus.BAD, check(cs, "works").state(), "aucun Champ");
        Gt.equal(JobStatus.INFO, check(cs, "warehouse").state(), "entrepot : information");
        Gt.equal(JobStatus.WARN, JobStatus.phraseState(m.tile), "etat : sans ouvrier");
        m.tile.tool.setStackInSlot(0, new ItemStack(Items.IRON_HOE));
        Gt.equal(JobStatus.OK, check(JobStatus.checks(m.level, m.tile), "tool").state(), "houe posee");
        m.clean();
        h.succeed();
    }

    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_journal", timeoutTicks = 40)
    public static void p110_journal(GameTestHelper h) {
        Gt.begin(h);
        PatchP110MetiersTests.Hamlet m = new PatchP110MetiersTests.Hamlet(h, Gt.BORDER_SIZE);
        m.job(JobKind.LUMBER_CAMP, 1, 1, 4, 4, new ItemStack(Items.STONE_AXE));
        m.spawn(5, 5);
        JobRecords.Entry first = m.tile.records.log().iterator().next();
        Gt.equal("hired", first.key(), "embauche au journal");
        m.tile.records.produce(m.level, new ItemStack(Items.OAK_LOG, 5));
        m.tile.records.produce(m.level, new ItemStack(Items.OAK_LOG, 3));
        Gt.equal(8, (int) m.tile.records.today().getOrDefault(Items.OAK_LOG, 0), "production du jour");
        Gt.equal(-1, m.tile.records.perDay(it -> it == Items.OAK_LOG), "pas encore de jour passe");
        m.level.setDayTime(m.level.getDayTime() + 24000L);
        m.tile.records.roll(m.level);
        Gt.equal(1, m.tile.records.days(), "un jour passe");
        Gt.equal(8, m.tile.records.perDay(it -> it == Items.OAK_LOG), "8 buches par jour");
        Gt.equal("day_1", m.tile.records.log().iterator().next().key(), "bilan du jour au journal");
        Gt.check(m.tile.records.stop(m.level, "no_tool"), "arret note");
        Gt.check(!m.tile.records.stop(m.level, "no_tool"), "meme arret : pas de doublon");
        Gt.check(m.tile.records.resume(m.level), "reprise notee");
        CompoundTag saved = m.tile.saveWithoutMetadata();
        Gt.check(saved.getCompound("records").getList("log", 10).size() >= 4, "journal sauve");
        m.level.setDayTime(2000L);
        m.clean();
        h.succeed();
    }

    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_champ_culture", timeoutTicks = 700)
    public static void p110_champ_culture(GameTestHelper h) {
        Gt.begin(h);
        PatchP110MetiersTests.Hamlet m = new PatchP110MetiersTests.Hamlet(h, Gt.BORDER_SIZE);
        m.job(JobKind.FARM, 1, 1, 4, 4, new ItemStack(Items.STONE_HOE));
        Parcel field = m.parcel(7, 1, 11, 5, ParcelType.UNTYPED);
        m.zone("field", 7, 1);
        field.settings.putString("crop", "minecraft:carrot");
        h.setBlock(new BlockPos(9, 1, 3), Blocks.WATER);
        h.setBlock(new BlockPos(10, 1, 3), Blocks.FARMLAND);
        h.setBlock(new BlockPos(10, 2, 3), Blocks.AIR);
        m.chestTile().setItem(0, new ItemStack(Items.CARROT, 4));
        m.chestTile().setItem(1, new ItemStack(Items.WHEAT_SEEDS, 4));
        m.spawn(5, 5);
        h.succeedWhen(() -> {
            h.assertBlockPresent(Blocks.CARROTS, new BlockPos(10, 2, 3));
            Gt.equal(4, m.count(s -> s.is(Items.WHEAT_SEEDS)), "pas de ble seme");
            m.clean();
        });
    }

    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_champ_recolte_garder", timeoutTicks = 400)
    public static void p110_champ_recolte_garder(GameTestHelper h) {
        Gt.begin(h);
        PatchP110MetiersTests.Hamlet m = new PatchP110MetiersTests.Hamlet(h, Gt.BORDER_SIZE);
        m.job(JobKind.FARM, 1, 1, 4, 4, new ItemStack(Items.STONE_HOE));
        m.parcel(7, 1, 11, 5, ParcelType.UNTYPED);
        m.zone("field", 7, 1);
        h.setBlock(new BlockPos(9, 1, 3), Blocks.WATER);
        h.setBlock(new BlockPos(10, 1, 3), Blocks.FARMLAND);
        h.setBlock(new BlockPos(10, 2, 3), ((CropBlock) Blocks.WHEAT).getStateForAge(7));
        //« garder 8 » et deja 10 bles au coffre : le ble mur reste sur pied
        //1.1.0 (lot 17) : le ble vanilla compte comme le ble du mod du Champ
        m.tile.product(fr.pioneers.society.village.job.FarmActivity.cropId(fr.pioneers.society.village.job.FarmActivity.defaultSeed()))[1] = 8;
        m.chestTile().setItem(0, new ItemStack(Items.WHEAT, 10));
        m.spawn(5, 5);
        h.runAfterDelay(300, () -> {
            Gt.check(((CropBlock) Blocks.WHEAT).isMaxAge(h.getBlockState(new BlockPos(10, 2, 3))), "ble mur garde sur pied");
            Gt.equal(10, m.count(s -> s.is(Items.WHEAT)), "rien recolte au-dela de garder");
            m.clean();
            h.succeed();
        });
    }

    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_parcelle_reglages", timeoutTicks = 40)
    public static void p110_parcelle_reglages(GameTestHelper h) {
        Gt.begin(h);
        PatchP110MetiersTests.Hamlet m = new PatchP110MetiersTests.Hamlet(h, Gt.BORDER_SIZE);
        m.job(JobKind.FARM, 1, 1, 4, 4, new ItemStack(Items.STONE_HOE));
        Parcel field = m.parcel(7, 1, 11, 5, ParcelType.UNTYPED);
        m.zone("field", 7, 1);
        h.setBlock(new BlockPos(10, 1, 3), Blocks.FARMLAND);
        h.setBlock(new BlockPos(10, 2, 3), Blocks.AIR);
        FakePlayer p = founder(m);
        CompoundTag t = new CompoundTag();
        t.putInt("id", field.id);
        t.putString("op", "crop");
        t.putInt("slot", 0);
        t.putString("item", "minecraft:beetroot_seeds");
        RpNet.dispatch(p, RpActions.PARCEL_EDIT, t);
        Gt.equal("minecraft:beetroot_seeds", field.settings.getString("crop"), "culture choisie");
        t.putString("item", "minecraft:diamond");
        RpNet.dispatch(p, RpActions.PARCEL_EDIT, t);
        Gt.equal("minecraft:beetroot_seeds", field.settings.getString("crop"), "un diamant n'est pas une graine");
        CompoundTag f = new CompoundTag();
        f.putInt("id", field.id);
        f.putString("op", "flag");
        f.putString("name", "fallow");
        RpNet.dispatch(p, RpActions.PARCEL_EDIT, f);
        Gt.check(field.settings.getBoolean("fallow"), "jachere");
        CompoundTag r = new CompoundTag();
        r.putInt("id", field.id);
        r.putString("op", "rename");
        r.putString("name", "  Champ nord  ");
        RpNet.dispatch(p, RpActions.PARCEL_EDIT, r);
        Gt.equal("Champ nord", field.name, "renommee");
        CompoundTag v = ParcelService.view(m.level, field);
        byte[] grid = v.getByteArray("grid");
        Gt.equal(field.width() * field.depth(), grid.length, "une case par colonne");
        BlockPos fl = h.absolutePos(new BlockPos(10, 1, 3));
        Gt.equal(ParcelService.FARMLAND, (int) grid[(fl.getZ() - field.z0) * field.width() + fl.getX() - field.x0], "terre labouree vue de dessus");
        CompoundTag a = new CompoundTag();
        a.putInt("id", field.id);
        a.putString("op", "attach");
        a.putInt("to", -1);
        RpNet.dispatch(p, RpActions.PARCEL_EDIT, a);
        Gt.equal(-1, field.attached, "detachee a la main");
        fr.pioneers.society.village.parcel.ParcelLogic.typeChanged(m.level, ParcelData.get(m.level), field);
        Gt.equal(-1, field.attached, "le rattachement automatique la laisse detachee");
        m.clean();
        h.succeed();
    }

    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_bulle_objet", timeoutTicks = 300)
    public static void p110_bulle_objet(GameTestHelper h) {
        Gt.begin(h);
        PatchP110MetiersTests.Hamlet m = new PatchP110MetiersTests.Hamlet(h, Gt.BORDER_SIZE);
        m.job(JobKind.FARM, 1, 1, 4, 4, ItemStack.EMPTY);
        m.parcel(7, 1, 11, 5, ParcelType.UNTYPED);
        m.zone("field", 7, 1);
        h.setBlock(new BlockPos(9, 1, 3), Blocks.WATER);
        m.spawn(5, 5);
        h.succeedWhen(() -> {
            Gt.equal(1, m.worker.bubble(), "bulle d'arret (" + m.why() + ")");
            Gt.check(m.worker.need().is(JobKind.FARM.spareTool()), "la houe dans la bulle : " + m.worker.need());
            m.clean();
        });
    }

    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_outil_clic_droit", timeoutTicks = 40)
    public static void p110_outil_clic_droit(GameTestHelper h) {
        Gt.begin(h);
        PatchP110MetiersTests.Hamlet m = new PatchP110MetiersTests.Hamlet(h, Gt.BORDER_SIZE);
        m.job(JobKind.LUMBER_CAMP, 1, 1, 4, 4, ItemStack.EMPTY);
        FakePlayer p = founder(m);
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_AXE));
        BlockPos at = m.tile.getBlockPos();
        m.level.getBlockState(at).use(m.level, p, InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(at), Direction.UP, at, false));
        Gt.check(m.tile.tool.getStackInSlot(0).is(Items.IRON_AXE), "hache dans la case Outil");
        Gt.check(p.getMainHandItem().isEmpty(), "hache prise de la main");
        p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        m.clean();
        h.succeed();
    }

    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_redimensionner", timeoutTicks = 40)
    public static void p110_redimensionner(GameTestHelper h) {
        Gt.begin(h);
        PatchP110MetiersTests.Hamlet m = new PatchP110MetiersTests.Hamlet(h, Gt.BORDER_SIZE);
        Parcel q = m.parcel(2, 2, 5, 5, ParcelType.UNTYPED);
        FakePlayer p = founder(m);
        ParcelData d = ParcelData.get(m.level);
        BlockPos a = h.absolutePos(new BlockPos(2, 1, 2)), b = h.absolutePos(new BlockPos(9, 1, 7));
        SurveyorCordItem.resize(m.level, p, m.village, d, q, a, b, a.getY() + 1);
        Gt.equal(8, q.width(), "largeur retracee");
        Gt.equal(6, q.depth(), "profondeur retracee");
        m.zone("field", 9, 7);
        BlockPos c = h.absolutePos(new BlockPos(2, 1, 2)), e = h.absolutePos(new BlockPos(5, 1, 5));
        SurveyorCordItem.resize(m.level, p, m.village, d, q, c, e, c.getY() + 1);
        Gt.equal(8, q.width(), "refuse : le piquet resterait dehors");
        m.clean();
        h.succeed();
    }
}
