package fr.pioneers.society.habitant.ai;

import fr.pioneers.society.habitant.HabitantData;
import fr.pioneers.society.habitant.HabitantEntity;
import fr.pioneers.society.habitant.HabitantSchedule;
import fr.pioneers.society.habitant.HabitantState;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.AvoidEntityGoal;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.GoalSelector;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.OpenDoorGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.entity.monster.AbstractIllager;
import net.minecraft.world.entity.monster.Ravager;
import net.minecraft.world.entity.monster.Vex;
import net.minecraft.world.entity.monster.Zoglin;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.raid.Raid;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.phys.Vec3;

/**
 * 1.1.0 (lot 1) : les BUTS de l'Habitant, qui remplacent les activites du cerveau vanilla. Chaque but qui cherche quelque chose le fait a
 * une heure de prochain essai (jamais {@code tickCount % n}, regle du lot 28) ; aucune allocation par tick hors des recherches bornees.
 * <ol start="0">
 *     <li>flotter ;</li>
 *     <li>fuir apres une blessure ; eviter zombies, illageois, vex, ravageurs, zoglins (12 blocs pour un Craintif, 8 sinon) ;</li>
 *     <li>echanger (immobile, regarde le joueur) ; suivre une cible de marche posee dans la memoire (hostilite du village) ;</li>
 *     <li>se cacher pendant un raid ou apres la cloche ;</li>
 *     <li>dormir dans son lit la nuit ;</li>
 *     <li>ouvrir les portes ;</li>
 *     <li>travailler a son poste (reassort des echanges) ; chercher un poste s'il n'a pas de metier ;</li>
 *     <li>temps libre : place de la cloche (ou chez lui pour un Casanier), ragots (golems), naissances ;</li>
 *     <li>promenade ; regarder les joueurs, regarder autour.</li>
 * </ol>
 */
public final class HabitantGoals {

    static final double WALK = 0.5, RUN = 0.7;

    private HabitantGoals() {
    }

    public static void register(HabitantEntity h, GoalSelector g) {
        g.addGoal(0, new FloatGoal(h));
        g.addGoal(1, new Flee(h));
        g.addGoal(1, new AvoidEntityGoal<>(h, Mob.class, 12.0F, WALK, RUN,
              e -> !guard(h) && hostile(e) && (h.data().has(HabitantData.Trait.FEARFUL) || e.distanceToSqr(h) < 64)));
        g.addGoal(2, new Trade(h));
        g.addGoal(2, new BrainWalk(h));
        g.addGoal(3, new Hide(h));
        g.addGoal(4, new Sleep(h));
        g.addGoal(5, new OpenDoorGoal(h, true));
        g.addGoal(6, new Work(h));
        g.addGoal(6, new FindJob(h));
        //1.1.0 (lot 3) : village de joueur : travail au bloc metier, affectation automatique
        g.addGoal(6, new JobWork(h));
        g.addGoal(6, new VillageFindJob(h));
        g.addGoal(7, new Leisure(h));
        g.addGoal(8, new WaterAvoidingRandomStrollGoal(h, WALK) {
            @Override
            public boolean canUse() {
                return phase(h) != HabitantSchedule.Phase.SLEEP && !h.isSleeping() && super.canUse();
            }
        });
        g.addGoal(9, new LookAtPlayerGoal(h, Player.class, 8.0F) {
            @Override
            public boolean canUse() {
                return !h.isSleeping() && super.canUse();
            }
        });
        g.addGoal(10, new RandomLookAroundGoal(h) {
            @Override
            public boolean canUse() {
                return !h.isSleeping() && super.canUse();
            }
        });
    }

    /** 1.1.0 (lot 7) : un Garde ne fuit pas. */
    static boolean guard(HabitantEntity h) {
        return "guard_post".equals(h.data().jobKind);
    }

    static boolean hostile(LivingEntity e) {
        return e instanceof Zombie || e instanceof AbstractIllager || e instanceof Vex || e instanceof Ravager || e instanceof Zoglin;
    }

    static HabitantSchedule.Phase phase(HabitantEntity h) {
        return h.phase();
    }

    @Nullable
    static ServerLevel server(HabitantEntity h) {
        return h.level() instanceof ServerLevel sl ? sl : null;
    }

