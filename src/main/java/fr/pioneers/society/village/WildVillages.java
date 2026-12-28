package fr.pioneers.society.village;

import fr.pioneers.core.profile.PioneerApi;
import fr.pioneers.society.habitant.HabitantData;
import fr.pioneers.society.habitant.HabitantEntity;
import fr.pioneers.society.habitant.HabitantRole;
import fr.pioneers.society.habitant.HabitantTypes;
import fr.pioneers.society.reputation.PeopleApi;
import fr.pioneers.society.reputation.ReputationApi;
import fr.pioneers.society.village.hall.PlayerVillages;
import fr.pioneers.society.village.hall.VillageRules;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.VillagerProfession;

/**
 * 1.1.0 (lot 17) : les VILLAGES SAUVAGES (villages de PNJ ; un habitant y est sauvage tant qu'il n'est pas dans un village de joueur).
 * <ul>
 *   <li>REPRESENTANT : le plus age de leurs habitants adultes charges (naissance la plus ancienne, puis UUID). Il parle au nom du village :
 *   sa fiche ouvre le Tableau des besoins (reputation, annonces, rachat des fautes, ouvriers des ruines) et le RECRUTEMENT ;</li>
 *   <li>RECRUTEMENT (chez le Representant seulement) : un habitant adulte qui apprecie le joueur (confiance 3), s'il reste une place dans le
 *   village du joueur ; le village perd {@link #RECRUIT_COST} d'affinite envers le joueur, sauf au palier Allie de son peuple ;</li>
 *   <li>ECHANGES : seuls les Marchands echangent ; les offres des metiers primaires du village (Fermier, Pecheur, Carrier) passent chez eux
 *   ({@code VillagerTrade}) ; un village sans Marchand en recoit un ({@link #guarantee}) ;</li>
 *   <li>COEUR : un habitant sauvage qui se trouve a moins de {@link #CORE} blocs du centre de son village ne rejoint pas de lui-meme un village
 *   de joueur pose par-dessus (il se recrute) ; les habitants d'un village fonde au Tableau rejoignent le village (HDV) de leur fondateur.</li>
 * </ul>
 * Rien ne se passe dans un village non charge.
 */
public final class WildVillages {

    /** Portee du Representant (fiche, Tableau, recrutement). */
    public static final double REACH = 8;
    /** Coeur d'un village sauvage (blocs autour de son centre). */
    public static final double CORE = 48;
    /** Jours entre deux Marchands envoyes a un village qui n'en a pas. */
    public static final long MERCHANT_DAYS = 3;
    /** Affinite perdue dans le village a chaque recrutement (sauf au palier Allie du peuple). */
    public static final int RECRUIT_COST = 5;
    /** Confiance qu'il faut a un habitant pour suivre le joueur. */
    public static final int RECRUIT_TRUST = 3;
    /** Metiers vanilla des roles primaires : leurs offres passent par les Marchands. */
    static final List<String> PRIMARY = List.of("minecraft:farmer", "minecraft:shepherd", "minecraft:butcher", "minecraft:fisherman", "minecraft:mason");

    /** Prochain controle du Marchand de chaque village (heure du monde ; non sauve). */
    private static final Map<Long, Long> NEXT_CHECK = new HashMap<>();

    private WildVillages() {
    }

    // ------------------------------------------------------------------ habitants et Representant

    /** Village sauvage d'un villageois (null : dans un village de joueur, ou d'aucun village). */
    @Nullable
    public static VillageData.Village of(ServerLevel level, Villager v) {
        if (v instanceof HabitantEntity h && h.data().village != null) {
            return null;
        }
        return Villagers.village(level, v);
    }

    /** Habitants charges et vivants d'un village sauvage (hors village de joueur), dans l'ordre du registre. */
    public static List<HabitantEntity> habitants(ServerLevel level, VillageData.Village v) {
        List<HabitantEntity> out = new ArrayList<>();
        for (UUID id : v.register.keySet()) {
            if (level.getEntity(id) instanceof HabitantEntity h && h.isAlive() && h.data().village == null) {
                out.add(h);
            }
        }
        return out;
    }

    /** Le Representant : l'adulte charge le plus age (naissance la plus ancienne, puis UUID) ; null si aucun adulte n'est charge. */
    @Nullable
    public static HabitantEntity representative(ServerLevel level, VillageData.Village v) {
        HabitantEntity best = null;
        for (HabitantEntity h : habitants(level, v)) {
            if (h.isBaby()) {
                continue;
            }
            if (best == null || older(h, best)) {
                best = h;
            }
        }
        return best;
    }

