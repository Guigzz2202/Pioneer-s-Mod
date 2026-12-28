package fr.pioneers.gametest;

import com.mojang.authlib.GameProfile;
import fr.pioneers.society.habitant.HabitantEntity;
import fr.pioneers.society.habitant.HabitantNeeds;
import fr.pioneers.society.habitant.HabitantOrders;
import fr.pioneers.society.habitant.HabitantSchedule;
import fr.pioneers.society.village.Villagers;
import fr.pioneers.society.village.job.JobKind;
import fr.pioneers.society.village.job.JobService;
import fr.pioneers.society.village.job.JobTile;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * 1.1.0 (lot 15, le joueur et ses habitants) : donner un objet, les ordres (suivre, attendre, reprendre ; expiration), la garde de nuit, copier
 * et coller les reglages d'un bloc metier, le comparateur d'un bloc metier, le rassemblement a l'hotel de ville et les repliques d'un habitant.
 * Chaque test fixe l'heure dont il depend (Hamlet : 8 h) et nettoie.
 */
@GameTestHolder("pioneers")
@PrefixGameTestTemplate(false)
public final class PatchP110JoueurTests {

    private PatchP110JoueurTests() {
    }

    /** Le fondateur du village du hameau (droit de gerer). */
    static FakePlayer founder(GameTestHelper h, PatchP110MetiersTests.Hamlet m) {
        FakePlayer p = FakePlayerFactory.get(h.getLevel(), new GameProfile(m.village.founder, "gt_maire"));
        p.getInventory().clearContent();
        return p;
    }

    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_cadeau", timeoutTicks = 40)
    public static void p110_cadeau(GameTestHelper h) {
        Gt.begin(h);
        PatchP110MetiersTests.Hamlet m = new PatchP110MetiersTests.Hamlet(h, Gt.BORDER_SIZE);
        m.job(JobKind.QUARRY_HUT, 1, 1, 4, 4, new ItemStack(Items.STONE_PICKAXE));
        m.spawn(5, 5);
        HabitantEntity w = m.worker;
        w.data().village = m.village.founder;
        FakePlayer p = founder(h, m);
        Gt.check(HabitantOrders.manages(h.getLevel(), p, w), "le fondateur gere le village");
        long today = HabitantSchedule.day(h.getLevel().getDayTime());
        int before = w.mood();
        ItemStack bread = new ItemStack(Items.BREAD, 3);
        Gt.equal("habitant.pioneers.gift.eat", HabitantOrders.give(h.getLevel(), p, w, bread), "un plat : il le mange");
        Gt.equal(2, bread.getCount(), "un seul pain donne");
        Gt.equal(today, w.data().ateDay, "repas du jour");
        Gt.equal(today, w.data().giftDay, "jour du cadeau");
        Gt.check(w.mood() >= Math.min(10, before), "humeur au moins egale (+1 le jour du cadeau)");
        ItemStack pick = new ItemStack(Items.IRON_PICKAXE);
        Gt.equal("habitant.pioneers.gift.tool_swap", HabitantOrders.give(h.getLevel(), p, w, pick), "il prend la meilleure pioche");
        Gt.check(m.tile.tool.getStackInSlot(0).is(Items.IRON_PICKAXE), "la pioche donnee est dans la case Outil");
        Gt.equal(1, p.getInventory().countItem(Items.STONE_PICKAXE), "l'ancienne revient au joueur");
        Gt.equal("habitant.pioneers.gift.stored", HabitantOrders.give(h.getLevel(), p, w, new ItemStack(Items.STICK)), "le reste : au coffre");
        Gt.equal(1, m.count(s -> s.is(Items.STICK)), "le baton est au coffre");
        FakePlayer stranger = FakePlayerFactory.get(h.getLevel(), new GameProfile(java.util.UUID.randomUUID(), "gt_passant"));
        Gt.check(HabitantOrders.give(h.getLevel(), stranger, w, new ItemStack(Items.BREAD)) == null, "un passant ne donne rien");
        m.clean();
        h.succeed();
    }

    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_ordres", timeoutTicks = 40)
    public static void p110_ordres(GameTestHelper h) {
        Gt.begin(h);
        PatchP110MetiersTests.Hamlet m = new PatchP110MetiersTests.Hamlet(h, Gt.BORDER_SIZE);
        m.job(JobKind.QUARRY_HUT, 1, 1, 4, 4, new ItemStack(Items.STONE_PICKAXE));
        m.spawn(5, 5);
        HabitantEntity w = m.worker;
        w.data().village = m.village.founder;
        FakePlayer p = founder(h, m);
        HabitantOrders.apply(w, HabitantOrders.FOLLOW, p);
        Gt.equal(HabitantOrders.FOLLOW, HabitantOrders.current(w), "il suit");
        Gt.equal(p.getUUID(), w.data().orderPlayer, "celui qui l'a dit");
        HabitantOrders.apply(w, HabitantOrders.STAY, p);
        Gt.equal(HabitantOrders.STAY, HabitantOrders.current(w), "il attend");
        Gt.check(w.data().stayPos != null, "a sa place");
        w.data().orderUntil = h.getLevel().getGameTime() - 1;
        Gt.equal("", HabitantOrders.current(w), "ordre expire");
        HabitantOrders.apply(w, HabitantOrders.FOLLOW, p);
        HabitantOrders.apply(w, "", p);
        Gt.equal("", HabitantOrders.current(w), "il reprend sa journee");
        m.clean();
        h.succeed();
    }

    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_garde_nuit", timeoutTicks = 100)
    public static void p110_garde_nuit(GameTestHelper h) {
        Gt.begin(h);
        PatchP110MetiersTests.Hamlet m = new PatchP110MetiersTests.Hamlet(h, Gt.BORDER_SIZE);
        m.job(JobKind.GUARD_POST, 1, 1, 4, 4, new ItemStack(Items.IRON_SWORD));
        m.tile.settings.putBoolean("night", true);
        m.spawn(5, 5);
        m.worker.data().traits.clear();
        m.worker.data().bornDay = 0;
        h.succeedWhen(() -> {
            //8 h : heures de travail du village, le Garde de nuit dort
            Gt.check(m.worker.data().nightWatch, "garde de nuit lu sur son Poste");
            Gt.equal(fr.pioneers.society.habitant.HabitantSchedule.Phase.SLEEP, m.worker.phase(), "il dort le jour");
            m.clean();
        });
    }

    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_copier_coller", timeoutTicks = 40)
    public static void p110_copier_coller(GameTestHelper h) {
        Gt.begin(h);
        PatchP110MetiersTests.Hamlet m = new PatchP110MetiersTests.Hamlet(h, Gt.BORDER_SIZE);
        m.job(JobKind.CARPENTER_WORKSHOP, 1, 1, 4, 4, ItemStack.EMPTY);
        JobTile a = m.tile;
        a.product("pioneers:vanilla/oak_slab")[0] = 1;
        a.product("pioneers:vanilla/oak_slab")[1] = 12;
        a.settings.putBoolean("no_answer", true);
        m.job(JobKind.CARPENTER_WORKSHOP, 1, 8, 4, 11, ItemStack.EMPTY);
        JobTile b = m.tile;
        CompoundTag c = JobService.settingsOf(a);
        Gt.equal("carpenter_workshop", c.getString("kind"), "metier copie");
        JobService.paste(b, c);
        Gt.check(b.on("pioneers:vanilla/oak_slab"), "recette cochee");
        Gt.equal(12, b.keep("pioneers:vanilla/oak_slab"), "garder 12");
        Gt.check(b.settings.getBoolean("no_answer"), "reglage colle");
        m.clean();
        h.succeed();
    }

    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_comparateur", timeoutTicks = 40)
    public static void p110_comparateur(GameTestHelper h) {
        Gt.begin(h);
        PatchP110MetiersTests.Hamlet m = new PatchP110MetiersTests.Hamlet(h, Gt.BORDER_SIZE);
        m.job(JobKind.QUARRY_HUT, 1, 1, 4, 4, new ItemStack(Items.STONE_PICKAXE));
        BlockPos jp = h.absolutePos(new BlockPos(1, 2, 1));
        Gt.equal(0, h.getLevel().getBlockState(jp).getAnalogOutputSignal(h.getLevel(), jp), "sans ouvrier : 0");
        m.spawn(5, 5);
        for (int i = 0; i < 9; i++) {
            m.chestTile().setItem(i, new ItemStack(Items.COBBLESTONE, 64));
        }
        int s = h.getLevel().getBlockState(jp).getAnalogOutputSignal(h.getLevel(), jp);
        Gt.equal(5, s, "un tiers du coffre : 5");
        m.clean();
        h.succeed();
    }

    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_rassemblement", timeoutTicks = 600)
    public static void p110_rassemblement(GameTestHelper h) {
        Gt.begin(h);
        PatchP110MetiersTests.Hamlet m = new PatchP110MetiersTests.Hamlet(h, Gt.BORDER_SIZE);
        m.job(JobKind.QUARRY_HUT, 1, 1, 4, 4, new ItemStack(Items.STONE_PICKAXE));
        m.spawn(3, 3);
        m.worker.data().village = m.village.founder;
        BlockPos hall = Gt.standing(h.getLevel(), h.absolutePos(new BlockPos(13, 2, 13)));
        m.village.hall = hall;
        m.village.gatherUntil = h.getLevel().getGameTime() + 1200;
        h.succeedWhen(() -> {
            Gt.check(m.worker.distanceToSqr(Vec3.atBottomCenterOf(hall)) <= 36, "a l'hotel de ville (" + m.worker.data().state + ")");
            Gt.equal(fr.pioneers.society.habitant.HabitantState.GATHERING, m.worker.data().state, "rassemble");
            m.clean();
        });
    }

