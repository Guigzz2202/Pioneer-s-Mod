package fr.pioneers.gametest;

import fr.pioneers.world.hunt.HarpoonEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * Patch 1.0.5-beta, lot 12 (verification finale, GameTests des corrections) : le harpon ne s'accroche qu'a une BETE vraiment touchee
 * (jamais a un joueur).
 */
@GameTestHolder("pioneers")
@PrefixGameTestTemplate(false)
public final class PatchP105Lot12Tests {

    private PatchP105Lot12Tests() {
    }

    // ------------------------------------------------------------------ 2. regles : jamais un joueur ; delais robustes

    @GameTest(template = Gt.BORDER, batch = "pioneers_p105_12_rules", timeoutTicks = 20)
    public static void p105_12_regles_harpon(GameTestHelper h) {
        Gt.Scope s = Gt.begin(h);
        ServerPlayer p = s.player("h12c", "Cesar", new BlockPos(3, 1, 3));
        net.minecraft.world.entity.animal.horse.Horse deer = PatchP105Lot10Tests.add(s, net.minecraft.world.entity.EntityType.HORSE, new BlockPos(8, 1, 8));
        Gt.check(!HarpoonEntity.anchors(p, true), "le harpon ne retient jamais un joueur, meme touche");
        Gt.check(HarpoonEntity.anchors(deer, true), "il retient une bete touchee");
        Gt.check(!HarpoonEntity.anchors(deer, false), "jamais une bete que le coup n'a pas touchee (protection, invulnerable)");
        s.done();
    }
}