    /** {@code a} est-il plus age que {@code b} ? (une naissance inconnue passe apres toutes les autres) */
    static boolean older(HabitantEntity a, HabitantEntity b) {
        long da = a.data().bornDay, db = b.data().bornDay;
        boolean ua = da == HabitantData.UNBORN, ub = db == HabitantData.UNBORN;
        if (ua != ub) {
            return ub;
        }
        if (da != db) {
            return da < db;
        }
        return a.getUUID().compareTo(b.getUUID()) < 0;
    }

    public static boolean isRepresentative(ServerLevel level, Villager v) {
        VillageData.Village village = of(level, v);
        return village != null && representative(level, village) == v;
    }

    /**
     * Le village au nom duquel parle le Representant {@code entityId}, si le joueur est a portee de lui (null sinon : entite absente, morte,
     * trop loin ou qui n'est plus le Representant).
     */
    @Nullable
    public static VillageData.Village spokesman(ServerLevel level, ServerPlayer player, int entityId) {
        Entity e = level.getEntity(entityId);
        if (!(e instanceof HabitantEntity h) || !h.isAlive() || player.distanceToSqr(h) > REACH * REACH) {
            return null;
        }
        VillageData.Village v = of(level, h);
        return v != null && representative(level, v) == h ? v : null;
    }

    /** Le joueur est-il Allie du peuple de ce village ? (recrutement sans perte d'affinite) */
    public static boolean allied(ServerPlayer player, VillageData.Village v) {
        return "ally".equals(ReputationApi.tier(player, v.people).id());
    }

    // ------------------------------------------------------------------ village de joueur pose sur un village sauvage

    /**
     * Cet habitant sans village peut-il rejoindre de lui-meme le village de joueur {@code here} ou il se trouve ? Oui hors de tout village
     * sauvage, hors du coeur de son village, ou si son village a ete fonde au Tableau par le fondateur de {@code here} ; non au coeur d'un
     * village sauvage (il se recrute chez le Representant).
     */
    public static boolean mayJoin(ServerLevel level, HabitantEntity h, PlayerVillages.Village here) {
        VillageData.Village wild = Villagers.village(level, h);
        if (wild == null) {
            return true;
        }
        if (wild.owner != null && wild.owner.equals(here.founder)) {
            return true;
        }
        //un enfant ne dans ce village (un de ses parents y vit) le rejoint, meme pres d'un village sauvage
        for (UUID parent : h.data().parents) {
            if (here.habitants.containsKey(parent)) {
                return true;
            }
        }
        return h.blockPosition().distSqr(wild.center) > CORE * CORE;
    }

    // ------------------------------------------------------------------ recrutement

    /** Raison qui empeche tout recrutement pour ce joueur (cle courte ; vide : il peut recruter). */
    public static String recruitBlock(ServerLevel level, ServerPlayer player) {
        PlayerVillages.Village mine = PlayerVillages.get(level.getServer()).of(player.getUUID());
        if (mine == null || mine.hall == null) {
            return "no_village";
        }
        if (mine.dim != level.dimension()) {
            return "other_dim";
        }
        return mine.habitants.size() >= VillageRules.MAX_HABITANTS ? "full" : "";
    }

    /** Section « Recrutement » de la vue du Representant : raison de blocage, cout, et les adultes du village avec leur confiance. */
    public static CompoundTag recruitView(ServerLevel level, ServerPlayer player, VillageData.Village v) {
        CompoundTag r = new CompoundTag();
        r.putString("block", recruitBlock(level, player));
        r.putInt("cost", allied(player, v) ? 0 : RECRUIT_COST);
        List<CompoundTag> rows = new ArrayList<>();
        HabitantEntity speaker = representative(level, v);
        for (HabitantEntity h : habitants(level, v)) {
            //le Representant reste : il parle au nom du village
            if (h.isBaby() || h == speaker) {
                continue;
            }
            CompoundTag c = new CompoundTag();
            c.putInt("id", h.getId());
            c.putString("name", Component.Serializer.toJson(h.getName()));
            c.putString("role", h.role().id());
            int trust = Dialogue.trust(Villagers.affinity(level, h, player.getUUID()));
            c.putInt("trust", trust);
            rows.add(c);
        }
        //d'abord ceux qui suivraient le joueur, puis par confiance
        rows.sort((a, b) -> a.getInt("trust") != b.getInt("trust") ? Integer.compare(b.getInt("trust"), a.getInt("trust"))
                            : a.getString("name").compareTo(b.getString("name")));
        ListTag list = new ListTag();
        rows.forEach(list::add);
        r.put("list", list);
        return r;
    }

    // ------------------------------------------------------------------ Marchands

    /** Role de Marchand (metier vanilla d'echange, ou metier d'un autre mod). */
    public static boolean merchant(Villager v) {
        return HabitantRole.of(v.getVillagerData().getProfession()) == HabitantRole.MERCHANT;
    }