    /** Marche jusqu'a un bloc ou a cote (un lit, un poste sont des blocs pleins : le chemin vise une case voisine). */
    static void walkTo(HabitantEntity h, BlockPos p, double speed) {
        net.minecraft.world.level.pathfinder.Path path = h.getNavigation().createPath(p, 1);
        if (path != null) {
            h.getNavigation().moveTo(path, speed);
        }
    }

    // ------------------------------------------------------------------ fuite

    /** Fuit pendant 5 s apres une blessure (ou quand l'hostilite du village pose la memoire HURT_BY). */
    static final class Flee extends Goal {
        private final HabitantEntity h;
        private Vec3 to;
        private long until;

        Flee(HabitantEntity h) {
            this.h = h;
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            if (guard(h)) {
                return false;
            }
            LivingEntity a = h.getLastHurtByMob();
            boolean recent = a != null && h.tickCount - h.getLastHurtByMobTimestamp() < 100;
            if (!recent && h.getBrain().getMemory(MemoryModuleType.HURT_BY).isEmpty()) {
                return false;
            }
            Vec3 from = a != null ? a.position() : h.position().add(h.getRandom().nextGaussian(), 0, h.getRandom().nextGaussian());
            to = DefaultRandomPos.getPosAway(h, 16, 7, from);
            return to != null;
        }

        @Override
        public void start() {
            if (h.isSleeping()) {
                h.stopSleeping();
            }
            h.data().state = HabitantState.FLEEING;
            h.getNavigation().moveTo(to.x, to.y, to.z, RUN);
            until = h.level().getGameTime() + 100;
        }

        @Override
        public boolean canContinueToUse() {
            return !h.getNavigation().isDone() && h.level().getGameTime() < until;
        }

        @Override
        public void stop() {
            h.data().state = HabitantState.IDLE;
        }
    }

    // ------------------------------------------------------------------ echange, cible de memoire

    static final class Trade extends Goal {
        private final HabitantEntity h;

