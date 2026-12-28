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
 * un Marchand garde son catalogue, H8 ; lot 17 : chez le Representant du village seulement) et VOYAGEURS (un tous les 3 jours a l'hotel de ville si l'HDV les accueille, dans la limite de la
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
        return fr.pioneers.society.village.WildVillages.recruitBlock(level, player).isEmpty();
    }

    /**
     * 1.1.0 (lot 17) : recrutement CHEZ LE REPRESENTANT seulement ({@code rep} : son entite, a portee du joueur) d'un habitant adulte de son
     * village qui apprecie le joueur ; le village perd {@code WildVillages.RECRUIT_COST} d'affinite envers lui, sauf au palier Allie du peuple.
     * La reponse est la vue du Representant (liste a jour, message).
     */
    public static void recruit(ServerPlayer player, net.minecraft.nbt.CompoundTag t) {
        ServerLevel level = player.serverLevel();
        fr.pioneers.society.village.VillageData.Village wild = fr.pioneers.society.village.WildVillages.spokesman(level, player, t.getInt("rep"));
        Entity e = level.getEntity(t.getInt("entity"));
        if (wild == null || !(e instanceof HabitantEntity h) || !h.isAlive() || fr.pioneers.society.village.WildVillages.of(level, h) != wild
            || fr.pioneers.society.village.WildVillages.representative(level, wild) == h) {
            player.displayClientMessage(Component.translatable("village.pioneers.rep.gone"), true);
            return;
        }
        int trust = fr.pioneers.society.village.Dialogue.trust(fr.pioneers.society.village.Villagers.affinity(level, h, player.getUUID()));
        Component msg;
        if (!eligible(level, player, h, trust)) {
            msg = Component.translatable("hall.pioneers.msg.recruit_refused");
        } else {
            PlayerVillages data = PlayerVillages.get(level.getServer());
            PlayerVillages.Village v = data.of(player.getUUID());
            join(level, h, v);
            v.log(HabitantSchedule.day(level.getDayTime()), "hall.pioneers.log.recruited", h.getName().getString());
            fr.pioneers.society.village.map.VillageNotices.notify(level.getServer(), v, fr.pioneers.society.village.map.VillageNotices.Kind.ARRIVAL,
                  net.minecraft.network.chat.Component.translatable("village.pioneers.notice.recruit", h.getName()));
            data.setDirty();
            //le village sauvage n'aime pas voir partir les siens (sauf chez un Allie de son peuple)
            if (!fr.pioneers.society.village.WildVillages.allied(player, wild)) {
                fr.pioneers.society.village.Villagers.changeVillage(level, wild, player, -fr.pioneers.society.village.WildVillages.RECRUIT_COST, "recruit");
            }
            msg = Component.translatable("hall.pioneers.msg.recruited", h.getName(), v.displayName());
        }
        net.minecraft.nbt.CompoundTag again = new net.minecraft.nbt.CompoundTag();
        again.putInt("rep", t.getInt("rep"));
        fr.pioneers.society.village.Villages.boardRequest(player, again, msg);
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
        shortages(event.getServer(), data);
        festivals(event.getServer(), data);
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

    /** 1.1.0 (lot 14) : jour de la derniere fete annoncee de chaque village. */
    private static final java.util.Map<java.util.UUID, Long> FESTIVAL_DAY = new java.util.HashMap<>();

    /**
     * 1.1.0 (lot 14) : le premier jour de chaque saison est jour de FETE (reglage de l'HDV) : a la fin du travail, l'annonce part aux
     * gestionnaires et le journal de l'HDV la note ; les habitants se retrouvent a l'hotel de ville ({@code HabitantGoals.Leisure}).
     */
    static void festivals(net.minecraft.server.MinecraftServer server, PlayerVillages data) {
        for (PlayerVillages.Village v : data.all()) {
            ServerLevel level = server.getLevel(v.dim);
            if (level == null || v.hall == null || !v.settings.festivals || !level.isLoaded(v.hall) || v.habitants.isEmpty()) {
                continue;
            }
            fr.pioneers.world.season.Seasons.Season season = festival(level);
            long day = HabitantSchedule.day(level.getDayTime());
            if (season == null || Long.valueOf(day).equals(FESTIVAL_DAY.get(v.founder)) || HabitantSchedule.hour(level.getDayTime()) < v.settings.workEnd) {
                continue;
            }
            FESTIVAL_DAY.put(v.founder, day);
            Component name = Component.translatable("village.pioneers.festival." + season.id());
            v.log(day, "hall.pioneers.log.festival_" + season.id(), "");
            data.setDirty();
            fr.pioneers.society.village.map.VillageNotices.notify(server, v, fr.pioneers.society.village.map.VillageNotices.Kind.FESTIVAL,
                  Component.translatable("village.pioneers.notice.festival", name));
        }
    }

    /** 1.1.0 (lot 14) : saison dont c'est aujourd'hui la fete (premier jour), ou null (pas de saisons ici, autre jour). */
    @Nullable
    public static fr.pioneers.world.season.Seasons.Season festival(ServerLevel level) {
        fr.pioneers.world.season.Seasons.Date d = fr.pioneers.world.season.Seasons.now(level);
        return d != null && d.dayOfSeason() == 1 ? d.season() : null;
    }

    /** 1.1.0 (lot 11) : jour de la derniere annonce de penurie de chaque village (une par jour au plus). */
    private static final java.util.Map<java.util.UUID, Long> SHORTAGE_DAY = new java.util.HashMap<>();

    /** 1.1.0 (lot 11) : penurie de repas (moins d'un repas par habitant dans les Cuisines) : une annonce par jour. */
    static void shortages(net.minecraft.server.MinecraftServer server, PlayerVillages data) {
        for (PlayerVillages.Village v : data.all()) {
            ServerLevel level = server.getLevel(v.dim);
            if (level == null || v.hall == null || !level.isLoaded(v.hall) || v.habitants.isEmpty()) {
                continue;
            }
            long day = HabitantSchedule.day(level.getDayTime());
            if (Long.valueOf(day).equals(SHORTAGE_DAY.get(v.founder)) || HabitantSchedule.hour(level.getDayTime()) < 12) {
                continue;
            }
            int kitchens = fr.pioneers.society.village.map.VillageMapService.kitchens(level, v.founder);
            //sans Cuisine, le besoin Nourriture reste neutre : pas de penurie
            if (kitchens > 0 && fr.pioneers.society.village.map.VillageMapService.food(level, v.founder) < v.habitants.size()) {
                SHORTAGE_DAY.put(v.founder, day);
                fr.pioneers.society.village.map.VillageNotices.notify(server, v, fr.pioneers.society.village.map.VillageNotices.Kind.SHORTAGE,
                      net.minecraft.network.chat.Component.translatable("village.pioneers.notice.food"));
            }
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
        h.identity(level);
        v.lastTraveler = day;
        v.log(day, "hall.pioneers.log.traveler", h.getName().getString());
        data.setDirty();
        fr.pioneers.society.village.map.VillageNotices.notify(level.getServer(), v, fr.pioneers.society.village.map.VillageNotices.Kind.ARRIVAL,
              net.minecraft.network.chat.Component.translatable("village.pioneers.notice.traveler", h.getName()));
    }
}
