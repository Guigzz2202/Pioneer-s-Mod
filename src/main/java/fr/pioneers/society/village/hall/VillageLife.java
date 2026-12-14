package fr.pioneers.society.village.hall;

import fr.pioneers.Pioneers;
import fr.pioneers.core.profile.RpActions;
import fr.pioneers.core.profile.RpNet;
import fr.pioneers.society.habitant.HabitantEntity;
import fr.pioneers.society.habitant.HabitantSchedule;
import fr.pioneers.society.habitant.HabitantTypes;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 1.1.0 (lot 8) : la vie des villages de joueur : RECRUTEMENT d'un habitant d'un village sauvage (confiance 3 au moins, place libre ;
 * un Marchand garde son catalogue, H8) et VOYAGEURS (un tous les 3 jours a l'hotel de ville si l'HDV les accueille, dans la limite de la
 * population, H11). Les naissances suivent le reglage de l'HDV ({@code HabitantGoals.Leisure}).
 */
@Mod.EventBusSubscriber(modid = Pioneers.MODID)
public final class VillageLife {

    public static final int RECRUIT_TRUST = 3;
    public static final long TRAVELER_DAYS = 3;
    private static long next;

    private VillageLife() {
    }

    public static void init() {
        RpNet.onServer(RpActions.VILLAGER_RECRUIT, VillageLife::recruit);
    }

    /** Ce joueur peut-il recruter cet habitant (village sauvage, adulte, confiance, place au village du joueur) ? */
    public static boolean eligible(ServerLevel level, ServerPlayer player, HabitantEntity h, int trust) {
        if (h.isBaby() || h.data().village != null || trust < RECRUIT_TRUST) {
            return false;
        }
        PlayerVillages.Village v = PlayerVillages.get(level.getServer()).of(player.getUUID());
        return v != null && v.hall != null && v.dim == level.dimension() && v.habitants.size() < VillageRules.MAX_HABITANTS;
    }

    static void recruit(ServerPlayer player, net.minecraft.nbt.CompoundTag t) {
        ServerLevel level = player.serverLevel();
        Entity e = level.getEntity(t.getInt("entity"));
        if (!(e instanceof HabitantEntity h) || !h.isAlive() || player.distanceToSqr(h) > 64) {
            return;
        }
        int trust = fr.pioneers.society.village.Dialogue.trust(fr.pioneers.society.village.Villagers.affinity(level, h, player.getUUID()));
        if (!eligible(level, player, h, trust)) {
            player.displayClientMessage(Component.translatable("hall.pioneers.msg.recruit_refused"), true);
            return;
        }
        PlayerVillages data = PlayerVillages.get(level.getServer());
        PlayerVillages.Village v = data.of(player.getUUID());
        join(level, h, v);
        v.log(HabitantSchedule.day(level.getDayTime()), "hall.pioneers.log.recruited", h.getName().getString());
        data.setDirty();
        player.displayClientMessage(Component.translatable("hall.pioneers.msg.recruited", h.getName(), v.displayName()), false);
        player.closeContainer();
    }

    /** L'habitant quitte son village sauvage pour celui-ci : il oublie maison et poste, et va a l'hotel de ville. */
    static void join(ServerLevel level, HabitantEntity h, PlayerVillages.Village v) {
        h.getBrain().eraseMemory(MemoryModuleType.HOME);
        h.getBrain().eraseMemory(MemoryModuleType.JOB_SITE);
        h.getBrain().eraseMemory(MemoryModuleType.POTENTIAL_JOB_SITE);
        h.getBrain().eraseMemory(MemoryModuleType.MEETING_POINT);
        h.data().village = v.founder;
        BlockPos at = near(level, v.hall);
        if (at != null) {
            h.teleportTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        }
        h.syncRole();
    }

    /** Une case libre (pieds et tete dans l'air, sol plein) a cote de l'hotel de ville. */
    @Nullable
    static BlockPos near(ServerLevel level, BlockPos hall) {
        for (int r = 1; r <= 3; r++) {
            for (Direction d : Direction.Plane.HORIZONTAL) {
                for (int dy = 1; dy >= -1; dy--) {
                    BlockPos p = hall.relative(d, r).above(dy);
                    if (level.getBlockState(p).isAir() && level.getBlockState(p.above()).isAir()
                        && level.getBlockState(p.below()).isFaceSturdy(level, p.below(), Direction.UP)) {
                        return p;
                    }
                }
            }
        }
        return null;
    }

    /** Voyageurs : une fois par minute au plus, chaque village charge qui les accueille en recoit un tous les 3 jours. */
    @SubscribeEvent
    public static void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.getServer() == null) {
            return;
        }
        ServerLevel ow = event.getServer().overworld();
        long now = ow.getGameTime();
        if (now < next) {
            return;
        }
        next = now + 1200;
        if (!fr.pioneers.society.habitant.VillagerConversion.auto(event.getServer())) {
            return;
        }
        PlayerVillages data = PlayerVillages.get(event.getServer());
        for (PlayerVillages.Village v : data.all()) {
            if (v.hall == null || !v.settings.travelers || v.habitants.size() >= VillageRules.MAX_HABITANTS) {
                continue;
            }
            ServerLevel level = event.getServer().getLevel(v.dim);
            if (level == null || !level.isLoaded(v.hall)) {
                continue;
            }
            long day = HabitantSchedule.day(level.getDayTime());
            if (v.lastTraveler == 0) {
                v.lastTraveler = day;
                data.setDirty();
                continue;
            }
            if (day - v.lastTraveler < TRAVELER_DAYS) {
                continue;
            }
            arrive(level, data, v, day);
        }
    }

    /** Un voyageur arrive a l'hotel de ville et s'installe au village. */
    public static void arrive(ServerLevel level, PlayerVillages data, PlayerVillages.Village v, long day) {
        BlockPos at = near(level, v.hall);
        if (at == null) {
            return;
        }
        HabitantEntity h = HabitantTypes.HABITANT.get().create(level);
        if (h == null) {
            return;
        }
        h.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, level.random.nextFloat() * 360, 0);
        h.finalizeSpawn(level, level.getCurrentDifficultyAt(at), MobSpawnType.EVENT, null, null);
        h.data().village = v.founder;
        level.addFreshEntity(h);
        v.lastTraveler = day;
        v.log(day, "hall.pioneers.log.traveler", h.getName().getString());
        data.setDirty();
    }
}