        Trade(HabitantEntity h) {
            this.h = h;
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK, Flag.JUMP));
        }

        @Override
        public boolean canUse() {
            Player p = h.getTradingPlayer();
            return p != null && h.distanceToSqr(p) < 256;
        }

        @Override
        public void start() {
            h.getNavigation().stop();
            h.data().state = HabitantState.TRADING;
        }

        @Override
        public void tick() {
            Player p = h.getTradingPlayer();
            if (p != null) {
                h.getLookControl().setLookAt(p, 30F, 30F);
            }
        }

        @Override
        public void stop() {
            h.data().state = HabitantState.IDLE;
        }
    }

    /** Suit une cible de marche posee par le code du mod dans la memoire WALK_TARGET (hostilite du village : s'eloigner du joueur). */
    static final class BrainWalk extends Goal {
        private final HabitantEntity h;
        private BlockPos target;
        private int close;
        private long until;

        BrainWalk(HabitantEntity h) {
            this.h = h;
            setFlags(EnumSet.of(Flag.MOVE));
        }

        @Override
        public boolean canUse() {
            Optional<WalkTarget> w = h.getBrain().getMemory(MemoryModuleType.WALK_TARGET);
            if (w.isEmpty()) {
                return false;
            }
            target = w.get().getTarget().currentBlockPosition();
            close = w.get().getCloseEnoughDist();
            walkTo(h, target, Math.max(WALK, w.get().getSpeedModifier()));
            return true;
        }

        @Override
        public void start() {
            until = h.level().getGameTime() + 200;
        }

        @Override
        public boolean canContinueToUse() {
            return h.level().getGameTime() < until && !h.getNavigation().isDone()
                   && !target.closerToCenterThan(h.position(), close + 1.0);
        }

        @Override
        public void stop() {
            h.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
        }
    }

    // ------------------------------------------------------------------ raid et cloche

    static final class Hide extends Goal {
        private final HabitantEntity h;
        private long next;
        @Nullable
        private BlockPos bed;

        Hide(HabitantEntity h) {
            this.h = h;
            setFlags(EnumSet.of(Flag.MOVE));
        }

        private boolean danger(ServerLevel sl) {
            Raid raid = sl.getRaidAt(h.blockPosition());
            if (raid != null && raid.isActive()) {
                return true;
            }
            Optional<Long> bell = h.getBrain().getMemory(MemoryModuleType.HEARD_BELL_TIME);
            return bell.isPresent() && sl.getGameTime() - bell.get() < 600;
        }

        @Override
        public boolean canUse() {
            if (guard(h)) {
                return false;
            }
            ServerLevel sl = server(h);
            if (sl == null || sl.getGameTime() < next) {
                return false;
            }
            next = sl.getGameTime() + 40;
            if (!danger(sl)) {
                return false;
            }
            bed = HabitantPois.home(sl, h, false);
            return true;
        }

        @Override
        public void start() {
            h.data().state = HabitantState.HIDING;
            if (bed != null) {
                walkTo(h, bed, RUN);
            } else {
                h.getNavigation().stop();
            }
        }

        @Override
        public void tick() {
            if (bed != null && h.getNavigation().isDone() && !bed.closerToCenterThan(h.position(), 2.5)
                && h.level().getGameTime() >= next) {
                next = h.level().getGameTime() + 40;
                walkTo(h, bed, RUN);
            }
        }

        @Override
        public boolean canContinueToUse() {
            ServerLevel sl = server(h);
            return sl != null && danger(sl);
        }

        @Override
        public void stop() {
            h.data().state = HabitantState.IDLE;
        }
    }

    // ------------------------------------------------------------------ sommeil

    static final class Sleep extends Goal {
        private final HabitantEntity h;
        private long next, started, repath;
        @Nullable
        private BlockPos bed;

        Sleep(HabitantEntity h) {
            this.h = h;
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK, Flag.JUMP));
        }

        @Override
        public boolean canUse() {
            ServerLevel sl = server(h);
            if (sl == null || phase(h) != HabitantSchedule.Phase.SLEEP || sl.getGameTime() < next) {
                return false;
            }
            next = sl.getGameTime() + 100;
            bed = HabitantPois.home(sl, h, true);
            return bed != null && !sl.getBlockState(bed).getValue(BedBlock.OCCUPIED);
        }

        @Override
        public void start() {
            started = h.level().getGameTime();
            repath = started + 60;
            h.data().state = HabitantState.GOING_HOME;
            walkTo(h, bed, WALK);
        }

        @Override
        public void tick() {
            if (h.isSleeping() || bed == null) {
                return;
            }
            long now = h.level().getGameTime();
            if (bed.closerToCenterThan(h.position(), 2.0)) {
                if (!h.level().getBlockState(bed).getValue(BedBlock.OCCUPIED)) {
                    h.getNavigation().stop();
                    h.startSleeping(bed);
                }
            } else if (h.getNavigation().isDone() && now >= repath) {
                repath = now + 60;
                walkTo(h, bed, WALK);
            }
        }

        @Override
        public boolean canContinueToUse() {
            if (phase(h) != HabitantSchedule.Phase.SLEEP || bed == null || !HabitantPois.isBed(h.level().getBlockState(bed))) {
                return false;
            }
            if (!h.isSleeping() && h.level().getGameTime() - started > 600) {
                next = h.level().getGameTime() + 600;
                return false;
            }
            return true;
        }

        @Override
        public void stop() {
            if (h.isSleeping()) {
                h.stopSleeping();
            }
            h.data().state = HabitantState.IDLE;
        }
    }

    // ------------------------------------------------------------------ travail

    static final class Work extends Goal {
        private final HabitantEntity h;
        private long next, repath, swingAt;
        private boolean restocked;
        @Nullable
        private BlockPos site;

        Work(HabitantEntity h) {
            this.h = h;
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            ServerLevel sl = server(h);
            if (sl == null || h.isBaby() || phase(h) != HabitantSchedule.Phase.WORK || sl.getGameTime() < next || h.data().village != null) {
                return false;
            }
            next = sl.getGameTime() + 100;
            site = HabitantPois.jobSite(sl, h);
            return site != null;
        }

        @Override
        public void start() {
            restocked = false;
            repath = h.level().getGameTime() + 60;
            h.data().state = HabitantState.GOING_TO_WORK;
            walkTo(h, site, WALK);
        }

        @Override
        public void tick() {
            long now = h.level().getGameTime();
            if (site.closerToCenterThan(h.position(), 2.5)) {
                h.getNavigation().stop();
                h.getLookControl().setLookAt(site.getX() + 0.5, site.getY() + 0.5, site.getZ() + 0.5);
                h.data().state = HabitantState.WORKING;
                if (!restocked) {
                    restocked = true;
                    if (h.shouldRestock()) {
                        h.restock();
                    }
                }
                if (now >= swingAt) {
                    swingAt = now + 60 + h.getRandom().nextInt(60);
                    h.swing(InteractionHand.MAIN_HAND);
                }
            } else if (h.getNavigation().isDone() && now >= repath) {
                repath = now + 60;
                walkTo(h, site, WALK);
            }
        }

        @Override
        public boolean canContinueToUse() {
            return phase(h) == HabitantSchedule.Phase.WORK && !h.isTrading()
                   && h.getBrain().getMemory(MemoryModuleType.JOB_SITE).isPresent();
        }

        @Override
        public void stop() {
            h.data().state = HabitantState.IDLE;
        }
    }

    /** Un sans-metier (ni niais ni enfant) cherche un poste libre pendant les heures de travail, toutes les 30 s. */
    static final class FindJob extends Goal {
        private final HabitantEntity h;
        private long next;

        FindJob(HabitantEntity h) {
            this.h = h;
        }

        @Override
        public boolean canUse() {
            ServerLevel sl = server(h);
            if (sl == null || h.isBaby() || sl.getGameTime() < next || phase(h) != HabitantSchedule.Phase.WORK
                || h.getVillagerData().getProfession() != VillagerProfession.NONE || h.data().village != null) {
                return false;
            }
            next = sl.getGameTime() + 600;
            if (!HabitantPois.acquireJob(sl, h)) {
                h.data().state = HabitantState.LOOKING_FOR_WORK;
            }
            return false;
        }
    }

    // ------------------------------------------------------------------ 1.1.0 (lot 3) : metiers des villages de joueur

    /**
     * Travail au bloc metier : l'activite propose une tache (cible, duree, effet) ; il marche jusqu'a la cible, fait son geste (outil en
     * main) puis applique l'effet. Pas de tache : il note la raison (stockage plein, pas d'outil...) et reessaie 10 s plus tard. Une cible
     * injoignable en 20 s est ecartee 5 minutes.
     */
    static final class JobWork extends Goal {
        private final HabitantEntity h;
        private long next, repath, arrived, giveUp, swingAt;
        @Nullable
        private BlockPos via;
        private boolean ascending;
        @Nullable
        private fr.pioneers.society.village.job.Activity.Ctx ctx;
        @Nullable
        private fr.pioneers.society.village.job.Activity.Task task;
        private boolean done;

        JobWork(HabitantEntity h) {
            this.h = h;
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            ServerLevel sl = server(h);
            if (sl == null || h.isBaby() || h.data().job == null || phase(h) != HabitantSchedule.Phase.WORK || sl.getGameTime() < next
                || h.isTrading()) {
                return false;
            }
            next = sl.getGameTime() + 40;
            BlockPos jp = h.data().job;
            if (!sl.isLoaded(jp)) {
                return false;
            }
            if (!(sl.getBlockEntity(jp) instanceof fr.pioneers.society.village.job.JobTile tile) || !tile.workers.contains(h.getUUID())
                || tile.kind() == null) {
                fr.pioneers.society.village.job.JobService.unassign(h);
                return false;
            }
            //1.1.0 (lot 5) : outil use ou absent : il en reprend un au stockage (livre par le Coursier)
            if (!tile.hasTool() && tile.kind().spareTool() != null) {
                net.minecraft.world.item.ItemStack spare = tile.take(sl, tile.kind().tool, 1);
                if (!spare.isEmpty()) {
                    tile.tool.setStackInSlot(0, spare);
                    tile.records.add(sl, "tool_spare", spare.getHoverName());
                }
            }
            fr.pioneers.society.village.parcel.Parcel b = tile.building(sl);
            String status;
            if (b == null || fr.pioneers.society.village.parcel.ParcelLogic.fault(sl, b) != null) {
                status = "invalid_parcel";
            } else if (!tile.hasStorage(sl)) {
                status = "no_storage";
            } else {
                ctx = new fr.pioneers.society.village.job.Activity.Ctx(sl, h, tile, tile.kind(), b, tile.works(sl, b));
                //1.1.0 (lot 13) : ce qu'il porte va d'abord au stockage de son bloc ; bloque, il va chercher ce qui manque (Entrepot, sinon
                //le bloc metier qui en a de trop)
                boolean fetching = false;
                task = fr.pioneers.society.village.job.Supply.bringBack(ctx);
                if (task == null) {
                    task = fr.pioneers.society.village.job.Activity.of(tile.kind()).next(ctx);
                }
                if (task == null && !"storage_full".equals(ctx.status)) {
                    net.minecraft.world.item.ItemStack need = fr.pioneers.society.village.job.JobStatus.need(sl, tile, ctx.status);
                    task = fr.pioneers.society.village.job.Supply.fetch(ctx, need.isEmpty() ? null : need.getItem());
                    fetching = task != null;
                }
                if (task != null) {
                    String st = fetching ? "fetching" : "";
                    if (!tile.status.equals(st)) {
                        tile.status = st;
                        tile.setChanged();
                    }
                    if (tile.records.resume(sl)) {
                        tile.setChanged();
                    }
                    h.data().jobStatus = st;
                    h.bubble(tile.level() >= fr.pioneers.society.village.job.JobLevels.MAX ? 2 : 0);
                    h.need(net.minecraft.world.item.ItemStack.EMPTY);
                    return true;
                }
                status = ctx.status;
            }
            next = sl.getGameTime() + 200;
            if (!status.equals(tile.status)) {
                tile.status = status;
                tile.setChanged();
            }
            h.data().jobStatus = status;
            //bulle : arret qui demande le joueur (pas « assez de stock » ni « rien a faire »), avec l'objet qui manque (lot 10)
            boolean blocked = !"enough".equals(status) && !"nothing".equals(status) && !"waiting_stock".equals(status);
            h.bubble(blocked ? 1 : 0);
            h.need(blocked ? fr.pioneers.society.village.job.JobStatus.need(sl, tile, status) : net.minecraft.world.item.ItemStack.EMPTY);
            if (blocked && tile.records.stop(sl, status)) {
                tile.setChanged();
            }
            return false;
        }

        @Override
        public void start() {
            long now = h.level().getGameTime();
            done = false;
            arrived = -1;
            repath = now + 40;
            giveUp = now + 400;
            via = task.climb() ? ctx.via : null;
            h.data().state = HabitantState.GOING_TO_WORK;
            if (ctx.tile.hasTool()) {
                h.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, ctx.tile.tool.getStackInSlot(0).copy());
            }
            if (via == null || !inColumn()) {
                walkTo(h, via != null ? via : task.target(), WALK);
            }
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        /** Dans la colonne de l'echelle du puits (lot 4). */
        private boolean inColumn() {
            return via != null && Math.abs(h.getX() - (via.getX() + 0.5)) < 1.2 && Math.abs(h.getZ() - (via.getZ() + 0.5)) < 1.2
                   && h.getY() <= via.getY() + 1.5;
        }

        /** Monte ou descend le long de l'echelle vers la hauteur {@code feet} ; vrai une fois arrive. */
        private boolean climbTo(double feet) {
            h.getNavigation().stop();
            h.climbing = true;
            h.setNoGravity(true);
            double dy = feet - h.getY();
            double step = Math.max(-0.18, Math.min(0.18, dy));
            h.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
            h.setPos(via.getX() + 0.5, h.getY() + step, via.getZ() + 0.5);
            return Math.abs(dy) < 0.05;
        }

        /** Sortie du puits : pose l'habitant sur le sol de la Mine, a cote de la bouche, et lui rend la gravite. */
        private void leaveShaft() {
            BlockPos out = via.north(2);
            BlockPos stand = h.level().getBlockState(out).isAir() ? out : via.above();
            h.setPos(stand.getX() + 0.5, stand.getY(), stand.getZ() + 0.5);
            h.climbing = false;
            h.setNoGravity(false);
        }

        @Override
        public void tick() {
            //1.1.0 (lot 13) : un tick sur deux, le selecteur fait tourner les buts sans relire canContinueToUse : sans ce garde, l'effet d'une
            //tache finie s'appliquait une seconde fois (deux prises, deux fabrications)
            if (done || task == null && via == null) {
                return;
            }
            long now = h.level().getGameTime();
            BlockPos t = task == null ? via : task.target();
            if (via != null && (ascending || h.climbing || inColumn())) {
                //puits : par l'echelle seulement (le chemin vanilla ne descend pas les echelles)
                if (ascending) {
                    if (climbTo(via.getY())) {
                        leaveShaft();
                        ascending = false;
                        done = true;
                    }
                    return;
                }
                if (arrived < 0) {
                    if (!climbTo(t.getY() + 1)) {
                        return;
                    }
                    arrived = now;
                    h.data().state = HabitantState.WORKING;
                }
            }
            double dx = h.getX() - (t.getX() + 0.5), dz = h.getZ() - (t.getZ() + 0.5), dy = h.getY() - t.getY();
            boolean close = dx * dx + dz * dz <= 6.25 && Math.abs(dy) <= 3.5;
            if (arrived < 0 && close && via == null) {
                arrived = now;
                h.getNavigation().stop();
                h.data().state = HabitantState.WORKING;
            }
            if (arrived >= 0) {
                h.getLookControl().setLookAt(t.getX() + 0.5, t.getY() + 0.5, t.getZ() + 0.5);
                if (now >= swingAt) {
                    swingAt = now + 12;
                    h.swing(InteractionHand.MAIN_HAND);
                }
                if (now - arrived >= task.ticks()) {
                    ctx.target = t;
                    task.effect().accept(ctx);
                    ctx.tile.setChanged();
                    next = now + 5;
                    //dans le puits : la tache suivante s'enchaine sur place (pas de remontee entre deux gestes)
                    if (via != null && phase(h) == HabitantSchedule.Phase.WORK) {
                        fr.pioneers.society.village.job.Activity.Task more = fr.pioneers.society.village.job.Activity.of(ctx.kind).next(ctx);
                        if (more != null && more.climb()) {
                            task = more;
                            arrived = -1;
                            return;
                        }
                        ascending = true;
                        return;
                    }
                    done = true;
                }
            } else if (now >= giveUp) {
                ctx.tile.skip.put(t.immutable(), now + 6000);
                done = true;
            } else if (now >= repath && h.getNavigation().isDone()) {
                repath = now + 40;
                walkTo(h, via != null ? via : t, WALK);
            }
        }

        @Override
        public boolean canContinueToUse() {
            if (via != null && h.climbing && !done) {
                //on ne laisse jamais un mineur pendu a l'echelle : il remonte d'abord
                if (phase(h) != HabitantSchedule.Phase.WORK || h.data().job == null || h.isTrading()) {
                    ascending = true;
                }
                return true;
            }
            return !done && phase(h) == HabitantSchedule.Phase.WORK && !h.isTrading() && h.data().job != null;
        }

        @Override
        public void stop() {
            if (h.climbing && via != null) {
                leaveShaft();
            }
            h.climbing = false;
            h.setNoGravity(false);
            ascending = false;
            via = null;
            h.data().state = HabitantState.IDLE;
            h.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, net.minecraft.world.item.ItemStack.EMPTY);
            task = null;
            ctx = null;
        }
    }

    /** Sans emploi d'un village de joueur : prend une place libre si l'HDV affecte d'office (toutes les 30 s, heures de travail). */
    static final class VillageFindJob extends Goal {
        private final HabitantEntity h;
        private long next;

        VillageFindJob(HabitantEntity h) {
            this.h = h;
        }

        @Override
        public boolean canUse() {
            ServerLevel sl = server(h);
            if (sl == null || h.isBaby() || h.data().village == null || h.data().job != null || sl.getGameTime() < next
                || phase(h) != HabitantSchedule.Phase.WORK) {
                return false;
            }
            next = sl.getGameTime() + 600;
            var settings = h.villageSettings();
            if (settings != null && settings.autoJob && !fr.pioneers.society.village.job.JobService.autoJob(sl, h)) {
                h.data().state = HabitantState.LOOKING_FOR_WORK;
            }
            return false;
        }
    }

    // ------------------------------------------------------------------ temps libre

    static final class Leisure extends Goal {
        private final HabitantEntity h;
        private long next, started, chatAt, moveAt;
        @Nullable
        private BlockPos spot;

        Leisure(HabitantEntity h) {
            this.h = h;
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        private static boolean free(HabitantSchedule.Phase p) {
            return p == HabitantSchedule.Phase.LEISURE || p == HabitantSchedule.Phase.MEAL;
        }

        @Override
        public boolean canUse() {
            ServerLevel sl = server(h);
            if (sl == null || !free(phase(h)) || sl.getGameTime() < next) {
                return false;
            }
            next = sl.getGameTime() + 200;
            spot = null;
            if (!h.data().has(HabitantData.Trait.HOMEBODY)) {
                Optional<GlobalPos> meet = h.getBrain().getMemory(MemoryModuleType.MEETING_POINT);
                if (meet.isPresent() && meet.get().dimension() == sl.dimension() && meet.get().pos().distSqr(h.blockPosition()) < 64 * 64) {
                    spot = meet.get().pos();
                }
            }
            if (spot == null) {
                spot = HabitantPois.home(sl, h, false);
            }
            return spot != null;
        }

        @Override
        public void start() {
            started = h.level().getGameTime();
            h.data().state = HabitantState.LEISURE;
            wander();
        }

        private void wander() {
            BlockPos p = spot.offset(h.getRandom().nextInt(9) - 4, 0, h.getRandom().nextInt(9) - 4);
            walkTo(h, p, WALK);
            moveAt = h.level().getGameTime() + 100 + h.getRandom().nextInt(100);
        }

        @Override
        public void tick() {
            ServerLevel sl = server(h);
            if (sl == null || !h.getNavigation().isDone()) {
                return;
            }
            long now = sl.getGameTime();
            if (now >= chatAt) {
                chatAt = now + (h.data().has(HabitantData.Trait.CHATTY) ? 100 : 200);
                chat(sl, now);
            } else if (now >= moveAt) {
                wander();
            }
        }

        private void chat(ServerLevel sl, long now) {
            List<HabitantEntity> near = sl.getEntitiesOfClass(HabitantEntity.class, h.getBoundingBox().inflate(5), o -> o != h && o.isAlive());
            HabitantEntity other = null;
            double best = Double.MAX_VALUE;
            for (HabitantEntity o : near) {
                double d = o.distanceToSqr(h);
                if (d < best) {
                    best = d;
                    other = o;
                }
            }
            if (other == null) {
                return;
            }
            h.getLookControl().setLookAt(other, 30F, 30F);
            other.getLookControl().setLookAt(h, 30F, 30F);
            //ragots vanilla : transfert de reputation, et un golem si le village en a besoin
            h.gossip(sl, other, now);
            breed(sl, other);
        }

        private void breed(ServerLevel sl, HabitantEntity other) {
            if (h.isBaby() || other.isBaby() || h.getAge() != 0 || other.getAge() != 0 || !h.canBreed() || !other.canBreed()
                || !HabitantPois.freeBed(sl, h.blockPosition())) {
                return;
            }
            //1.1.0 (lot 8) : village de joueur : naissances selon l'HDV et dans la limite de la population
            if (h.data().village != null) {
                var settings = h.villageSettings();
                var v = fr.pioneers.society.village.hall.PlayerVillages.get(sl.getServer()).of(h.data().village);
                if ((settings != null && !settings.births) || (v != null && v.habitants.size() >= fr.pioneers.society.village.hall.VillageRules.MAX_HABITANTS)) {
                    return;
                }
            }
            Villager baby = h.getBreedOffspring(sl, other);
            if (baby == null) {
                return;
            }
            h.setAge(6000);
            other.setAge(6000);
            h.eatAndDigestFood();
            other.eatAndDigestFood();
            baby.setAge(-24000);
            baby.moveTo(h.getX(), h.getY(), h.getZ(), 0.0F, 0.0F);
            sl.addFreshEntityWithPassengers(baby);
            sl.broadcastEntityEvent(baby, (byte) 12);
            //1.1.0 (lot 11) : annonce de naissance aux gestionnaires du village
            if (h.data().village != null) {
                fr.pioneers.society.village.map.VillageNotices.notify(sl.getServer(),
                      fr.pioneers.society.village.hall.PlayerVillages.get(sl.getServer()).of(h.data().village),
                      fr.pioneers.society.village.map.VillageNotices.Kind.BIRTH,
                      net.minecraft.network.chat.Component.translatable("village.pioneers.notice.birth", h.getName(), other.getName()));
            }
        }

        @Override
        public boolean canContinueToUse() {
            return free(phase(h)) && h.level().getGameTime() - started < 2400;
        }

        @Override
        public void stop() {
            h.data().state = HabitantState.IDLE;
        }
    }
}
