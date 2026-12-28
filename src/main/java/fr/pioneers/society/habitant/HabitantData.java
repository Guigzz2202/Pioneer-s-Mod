package fr.pioneers.society.habitant;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;

/**
 * 1.1.0 (lot 1) : ce que l'Habitant porte en plus du villageois (NBT de l'entite, cle {@code pioneers_habitant}) : naissance, traits,
 * famille, besoins, etat affiche. Donnee pure : les regles sont dans {@link HabitantNeeds} et {@link HabitantSchedule}.
 */
public final class HabitantData {

    /**
     * Jour de jeu de naissance (age : enfant, adulte, ancien) ; {@link #UNBORN} = pas encore initialise. 1.1.0 (lot 16) : une naissance peut
     * etre negative (un converti a 0 a 80 jours de vie dans un monde jeune) : avant, -1 servait de marque et tout jour negatif refaisait la
     * premiere vie A CHAQUE TICK (traits retires, naissance recalculee), pendant les 80 premiers jours d'un monde.
     */
    public static final long UNBORN = Long.MIN_VALUE;
    public long bornDay = UNBORN;
    public final List<Trait> traits = new ArrayList<>();
    @Nullable
    public UUID spouse;
    public final List<UUID> parents = new ArrayList<>(), children = new ArrayList<>();
    /** Besoins de 0 a 100, dans l'ordre de {@link HabitantNeeds.Need}. */
    public final int[] needs = {70, 70, 70, 70, 70};
    /** Dernier jour ou il s'est couche, dernier jour ou il a ete blesse. */
    public long sleptDay = -1, hurtDay = -100;
    /** 1.1.0 (lot 6) : dernier jour ou il a mange a la Cuisine du village. */
    public long ateDay = -100;
    /** 1.1.0 (lot 2) : village de joueur (son fondateur), ou null (village sauvage, sans village). */
    @Nullable
    public UUID village;
    /** 1.1.0 (lot 3) : bloc metier auquel il est affecte (position) et son metier ({@code JobKind}), ou null (sans emploi). */
    @Nullable
    public net.minecraft.core.BlockPos job;
    @Nullable
    public String jobKind;
    /** 1.1.0 (lot 3) : raison d'arret de son activite (cle de langue {@code job.pioneers.status.<id>}), vide sinon. */
    public String jobStatus = "";
    /** Ce qu'il fait, pour la fiche (et les bulles, lot 9). */
    public HabitantState state = HabitantState.IDLE;
    /**
     * 1.1.0 (lot 14) : jours de suite finis malheureux (humeur 2 ou moins, releve du soir, {@code lowChecked} = dernier jour releve) ; au
     * troisieme il quitte le village ({@code leaving}).
     */
    public int lowDays;
    public long lowChecked = -1;
    public boolean leaving;
    /** 1.1.0 (lot 14) : deuil (humeur -2) jusqu'a ce jour inclus ; jour de fete (humeur +1). */
    public long mournUntil = -1, festDay = -1;
    /** 1.1.0 (lot 14) : confort (besoin) releve dans sa Maison. */
    public int comfort = HabitantNeeds.NEUTRAL;
    /**
     * 1.1.0 (lot 15) : ORDRE du joueur : {@code follow} (le suivre), {@code stay} (attendre a {@code stayPos}) ou vide ; jusqu'a
     * {@code orderUntil} (heure de jeu) ; {@code orderPlayer} : qui l'a donne. Jour du dernier cadeau recu (humeur +1).
     */
    public String order = "";
    @Nullable
    public UUID orderPlayer;
    public long orderUntil, giftDay = -1;
    @Nullable
    public net.minecraft.core.BlockPos stayPos;
    /** 1.1.0 (lot 15) : Garde de nuit (reglage de son Poste, relu avec les besoins) : il travaille la nuit et dort le jour. Non sauve. */
    public boolean nightWatch;
    /** 1.1.0 (lot 19) : hors de tout village : la ou il s'est arrete ({@code HabitantPlaces.camp}). */
    @Nullable
    public net.minecraft.core.BlockPos camp;

    public CompoundTag save() {
        CompoundTag t = new CompoundTag();
        t.putLong("born", bornDay);
        ListTag tr = new ListTag();
        for (Trait x : traits) {
            CompoundTag c = new CompoundTag();
            c.putString("id", x.id());
            tr.add(c);
        }
        t.put("traits", tr);
        if (spouse != null) {
            t.putUUID("spouse", spouse);
        }
        t.put("parents", uuids(parents));
        t.put("children", uuids(children));
        t.putIntArray("needs", needs);
        t.putLong("slept", sleptDay);
        t.putLong("hurt", hurtDay);
        t.putLong("ate", ateDay);
        if (village != null) {
            t.putUUID("village", village);
        }
        if (job != null && jobKind != null) {
            t.put("job", NbtUtils.writeBlockPos(job));
            t.putString("jobKind", jobKind);
        }
        if (camp != null) {
            t.put("camp", NbtUtils.writeBlockPos(camp));
        }
        t.putInt("lowDays", lowDays);
        t.putLong("lowChecked", lowChecked);
        if (leaving) {
            t.putBoolean("leaving", true);
        }
        t.putLong("mourn", mournUntil);
        t.putLong("fest", festDay);
        if (!order.isEmpty()) {
            t.putString("order", order);
            t.putLong("orderUntil", orderUntil);
            if (orderPlayer != null) {
                t.putUUID("orderPlayer", orderPlayer);
            }
            if (stayPos != null) {
                t.put("stay", NbtUtils.writeBlockPos(stayPos));
            }
        }
        t.putLong("gift", giftDay);
        return t;
    }

