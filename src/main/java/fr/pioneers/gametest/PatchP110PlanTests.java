package fr.pioneers.gametest;

import com.mojang.authlib.GameProfile;
import fr.pioneers.society.village.hall.VillageSettings;
import fr.pioneers.society.village.job.JobKind;
import fr.pioneers.society.village.job.JobStatus;
import fr.pioneers.society.village.map.VillageMapService;
import fr.pioneers.society.village.map.VillageNotices;
import fr.pioneers.society.village.parcel.Parcel;
import fr.pioneers.society.village.parcel.ParcelType;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * 1.1.0 (lot 11, plan du village) : la vue du plan (chunks, parcelles, blocs metier et leur etat, tableau de bord, production), la liste
 * « Ce qui bloque » triee du plus grave au moins grave, la reponse aux demandes (fondateur, etranger) et les annonces (reglages par sorte).
 * Chaque test fixe l'heure (Hamlet : 8 h) et nettoie son village et ses parcelles.
 */
@GameTestHolder("pioneers")
@PrefixGameTestTemplate(false)
public final class PatchP110PlanTests {

    private PatchP110PlanTests() {
    }

    private static CompoundTag parcel(ListTag ps, int id) {
        for (Tag t : ps) {
            if (((CompoundTag) t).getInt("id") == id) {
                return (CompoundTag) t;
            }
        }
        throw new AssertionError("parcelle absente du plan : " + id);
    }

