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

    /** Jour de jeu de naissance (age : enfant, adulte, ancien) ; -1 = pas encore initialise. */
    public long bornDay = -1;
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
        return t;
    }

    public void load(CompoundTag t) {
        bornDay = t.contains("born") ? t.getLong("born") : -1;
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