    public void load(CompoundTag t) {
        bornDay = t.contains("born") ? t.getLong("born") : UNBORN;
        //sauvegardes d'avant le lot 16 : -1 etait la marque « pas encore nee »
        if (bornDay == -1) {
            bornDay = UNBORN;
        }
        traits.clear();
        for (Tag x : t.getList("traits", Tag.TAG_COMPOUND)) {
            Trait tr = Trait.byId(((CompoundTag) x).getString("id"));
            if (tr != null && !traits.contains(tr)) {
                traits.add(tr);
            }
        }
        spouse = t.hasUUID("spouse") ? t.getUUID("spouse") : null;
        read(t.getList("parents", Tag.TAG_INT_ARRAY), parents);
        read(t.getList("children", Tag.TAG_INT_ARRAY), children);
        int[] n = t.getIntArray("needs");
        for (int i = 0; i < needs.length && i < n.length; i++) {
            needs[i] = Math.max(0, Math.min(100, n[i]));
        }
        sleptDay = t.contains("slept") ? t.getLong("slept") : -1;
        hurtDay = t.contains("hurt") ? t.getLong("hurt") : -100;
        ateDay = t.contains("ate") ? t.getLong("ate") : -100;
        village = t.hasUUID("village") ? t.getUUID("village") : null;
        job = t.contains("job") ? NbtUtils.readBlockPos(t.getCompound("job")) : null;
        jobKind = job != null ? t.getString("jobKind") : null;
        lowDays = t.getInt("lowDays");
        lowChecked = t.contains("lowChecked") ? t.getLong("lowChecked") : -1;
        leaving = t.getBoolean("leaving");
        mournUntil = t.contains("mourn") ? t.getLong("mourn") : -1;
        festDay = t.contains("fest") ? t.getLong("fest") : -1;
        camp = t.contains("camp") ? NbtUtils.readBlockPos(t.getCompound("camp")) : null;
        order = t.getString("order");
        orderUntil = t.getLong("orderUntil");
        orderPlayer = t.hasUUID("orderPlayer") ? t.getUUID("orderPlayer") : null;
        stayPos = t.contains("stay") ? NbtUtils.readBlockPos(t.getCompound("stay")) : null;
        giftDay = t.contains("gift") ? t.getLong("gift") : -1;
    }

    public boolean has(Trait t) {
        return traits.contains(t);
    }

    private static ListTag uuids(List<UUID> list) {
        ListTag l = new ListTag();
        for (UUID u : list) {
            l.add(NbtUtils.createUUID(u));
        }
        return l;
    }

    private static void read(ListTag from, List<UUID> into) {
        into.clear();
        for (Tag x : from) {
            into.add(NbtUtils.loadUUID(x));
        }
    }

    /** Traits legers (deux par habitant, tires de son identifiant). Les effets arrivent avec les lots qui les concernent. */
    public enum Trait {
        /** Se leve et part au travail une heure plus tot. */
        EARLY_BIRD,
        /** Porte plus (lot 5 : Coursier). */
        STURDY,
        /** Mange plus (lot 6 : repas). */
        GLUTTON,
        /** Fuit les monstres de plus loin. */
        FEARFUL,
        /** Use moins ses outils (lot 3). */
        CAREFUL,
        /** Commere plus souvent le soir. */
        CHATTY,
        /** Reste pres de chez lui pendant son temps libre. */
        HOMEBODY,
        /** Se promene plus loin. */
        CURIOUS;

        public String id() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }

        @Nullable
        public static Trait byId(String id) {
            for (Trait t : values()) {
                if (t.id().equals(id)) {
                    return t;
                }
            }
            return null;
        }

        /** Deux traits distincts tires de l'identifiant (stables d'un chargement a l'autre). */
        public static List<Trait> roll(UUID id) {
            Trait[] all = values();
            long h = id.getMostSignificantBits() ^ id.getLeastSignificantBits();
            int a = (int) Math.floorMod(h, all.length);
            int b = (int) Math.floorMod(h >>> 17, all.length - 1);
            if (b >= a) {
                b++;
            }
            return List.of(all[a], all[b]);
        }
    }
}