    private static int rank(int sev) {
        return sev == JobStatus.BAD ? 3 : sev == JobStatus.WARN ? 2 : 1;
    }

    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_plan_vue", timeoutTicks = 40)
    public static void p110_plan_vue(GameTestHelper h) {
        Gt.begin(h);
        PatchP110MetiersTests.Hamlet m = new PatchP110MetiersTests.Hamlet(h, Gt.BORDER_SIZE);
        m.job(JobKind.FARM, 1, 1, 4, 4, new ItemStack(Items.STONE_HOE));
        Parcel building = m.parcels.get(0);
        Parcel field = m.parcel(7, 1, 11, 5, ParcelType.UNTYPED);
        m.zone("field", 7, 1);
        CompoundTag v = VillageMapService.map(m.level, m.village, true);
        Gt.check(v.getBoolean("here") && v.getBoolean("full"), "vue complete du monde du village");
        Gt.equal(m.village.chunks.size(), v.getLongArray("chunks").length, "chunks du village");
        ListTag ps = v.getList("parcels", Tag.TAG_COMPOUND);
        Gt.equal(2, ps.size(), "deux parcelles");
        CompoundTag b = parcel(ps, building.id);
        Gt.equal("farm", b.getString("job"), "bloc metier de la parcelle");
        Gt.equal(1, b.getInt("lvl"), "niveau 1");
        Gt.equal(JobStatus.WARN, (int) b.getByte("st"), "etat : sans ouvrier");
        Gt.check(b.contains("ph") && b.contains("jp"), "phrase et position du bloc");
        CompoundTag f = parcel(ps, field.id);
        Gt.equal("field", f.getString("type"), "le Champ");
        //1.1.0 (lot 17) : la graine de ble du mod (la graine vanilla est remplacee)
        Gt.equal(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(fr.pioneers.society.village.job.FarmActivity.defaultSeed()).toString(),
              f.getString("crop"), "culture par defaut");
        Gt.equal(4, f.getIntArray("b").length, "contour");
        Gt.check(v.contains("dash") && v.contains("today") && v.contains("blocks") && v.contains("habitants"), "tableau de bord, production, statistiques");
        Gt.equal(1, v.getList("blocks", Tag.TAG_COMPOUND).size(), "statistiques du bloc");
        Gt.equal(8, v.getList("blocks", Tag.TAG_COMPOUND).getCompound(0).getIntArray("days").length, "aujourd'hui et 7 jours");
        CompoundTag light = VillageMapService.map(m.level, m.village, false);
        Gt.check(!light.contains("habitants") && !light.contains("problems") && light.contains("dash"), "vue legere de la minimap");
        Gt.equal(2, light.getList("parcels", Tag.TAG_COMPOUND).size(), "parcelles de la vue legere");
        m.clean();
        h.succeed();
    }

    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_plan_ce_qui_bloque", timeoutTicks = 40)
    public static void p110_plan_ce_qui_bloque(GameTestHelper h) {
        Gt.begin(h);
        PatchP110MetiersTests.Hamlet m = new PatchP110MetiersTests.Hamlet(h, Gt.BORDER_SIZE);
        m.job(JobKind.FARM, 1, 1, 4, 4, ItemStack.EMPTY);
        //une parcelle qui chevauche le batiment : en defaut
        Parcel bad = m.parcel(3, 3, 8, 8, ParcelType.UNTYPED);
        CompoundTag v = VillageMapService.map(m.level, m.village, true);
        ListTag pb = v.getList("problems", Tag.TAG_COMPOUND);
        Gt.check(pb.size() >= 2, "au moins deux alertes (" + pb.size() + ")");
        for (int i = 0; i + 1 < pb.size(); i++) {
            Gt.check(rank(pb.getCompound(i).getByte("sev")) >= rank(pb.getCompound(i + 1).getByte("sev")), "tri du plus grave au moins grave");
        }
        boolean overlap = false, job = false;
        for (Tag t : pb) {
            CompoundTag c = (CompoundTag) t;
            if ("parcel".equals(c.getString("what")) && c.getInt("id") == bad.id) {
                overlap = c.getByte("sev") == JobStatus.BAD;
            }
            if ("job".equals(c.getString("what")) && c.contains("pos")) {
                job = true;
            }
        }
        Gt.check(overlap, "la parcelle en defaut est une alerte grave");
        Gt.check(job, "le bloc metier sans ouvrier est une alerte");
        Gt.equal(pb.size(), v.getCompound("dash").getInt("problems"), "compte des alertes au tableau de bord");
        m.clean();
        h.succeed();
    }

    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_plan_demande", timeoutTicks = 40)
    public static void p110_plan_demande(GameTestHelper h) {
        Gt.begin(h);
        PatchP110MetiersTests.Hamlet m = new PatchP110MetiersTests.Hamlet(h, Gt.BORDER_SIZE);
        m.job(JobKind.FARM, 1, 1, 4, 4, ItemStack.EMPTY);
        FakePlayer mayor = FakePlayerFactory.get(m.level, new GameProfile(m.village.founder, "gt_maire"));
        CompoundTag ask = new CompoundTag();
        ask.putBoolean("full", true);
        CompoundTag got = VillageMapService.answer(mayor, ask);
        Gt.check(got != null && !got.getBoolean("none") && got.getUUID("founder").equals(m.village.founder), "le fondateur recoit son village");
        Gt.check(got.getBoolean("full"), "vue complete demandee");
        FakePlayer stranger = FakePlayerFactory.get(m.level, new GameProfile(UUID.randomUUID(), "gt_etranger"));
        stranger.moveTo(m.h.absoluteVec(new net.minecraft.world.phys.Vec3(2, 2, 2)));
        CompoundTag other = VillageMapService.answer(stranger, ask);
        Gt.check(other != null && other.getBoolean("none"), "un etranger n'a pas le plan");
        m.clean();
        h.succeed();
    }

    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_annonces", timeoutTicks = 20)
    public static void p110_annonces(GameTestHelper h) {
        Gt.begin(h);
        VillageSettings s = new VillageSettings();
        Gt.equal(VillageNotices.ALL, s.notices, "toutes les annonces par defaut");
        Gt.check(s.apply("notice_birth", 0), "la sorte se coche");
        Gt.equal(0, s.notices & VillageNotices.Kind.BIRTH.bit(), "naissances coupees");
        Gt.check(!s.apply("notice_rien", 0), "sorte inconnue refusee");
        VillageSettings back = VillageSettings.load(s.save());
        Gt.equal(s.notices, back.notices, "reglage sauve");
        Gt.equal(VillageNotices.ALL, VillageSettings.load(new CompoundTag()).notices, "monde d'avant : toutes les annonces");
        //aucune annonce sans village ni joueur : rien ne casse
        VillageNotices.notify(h.getLevel().getServer(), null, VillageNotices.Kind.DEATH, Component.literal("x"));
        PatchP110MetiersTests.Hamlet m = new PatchP110MetiersTests.Hamlet(h, Gt.BORDER_SIZE);
        VillageNotices.notify(h.getLevel().getServer(), m.village, VillageNotices.Kind.LEVEL, Component.literal("x"));
        m.clean();
        h.succeed();
    }
}