    @GameTest(template = Gt.BORDER, batch = "pioneers_p110_repliques", timeoutTicks = 40)
    public static void p110_repliques(GameTestHelper h) {
        Gt.begin(h);
        PatchP110MetiersTests.Hamlet m = new PatchP110MetiersTests.Hamlet(h, Gt.BORDER_SIZE);
        m.job(JobKind.QUARRY_HUT, 1, 1, 4, 4, new ItemStack(Items.STONE_PICKAXE));
        m.spawn(5, 5);
        HabitantEntity w = m.worker;
        w.data().village = m.village.founder;
        w.data().needs[HabitantNeeds.Need.FOOD.ordinal()] = 20;
        Object[] say = Villagers.habitantLine(h.getLevel(), w);
        Gt.check(say != null && ((String) say[0]).startsWith("habitant.pioneers.say.food."), "il parle de sa faim");
        w.data().jobStatus = "no_tool";
        say = Villagers.habitantLine(h.getLevel(), w);
        Gt.check(say != null && ((String) say[0]).startsWith("habitant.pioneers.say.job.") && say.length == 2, "il parle de son travail arrete");
        w.data().jobStatus = "";
        java.util.Arrays.fill(w.data().needs, 95);
        say = Villagers.habitantLine(h.getLevel(), w);
        Gt.check(say != null && ((String) say[0]).startsWith("habitant.pioneers.say.happy."), "il est content");
        m.clean();
        h.succeed();
    }
}