    /** Metiers vanilla primaires presents (habitants charges) dans ce village, tries : leurs offres passent par les Marchands. */
    public static List<String> primaries(ServerLevel level, VillageData.Village v) {
        TreeSet<String> out = new TreeSet<>();
        for (HabitantEntity h : habitants(level, v)) {
            String p = Villagers.profession(h);
            if (PRIMARY.contains(p)) {
                out.add(p);
            }
        }
        return new ArrayList<>(out);
    }

    /** Metier donne au Marchand d'un village qui n'en a pas : Bibliothecaire chez un peuple lettre, Cartographe ailleurs. */
    static VillagerProfession merchantProfession(ServerLevel level, VillageData.Village v) {
        VillageCatalog.Doctrine d = VillageCatalog.doctrine(PeopleApi.doctrine(level.getServer(), v.people));
        return d != null && "lettered".equals(d.id()) ? VillagerProfession.LIBRARIAN : VillagerProfession.CARTOGRAPHER;
    }

    /** Visite d'un village par un joueur (toutes les 5 s) : le Marchand garanti, une fois par minute au plus. */
    static void visit(ServerLevel level, VillageData.Village v) {
        long now = level.getGameTime();
        Long next = NEXT_CHECK.get(v.id);
        if (next != null && now < next) {
            return;
        }
        NEXT_CHECK.put(v.id, now + 1200);
        if (fr.pioneers.society.habitant.VillagerConversion.auto(level.getServer())) {
            guarantee(level, v, PioneerApi.day(level));
        }
    }

    /**
     * Un village sans Marchand en recoit un : un desoeuvre adulte du village prend le metier ; sinon un Marchand arrive pres du centre du
     * village (un tous les {@link #MERCHANT_DAYS} jours au plus). Rien si aucun habitant du village n'est charge. Rend le Marchand nomme, ou null.
     */
    @Nullable
    public static HabitantEntity guarantee(ServerLevel level, VillageData.Village v, long day) {
        List<HabitantEntity> hs = habitants(level, v);
        if (hs.isEmpty()) {
            return null;
        }
        HabitantEntity idle = null;
        for (HabitantEntity h : hs) {
            if (!h.isBaby() && merchant(h)) {
                return null;
            }
            if (idle == null && !h.isBaby() && h.getVillagerData().getProfession() == VillagerProfession.NONE) {
                idle = h;
            }
        }
        if (idle != null) {
            idle.setVillagerData(idle.getVillagerData().setProfession(merchantProfession(level, v)).setLevel(1));
            idle.syncRole();
            return idle;
        }
        if (v.merchantDay >= 0 && day - v.merchantDay < MERCHANT_DAYS) {
            return null;
        }
        BlockPos at = free(level, v.center);
        HabitantEntity h = at == null ? null : HabitantTypes.HABITANT.get().create(level);
        if (h == null) {
            return null;
        }
        h.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, level.random.nextFloat() * 360, 0);
        h.finalizeSpawn(level, level.getCurrentDifficultyAt(at), MobSpawnType.EVENT, null, null);
        h.setVillagerData(h.getVillagerData().setProfession(merchantProfession(level, v)).setLevel(1));
        level.addFreshEntity(h);
        Villagers.identify(level, h);
        VillagerLore lore = VillagerLore.get(h);
        if (lore.village != v.id) {
            //le centre d'un village fonde au Tableau peut etre plus pres d'un autre village : il est bien de celui-ci
            VillageData.Village other = lore.village == 0 ? null : VillageData.get(level).village(lore.village);
            if (other != null) {
                other.register.remove(h.getUUID());
            }
            lore.village = v.id;
            lore.people = v.people;
            v.register.computeIfAbsent(h.getUUID(), k -> new java.util.LinkedHashMap<>());
        }
        h.syncRole();
        v.merchantDay = day;
        VillageData.get(level).changed();
        return h;
    }

    /** Une case libre (pieds et tete dans l'air, sol plein) a 1..6 blocs de {@code c}, du plus pres au plus loin. */
    @Nullable
    static BlockPos free(ServerLevel level, BlockPos c) {
        for (int r = 1; r <= 6; r++) {
            for (Direction d : Direction.Plane.HORIZONTAL) {
                for (int dy = 2; dy >= -2; dy--) {
                    BlockPos p = c.relative(d, r).above(dy);
                    if (level.isLoaded(p) && level.getBlockState(p).isAir() && level.getBlockState(p.above()).isAir()
                        && level.getBlockState(p.below()).isFaceSturdy(level, p.below(), Direction.UP)) {
                        return p;
                    }
                }
            }
        }
        return null;
    }
}
