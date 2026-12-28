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

    /** 1.1.0 (lot 19) : quelques pas sur place, sans se presser. */
    static final double STEP = 0.42;

    public static void register(HabitantEntity h, GoalSelector g) {
        g.addGoal(0, new FloatGoal(h));
        //1.1.0 (lot 14) : l'habitant qui quitte le village s'en va, rien ne l'arrete
        g.addGoal(1, new Leave(h));
        //1.1.0 (lot 15) : ordre du joueur (le suivre, attendre) ; rassemblement a l'hotel de ville
        g.addGoal(2, new Orders(h));
        g.addGoal(3, new Gather(h));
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
        //1.1.0 (lot 14) : le repas, assis a la Cuisine du village
        g.addGoal(6, new Meal(h));
        g.addGoal(7, new Leisure(h));
        //1.1.0 (lot 19) : plus de promenade au hasard : il se tient a son poste, chez lui ou a l'hotel de ville
        g.addGoal(8, new Stay(h));
        g.addGoal(9, new LookAtPlayerGoal(h, Player.class, 8.0F) {
            @Override
            public boolean canUse() {
                return !h.isSleeping() && super.canUse();
            }

            @Override
            public void start() {
                super.start();
                h.greet();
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

    /** 1.1.0 (lot 15) : village de joueur de l'habitant, ou null. */
    @Nullable
    static fr.pioneers.society.village.hall.PlayerVillages.Village village(ServerLevel sl, HabitantEntity h) {
        return h.data().village == null ? null : fr.pioneers.society.village.hall.PlayerVillages.get(sl.getServer()).of(h.data().village);
    }

    static boolean hostile(LivingEntity e) {
        return e instanceof Zombie || e instanceof AbstractIllager || e instanceof Vex || e instanceof Ravager || e instanceof Zoglin;
    }

    /**
     * 1.1.0 (lot 17) : prochain essai d'un but a {@code base} ticks, a 10 % pres au hasard : des habitants arrives ensemble (village charge
     * d'un coup) ne refont pas tous leurs recherches au meme tick (mesure a 100 habitants : pics de 15 a 25 ms toutes les 10 s sans cela).
     */
    static long later(HabitantEntity h, long now, int base) {
        int spread = Math.max(1, base / 5);
        return now + base - spread / 2 + h.getRandom().nextInt(spread + 1);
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
            //1.1.0 (lot 15) : alerte de l'HDV ; la cloche rassemble (reglage de l'HDV) au lieu de mettre a l'abri
            var v = village(sl, h);
            if (v != null && v.alertUntil > sl.getGameTime()) {
                return true;
            }
            if (v != null && v.settings.bellGather) {
                return false;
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
            next = later(h, sl.getGameTime(), 40);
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
                next = later(h, h.level().getGameTime(), 40);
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
            next = later(h, sl.getGameTime(), 100);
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
                next = later(h, h.level().getGameTime(), 600);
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

    /**
     * Travail d'un habitant d'un village sauvage a son poste vanilla (geste, reassort). 1.1.0 (lot 17) : ZONES IMPLICITES ({@link WildCrafts}) :
     * le Fermier recolte et replante les champs autour de son composteur, le Pecheur peche pres de son tonneau, le Carrier taille la roche pres
     * de son tailleur de pierre ; gestes seulement, rien ne sort.
     */
    static final class Work extends Goal {
        private final HabitantEntity h;
        private long next, repath, swingAt;
        private boolean restocked;
        @Nullable
        private BlockPos site;
        /** 1.1.0 (lot 17) : geste du metier, sa zone (relevee au plus toutes les 2 minutes), la cible en cours et ses coups. */
        @Nullable
        private WildCrafts.Craft craft;
        private java.util.List<BlockPos> zone = java.util.List.of();
        @Nullable
        private BlockPos zoneOf;
        private long zoneAt, nextSpot;
        @Nullable
        private WildCrafts.Spot spot;
        private int strokes, cursor, tries;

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
            next = later(h, sl.getGameTime(), 100);
            site = HabitantPois.jobSite(sl, h);
            return site != null;
        }

        @Override
        public void start() {
            restocked = false;
            long now = h.level().getGameTime();
            repath = now + 60;
            h.data().state = HabitantState.GOING_TO_WORK;
            craft = WildCrafts.of(h);
            spot = null;
            nextSpot = 0;
            if (craft != null) {
                h.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, craft.tool());
                h.setDropChance(net.minecraft.world.entity.EquipmentSlot.MAINHAND, 0F);
                if (!site.equals(zoneOf) || now - zoneAt > 2400) {
                    zone = WildCrafts.scan((ServerLevel) h.level(), craft, site);
                    zoneOf = site;
                    zoneAt = now;
                }
            }
            walkTo(h, site, WALK);
        }

        @Override
        public void tick() {
            ServerLevel sl = (ServerLevel) h.level();
            long now = sl.getGameTime();
            //1.1.0 (lot 17) : une fois au travail, la cible suivante se choisit d'ou il est (pas d'aller-retour au poste)
            if (spot == null && craft != null && restocked && now >= nextSpot) {
                pick(sl, now);
            }
            BlockPos goal = spot != null ? spot.stand() : site;
            boolean there = goal.closerToCenterThan(h.position(), spot != null ? 1.6 : 2.5)
                            || spot == null && craft != null && restocked && site.closerToCenterThan(h.position(), WildCrafts.radius(craft) + 2);
            if (there) {
                h.getNavigation().stop();
                BlockPos look = spot != null ? spot.target() : site;
                h.getLookControl().setLookAt(look.getX() + 0.5, look.getY() + 0.5, look.getZ() + 0.5);
                h.data().state = HabitantState.WORKING;
                tries = 0;
                if (!restocked) {
                    restocked = true;
                    if (h.shouldRestock()) {
                        h.restock();
                    }
                }
                if (now < swingAt) {
                    return;
                }
                if (spot != null) {
                    //un coup du geste du metier ; la cible finie, une pause puis la suivante
                    swingAt = now + craft.stroke(h.getRandom());
                    h.swing(InteractionHand.MAIN_HAND);
                    if (!WildCrafts.act(sl, h, craft, spot, strokes++, zone)) {
                        spot = null;
                        nextSpot = now + craft.pause(h.getRandom());
                    }
                } else {
                    swingAt = now + 60 + h.getRandom().nextInt(60);
                    h.swing(InteractionHand.MAIN_HAND);
                }
            } else if (h.getNavigation().isDone() && now >= repath) {
                repath = now + 60;
                if (spot != null && ++tries > 3) {
                    //cible injoignable : il la laisse et revient au poste
                    WildCrafts.release(sl, h, craft, spot);
                    spot = null;
                    nextSpot = now + 200;
                    goal = site;
                }
                walkTo(h, goal, WALK);
            }
        }

        /** 1.1.0 (lot 17) : cible suivante du geste du metier (ou une pause de 10 s s'il n'y a rien a faire). */
        private void pick(ServerLevel sl, long now) {
            spot = zone.isEmpty() ? null : WildCrafts.next(sl, craft, zone, cursor, h.blockPosition());
            if (!zone.isEmpty()) {
                cursor = Math.floorMod(cursor + 1 + h.getRandom().nextInt(5), zone.size());
            }
            strokes = 0;
            tries = 0;
            if (spot == null) {
                nextSpot = now + 200;
            } else {
                repath = now + 40;
                walkTo(h, spot.stand(), WALK);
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
            if (craft != null) {
                if (h.level() instanceof ServerLevel sl) {
                    WildCrafts.release(sl, h, craft, spot);
                }
                h.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, net.minecraft.world.item.ItemStack.EMPTY);
            }
            spot = null;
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
            next = later(h, sl.getGameTime(), 600);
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
        /** 1.1.0 (lot 16) : le Batisseur est deja monte sur son echafaudage pour cette tache. */
        private boolean perched;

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
            next = later(h, sl.getGameTime(), 40);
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
                //1.1.0 (lot 18) : une parcelle a moitie chargee ne dit pas « aucun coffre »
                status = tile.storageUnloaded() ? "nothing" : "no_storage";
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
            next = later(h, sl.getGameTime(), 200);
            if (!status.equals(tile.status)) {
                tile.status = status;
                tile.setChanged();
            }
            h.data().jobStatus = status;
            //bulle : arret qui demande le joueur (pas « assez de stock » ni « rien a faire »), avec l'objet qui manque (lot 10)
            boolean blocked = fr.pioneers.society.village.job.JobStatus.blocking(status);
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
            perched = false;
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
            //1.1.0 (lot 16) : geste de loin (Batisseur : un toit se pose depuis le sol, une fondation depuis le bord)
            boolean close = task != null && task.far() ? dx * dx + dz * dz <= 20.25 && dy >= -9.5 && dy <= 4.5
                                                       : dx * dx + dz * dz <= 6.25 && Math.abs(dy) <= 3.5;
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
                    if (h.getRandom().nextInt(16) == 0) {
                        h.voice("work", 0.5F);
                    }
                }
                //1.1.0 (lot 14) : l'humeur regle la vitesse du geste (70 a 115 %)
                if (now - arrived >= fr.pioneers.society.habitant.HabitantNeeds.ticks(task.ticks(), h.mood())) {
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
            } else if (task != null && task.far() && !perched && now >= giveUp - 300 && h.getNavigation().isDone()) {
                //1.1.0 (lot 16) : le Batisseur que le chemin ne mene pas a portee (haut d'un mur, tour) monte sur son echafaudage
                perched = true;
                BlockPos spot = fr.pioneers.society.village.job.BuildActivity.perch(ctx.level, t);
                if (spot != null) {
                    h.teleportTo(spot.getX() + 0.5, spot.getY(), spot.getZ() + 0.5);
                    h.level().playSound(null, spot, net.minecraft.sounds.SoundEvents.LADDER_STEP, net.minecraft.sounds.SoundSource.NEUTRAL, 0.8F, 1F);
                }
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
            next = later(h, sl.getGameTime(), 600);
            var settings = h.villageSettings();
            if (settings != null && settings.autoJob && !fr.pioneers.society.village.job.JobService.autoJob(sl, h)) {
                h.data().state = HabitantState.LOOKING_FOR_WORK;
            }
            return false;
        }
    }

    // ------------------------------------------------------------------ 1.1.0 (lot 19) : se tenir quelque part

    /**
     * 1.1.0 (lot 19, Guillaume : « moins errants : Maison, HDV, Travail ») : remplace la promenade au hasard. L'habitant sans rien a faire va au
     * lieu du moment ({@link HabitantPlaces}) et y RESTE : une chaise libre s'il y en a une, sinon quelques pas toutes les 15 a 40 s (un enfant
     * bouge davantage), jamais hors de la zone. Lieu injoignable : il attend ou il est et reessaie deux minutes plus tard.
     */
    static final class Stay extends Goal {
        private final HabitantEntity h;
        private long next, check, moveAt, repath, seatedUntil;
        private int tries;
        @Nullable
        private HabitantPlaces.Place place;
        @Nullable
        private BlockPos chair;

        Stay(HabitantEntity h) {
            this.h = h;
            setFlags(EnumSet.of(Flag.MOVE));
        }

        @Override
        public boolean canUse() {
            ServerLevel sl = server(h);
            if (sl == null || sl.getGameTime() < next || h.isSleeping() || h.isPassenger() || h.data().leaving) {
                return false;
            }
            next = later(h, sl.getGameTime(), 20);
            return true;
        }

        @Override
        public void start() {
            long now = h.level().getGameTime();
            check = now;
            repath = now;
            seatedUntil = 0;
            tries = 0;
            chair = null;
            moveAt = now + 100 + h.getRandom().nextInt(300);
        }

        @Override
        public void tick() {
            ServerLevel sl = server(h);
            if (sl == null) {
                return;
            }
            long now = sl.getGameTime();
            if (now >= check) {
                check = later(h, now, 100);
                HabitantPlaces.Place p = HabitantPlaces.of(sl, h, phase(h));
                if (place == null || !p.pos().equals(place.pos())) {
                    tries = 0;
                    repath = now;
                }
                place = p;
            }
            if (place == null) {
                return;
            }
            if (seatedUntil > 0) {
                if (now < seatedUntil && h.isPassenger() && place.contains(h.blockPosition())) {
                    return;
                }
                Seats.stand(h);
                seatedUntil = 0;
                moveAt = now + 40;
            }
            if (!place.contains(h.blockPosition())) {
                chair = null;
                if (now >= repath && h.getNavigation().isDone()) {
                    boolean lost = ++tries > 8;
                    repath = now + (lost ? 2400 : 60);
                    tries = lost ? 0 : tries;
                    h.data().state = lost ? HabitantState.IDLE : place.state() == HabitantState.AT_WORK ? HabitantState.GOING_TO_WORK
                                                                                                       : HabitantState.HEADING;
                    if (!lost) {
                        walkTo(h, place.pos(), WALK);
                    }
                }
                return;
            }
            tries = 0;
            h.data().state = place.state();
            if (chair != null && chair.closerToCenterThan(h.position(), 1.6)) {
                if (Seats.sit(h, chair)) {
                    seatedUntil = now + 600 + h.getRandom().nextInt(900);
                }
                chair = null;
                return;
            }
            if (now < moveAt || !h.getNavigation().isDone()) {
                return;
            }
            boolean calm = !h.isBaby();
            moveAt = now + (calm ? 300 + h.getRandom().nextInt(500) : 60 + h.getRandom().nextInt(140));
            if (phase(h) == HabitantSchedule.Phase.SLEEP) {
                return;
            }
            if (calm && place.state() != HabitantState.AT_CAMP && h.getRandom().nextBoolean()) {
                BlockPos at = h.blockPosition();
                chair = Seats.free(sl, new BlockPos(Math.max(place.x0(), at.getX() - 8), at.getY() - 2, Math.max(place.z0(), at.getZ() - 8)),
                      new BlockPos(Math.min(place.x1(), at.getX() + 8), at.getY() + 2, Math.min(place.z1(), at.getZ() + 8)), at);
            }
            BlockPos to = chair != null ? chair : HabitantPlaces.stand(sl, h, place);
            if (to != null) {
                walkTo(h, to, calm ? STEP : WALK);
            }
        }

        @Override
        public boolean canContinueToUse() {
            return !h.isSleeping() && !h.data().leaving && (seatedUntil > 0 || !h.isPassenger());
        }

        @Override
        public void stop() {
            if (seatedUntil > 0) {
                Seats.stand(h);
                seatedUntil = 0;
            }
            h.getNavigation().stop();
            h.data().state = HabitantState.IDLE;
        }
    }

    // ------------------------------------------------------------------ temps libre

    static final class Leisure extends Goal {
        private final HabitantEntity h;
        private long next, started, chatAt, moveAt, seatedUntil, noteAt;
        @Nullable
        private BlockPos spot, chair;
        /** 1.1.0 (lot 14) : jour de fete (rendez-vous a l'hotel de ville). */
        private boolean festival;
        /** 1.1.0 (lot 19) : la zone ou il passe son temps libre. */
        @Nullable
        private HabitantPlaces.Place place;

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
            next = later(h, sl.getGameTime(), 200);
            spot = null;
            //1.1.0 (lot 14) : fete de saison : tout le village a l'hotel de ville ; pluie : chez soi
            festival = false;
            var settings = h.villageSettings();
            if (h.data().village != null && settings != null && settings.festivals && !h.data().leaving
                && fr.pioneers.society.village.hall.VillageLife.festival(sl) != null) {
                var v = fr.pioneers.society.village.hall.PlayerVillages.get(sl.getServer()).of(h.data().village);
                if (v != null && v.hall != null && v.hall.distSqr(h.blockPosition()) < 96 * 96) {
                    spot = v.hall;
                    place = HabitantPlaces.Place.around(v.hall, 6, HabitantState.CELEBRATING);
                    festival = true;
                    return true;
                }
            }
            if (sl.isRainingAt(h.blockPosition().above(2)) || sl.isRaining() && !sl.canSeeSky(h.blockPosition().above())) {
                place = HabitantPlaces.home(sl, h);
                if (place != null) {
                    spot = place.pos();
                    return true;
                }
            }
            //1.1.0 (lot 19) : l'hotel de ville ou la cloche le soir, chez soi au repas et avant le coucher ; hors de tout village : son camp (Stay)
            place = HabitantPlaces.of(sl, h, phase(h));
            if (place.state() == HabitantState.AT_CAMP) {
                return false;
            }
            spot = place.pos();
            return spot != null;
        }

        @Override
        public void start() {
            started = h.level().getGameTime();
            seatedUntil = 0;
            chair = null;
            h.data().state = festival ? HabitantState.CELEBRATING : HabitantState.LEISURE;
            wander();
        }

        private void wander() {
            //1.1.0 (lot 14) : une chaise libre pres du lieu (hors fete) ; lot 19 : deux fois sur trois, et il ne bouge plus que toutes les 15 a 40 s
            chair = null;
            if (!(h.level() instanceof ServerLevel sl) || spot == null || place == null) {
                return;
            }
            if (!festival && h.getRandom().nextInt(3) > 0) {
                chair = Seats.free(sl, spot.offset(-6, -2, -6), spot.offset(6, 2, 6), spot);
            }
            BlockPos p = chair != null ? chair : place.contains(h.blockPosition()) ? HabitantPlaces.stand(sl, h, place) : spot;
            if (p != null) {
                walkTo(h, p, WALK);
            }
            moveAt = h.level().getGameTime() + (h.isBaby() || festival ? 80 + h.getRandom().nextInt(120) : 300 + h.getRandom().nextInt(500));
        }

        @Override
        public void tick() {
            ServerLevel sl = server(h);
            if (sl == null) {
                return;
            }
            long now = sl.getGameTime();
            //1.1.0 (lot 14) : assis ; fete (notes de musique, humeur +1 aujourd'hui)
            if (seatedUntil > 0) {
                if (now >= seatedUntil || !h.isPassenger()) {
                    Seats.stand(h);
                    seatedUntil = 0;
                    h.data().state = HabitantState.LEISURE;
                    wander();
                }
                return;
            }
            if (chair != null && chair.closerToCenterThan(h.position(), 1.6) && Seats.sit(h, chair)) {
                seatedUntil = now + 400 + h.getRandom().nextInt(500);
                h.data().state = HabitantState.SITTING;
                chair = null;
                return;
            }
            if (festival && spot.closerToCenterThan(h.position(), 8)) {
                long today = HabitantSchedule.day(sl.getDayTime());
                if (h.data().festDay != today) {
                    h.data().festDay = today;
                }
                if (now >= noteAt) {
                    noteAt = now + 40 + h.getRandom().nextInt(40);
                    sl.sendParticles(net.minecraft.core.particles.ParticleTypes.NOTE, h.getX(), h.getY() + 2.3, h.getZ(), 1, 0, 0, 0,
                          h.getRandom().nextInt(24) / 24D);
                }
            }
            if (!h.getNavigation().isDone()) {
                return;
            }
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
            h.voice(h.getRandom().nextInt(6) == 0 ? "laugh" : "talk", 0.8F);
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
            Seats.stand(h);
            seatedUntil = 0;
            h.data().state = HabitantState.IDLE;
        }
    }

    // ------------------------------------------------------------------ 1.1.0 (lot 14) : repas, depart

    /**
     * 1.1.0 (lot 14) : le REPAS a la Cuisine du village (heure du repas) : l'habitant va a une chaise libre de la parcelle de la Cuisine (sinon
     * pres du bloc), s'assoit, prend un plat a son stockage, le mange (son et miettes, 3 s) et se leve ; le bol vide retourne au stockage.
     * Plus de plat : pas de repas (a 14 h, celui qui l'a manque mange quand meme s'il en reste, {@code HabitantEntity.eat}).
     */
    static final class Meal extends Goal {
        static final int EAT = 60;
        private final HabitantEntity h;
        private long next, started, eatAt, repath;
        @Nullable
        private fr.pioneers.society.village.job.JobTile kitchen;
        @Nullable
        private BlockPos target;
        private boolean chair, done;
        private net.minecraft.world.item.ItemStack plate = net.minecraft.world.item.ItemStack.EMPTY;

        Meal(HabitantEntity h) {
            this.h = h;
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK, Flag.JUMP));
        }

        @Override
        public boolean canUse() {
            ServerLevel sl = server(h);
            if (sl == null || h.data().village == null || h.data().leaving || phase(h) != HabitantSchedule.Phase.MEAL || sl.getGameTime() < next
                || h.isTrading() || h.isSleeping()) {
                return false;
            }
            next = later(h, sl.getGameTime(), 100);
            if (h.data().ateDay >= HabitantSchedule.day(sl.getDayTime())) {
                return false;
            }
            kitchen = null;
            double bd = Double.MAX_VALUE;
            for (fr.pioneers.society.village.job.JobTile t : fr.pioneers.society.village.job.Supply.jobs(sl, h.data().village)) {
                if (t.kind() == fr.pioneers.society.village.job.JobKind.VILLAGE_KITCHEN && t.count(sl, net.minecraft.world.item.ItemStack::isEdible) > 0) {
                    double d = t.getBlockPos().distSqr(h.blockPosition());
                    if (d < bd) {
                        bd = d;
                        kitchen = t;
                    }
                }
            }
            if (kitchen == null || bd > 96 * 96) {
                return false;
            }
            fr.pioneers.society.village.parcel.Parcel b = kitchen.building(sl);
            target = null;
            chair = false;
            if (b != null) {
                target = Seats.free(sl, new BlockPos(b.x0, b.base - 1, b.z0), new BlockPos(b.x1, b.base + 3, b.z1), kitchen.getBlockPos());
                chair = target != null;
            }
            if (target == null) {
                target = kitchen.getBlockPos();
            }
            return true;
        }

        @Override
        public void start() {
            started = h.level().getGameTime();
            repath = started + 40;
            eatAt = -1;
            done = false;
            plate = net.minecraft.world.item.ItemStack.EMPTY;
            h.data().state = HabitantState.EATING;
            walkTo(h, target, WALK);
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        @Override
        public void tick() {
            ServerLevel sl = server(h);
            if (done || sl == null || kitchen == null || target == null) {
                return;
            }
            long now = sl.getGameTime();
            if (eatAt < 0) {
                double reach = chair ? 2.25 : 6.25;
                if (h.distanceToSqr(Vec3.atBottomCenterOf(target)) <= reach) {
                    h.getNavigation().stop();
                    if (chair && !Seats.sit(h, target)) {
                        chair = false;
                    }
                    plate = kitchen.take(sl, net.minecraft.world.item.ItemStack::isEdible, 1);
                    if (plate.isEmpty()) {
                        done = true;
                        next = later(h, now, 600);
                        return;
                    }
                    kitchen.setChanged();
                    h.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, plate.copy());
                    eatAt = now;
                } else if (now - started > 600) {
                    done = true;
                    next = later(h, now, 400);
                } else if (now >= repath && h.getNavigation().isDone()) {
                    repath = now + 40;
                    walkTo(h, target, WALK);
                }
                return;
            }
            if ((now - eatAt) % 8 == 0) {
                h.playSound(net.minecraft.sounds.SoundEvents.GENERIC_EAT, 0.5F, 0.9F + h.getRandom().nextFloat() * 0.2F);
                sl.sendParticles(new net.minecraft.core.particles.ItemParticleOption(net.minecraft.core.particles.ParticleTypes.ITEM, plate),
                      h.getX(), h.getEyeY() - 0.25, h.getZ(), 4, 0.12, 0.05, 0.12, 0.03);
            }
            if (now - eatAt >= EAT) {
                h.data().ateDay = HabitantSchedule.day(sl.getDayTime());
                if (plate.hasCraftingRemainingItem()) {
                    net.minecraft.world.item.ItemStack rest = kitchen.store(sl, plate.getCraftingRemainingItem().copy());
                    if (!rest.isEmpty()) {
                        h.spawnAtLocation(rest);
                    }
                }
                done = true;
            }
        }

        @Override
        public boolean canContinueToUse() {
            return !done && h.isAlive() && (eatAt >= 0 || phase(h) == HabitantSchedule.Phase.MEAL);
        }

        @Override
        public void stop() {
            Seats.stand(h);
            h.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, net.minecraft.world.item.ItemStack.EMPTY);
            h.data().state = HabitantState.IDLE;
            kitchen = null;
        }
    }

    /**
     * 1.1.0 (lot 14) : l'habitant qui quitte le village (trop malheureux) s'eloigne de l'endroit ou il etait, puis disparait dans un nuage
     * a 40 blocs de la, ou au bout de 2 minutes.
     */
    static final class Leave extends Goal {
        private final HabitantEntity h;
        private long started, repath;
        @Nullable
        private Vec3 from, dir;

        Leave(HabitantEntity h) {
            this.h = h;
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK, Flag.JUMP));
        }

        @Override
        public boolean canUse() {
            return h.data().leaving && !h.level().isClientSide;
        }

        @Override
        public void start() {
            started = h.level().getGameTime();
            repath = started;
            from = h.position();
            double a = h.getRandom().nextDouble() * Math.PI * 2;
            dir = new Vec3(Math.cos(a), 0, Math.sin(a));
            h.data().state = HabitantState.LEAVING;
            Seats.stand(h);
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        @Override
        public void tick() {
            ServerLevel sl = server(h);
            if (sl == null || from == null || dir == null) {
                return;
            }
            long now = sl.getGameTime();
            if (h.position().distanceToSqr(from) > 40 * 40 || now - started > 2400) {
                sl.sendParticles(net.minecraft.core.particles.ParticleTypes.POOF, h.getX(), h.getY() + 1, h.getZ(), 20, 0.3, 0.5, 0.3, 0.02);
                h.discard();
                return;
            }
            if (now >= repath && h.getNavigation().isDone()) {
                repath = now + 60;
                Vec3 t = h.position().add(dir.scale(16));
                h.getNavigation().moveTo(t.x, t.y, t.z, WALK);
            }
        }

        @Override
        public boolean canContinueToUse() {
            return h.isAlive() && h.data().leaving;
        }
    }

    /**
     * 1.1.0 (lot 15) : l'ORDRE du joueur (fiche de l'habitant) : le SUIVRE (a 3 blocs, il court s'il est a plus de 8) ou ATTENDRE a sa
     * place ; une demi-journee au plus, ou jusqu'a « Reprends ta journee ». Pendant l'ordre, il ne travaille ni ne se promene.
     */
    static final class Orders extends Goal {
        private final HabitantEntity h;
        private long repath;

        Orders(HabitantEntity h) {
            this.h = h;
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            return !h.level().isClientSide && !h.data().leaving && !fr.pioneers.society.habitant.HabitantOrders.current(h).isEmpty();
        }

        @Override
        public void start() {
            Seats.stand(h);
            if (h.isSleeping()) {
                h.stopSleeping();
            }
            repath = 0;
            h.data().state = fr.pioneers.society.habitant.HabitantOrders.FOLLOW.equals(h.data().order) ? HabitantState.FOLLOWING : HabitantState.WAITING;
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        @Override
        public void tick() {
            ServerLevel sl = server(h);
            if (sl == null) {
                return;
            }
            long now = sl.getGameTime();
            if (fr.pioneers.society.habitant.HabitantOrders.FOLLOW.equals(h.data().order)) {
                Player p = h.data().orderPlayer == null ? null : sl.getPlayerByUUID(h.data().orderPlayer);
                if (p == null) {
                    h.getNavigation().stop();
                    return;
                }
                h.getLookControl().setLookAt(p, 30F, 30F);
                double d = h.distanceToSqr(p);
                if (d > 9 && now >= repath) {
                    repath = now + 10;
                    h.getNavigation().moveTo(p, d > 64 ? RUN : WALK);
                } else if (d <= 9) {
                    h.getNavigation().stop();
                }
                return;
            }
            BlockPos at = h.data().stayPos;
            if (at != null && h.distanceToSqr(Vec3.atBottomCenterOf(at)) > 2.25 && now >= repath) {
                repath = now + 40;
                walkTo(h, at, WALK);
            }
        }

        @Override
        public boolean canContinueToUse() {
            return h.isAlive() && !h.data().leaving && !fr.pioneers.society.habitant.HabitantOrders.current(h).isEmpty();
        }

        @Override
        public void stop() {
            h.getNavigation().stop();
            h.data().state = HabitantState.IDLE;
        }
    }

    /**
     * 1.1.0 (lot 15) : RASSEMBLEMENT a l'hotel de ville : le bouton « Rassembler » de l'HDV (une minute), ou la cloche du village quand l'HDV
     * le permet (30 s). Les habitants s'y retrouvent et regardent l'hotel de ville ; les Gardes aussi.
     */
    static final class Gather extends Goal {
        private final HabitantEntity h;
        private long next, repath;
        @Nullable
        private BlockPos hall;

        Gather(HabitantEntity h) {
            this.h = h;
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        private boolean called(ServerLevel sl) {
            var v = village(sl, h);
            if (v == null || v.hall == null || v.dim != sl.dimension()) {
                return false;
            }
            hall = v.hall;
            if (v.gatherUntil > sl.getGameTime()) {
                return true;
            }
            Optional<Long> bell = h.getBrain().getMemory(MemoryModuleType.HEARD_BELL_TIME);
            return v.settings.bellGather && bell.isPresent() && sl.getGameTime() - bell.get() < 600;
        }

        @Override
        public boolean canUse() {
            ServerLevel sl = server(h);
            if (sl == null || h.isBaby() || h.data().leaving || sl.getGameTime() < next) {
                return false;
            }
            next = sl.getGameTime() + 20;
            return called(sl);
        }

        @Override
        public void start() {
            Seats.stand(h);
            if (h.isSleeping()) {
                h.stopSleeping();
            }
            repath = 0;
            h.data().state = HabitantState.GATHERING;
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        @Override
        public void tick() {
            ServerLevel sl = server(h);
            if (sl == null || hall == null) {
                return;
            }
            long now = sl.getGameTime();
            h.getLookControl().setLookAt(hall.getX() + 0.5, hall.getY() + 1.5, hall.getZ() + 0.5);
            if (h.distanceToSqr(Vec3.atBottomCenterOf(hall)) > 36 && now >= repath) {
                repath = now + 40;
                walkTo(h, hall, WALK);
            }
        }

        @Override
        public boolean canContinueToUse() {
            ServerLevel sl = server(h);
            return sl != null && h.isAlive() && called(sl);
        }

        @Override
        public void stop() {
            h.getNavigation().stop();
            h.data().state = HabitantState.IDLE;
        }
    }
}
