package fr.pioneers.society.village.job;

import fr.pioneers.society.village.parcel.Parcel;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;

/**
 * 1.1.0 (lot 7) : le Poste de garde et son Garde. Un monstre a 24 blocs du poste (ou de la parcelle) : il court l'attaquer avec l'arme de
 * la case Outil (degats de l'arme, l'arme s'use ; sans arme : a mains nues) ; sinon il fait sa ronde : un point de sa parcelle, une pause.
 * Un Garde ne fuit pas les monstres ({@code HabitantGoals}).
 */
public final class GuardActivity implements Activity {

    static final GuardActivity INSTANCE = new GuardActivity();
    static final int RANGE = 24, STRIKE = 12, PAUSE = 80;

    private GuardActivity() {
    }

    @Override
    public @Nullable Task next(Ctx c) {
        BlockPos post = c.tile.getBlockPos();
        List<LivingEntity> foes = c.level.getEntitiesOfClass(LivingEntity.class, new AABB(post).inflate(RANGE),
              e -> e instanceof Enemy && e.isAlive() && !e.isInvulnerable());
        if (!foes.isEmpty()) {
            LivingEntity f = foes.get(0);
            double bd = f.distanceToSqr(c.h);
            for (LivingEntity e : foes) {
                double d = e.distanceToSqr(c.h);
                if (d < bd) {
                    bd = d;
                    f = e;
                }
            }
            LivingEntity foe = f;
            return new Task(foe.blockPosition(), STRIKE, x -> strike(x, foe));
        }
        //1.1.0 (lot 15) : reglage du Poste : au poste, ronde du village (une parcelle du village au hasard), ronde du poste (par defaut)
        String mode = c.tile.settings.getString("guard");
        if (POST.equals(mode)) {
            return new Task(post, PAUSE, GuardActivity::patrol);
        }
        Parcel p = c.building;
        if (VILLAGE.equals(mode) && c.h.data().village != null) {
            List<Parcel> all = fr.pioneers.society.village.parcel.ParcelData.get(c.level).of(c.h.data().village);
            if (!all.isEmpty()) {
                p = all.get(c.level.random.nextInt(all.size()));
            }
        }
        int x = p.x0 + c.level.random.nextInt(Math.max(1, p.width()));
        int z = p.z0 + c.level.random.nextInt(Math.max(1, p.depth()));
        BlockPos at = new BlockPos(x, p.base, z);
        return new Task(at, PAUSE, GuardActivity::patrol);
    }

    /** 1.1.0 (lot 15) : modes de garde (reglage {@code guard} du Poste ; vide = ronde du poste) ; {@code night} : garde de nuit. */
    public static final String PATROL = "patrol", VILLAGE = "village", POST = "post";

    static void strike(Ctx c, LivingEntity foe) {
        if (!foe.isAlive() || foe.distanceToSqr(c.h) > 9) {
            return;
        }
        ItemStack weapon = c.tile.tool.getStackInSlot(0);
        float dmg = 2.0F;
        for (var m : weapon.getAttributeModifiers(EquipmentSlot.MAINHAND).get(Attributes.ATTACK_DAMAGE)) {
            dmg += (float) m.getAmount();
        }
        c.h.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
        if (foe.hurt(c.level.damageSources().mobAttack(c.h), dmg)) {
            c.tile.wear(c.level, c.level.random);
            if (!foe.isAlive()) {
                c.tile.addXp(2);
            }
        }
    }

    static void patrol(Ctx c) {
    }
}
