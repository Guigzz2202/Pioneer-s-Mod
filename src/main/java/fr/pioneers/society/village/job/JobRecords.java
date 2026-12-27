package fr.pioneers.society.village.job;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * 1.1.0 (lot 10) : la memoire d'un bloc metier pour son ecran : le JOURNAL (les 20 derniers faits dates : embauche, depart, niveau,
 * arret et reprise, outil casse, bilan du jour) et la PRODUCTION (objets produits aujourd'hui et les 7 jours d'avant, base de l'estimation
 * « par jour » et des statistiques du village). Rien n'est calcule a chaque tick : le jour change a la premiere production ou lecture.
 */
public final class JobRecords {

    public static final int LOG = 20, DAYS = 7, TOP = 8;

    /** Un fait : jour et heure du jeu, cle de langue {@code job.pioneers.log.<key>} et ses arguments (composants JSON). */
    public record Entry(long day, int hour, String key, List<String> args) {
    }

    private final Deque<Entry> log = new ArrayDeque<>();
    private final Map<Item, Integer> today = new LinkedHashMap<>();
    /** Jours passes, le plus recent d'abord (au plus {@link #DAYS}). */
    private final Deque<Map<Item, Integer>> history = new ArrayDeque<>();
    private long day = -1;
    /** Derniere cle d'arret notee (pas de doublon quand l'activite s'arrete et repart pour la meme raison). */
    private String lastStop = "";

    public static long dayOf(ServerLevel level) {
        return level.getDayTime() / 24000L;
    }

    public static int hourOf(ServerLevel level) {
        return (int) ((level.getDayTime() % 24000L + 6000L) % 24000L / 1000L);
    }

    public void add(ServerLevel level, String key, Component... args) {
        List<String> a = new ArrayList<>(args.length);
        for (Component c : args) {
            a.add(Component.Serializer.toJson(c));
        }
        log.addFirst(new Entry(dayOf(level), hourOf(level), key, a));
        while (log.size() > LOG) {
            log.removeLast();
        }
    }

    /** Arret pour une raison : note une fois (pas de nouvelle ligne si la raison est la meme qu'au dernier arret). */
    public boolean stop(ServerLevel level, String status) {
        if (status.equals(lastStop)) {
            return false;
        }
        lastStop = status;
        add(level, "stopped", Component.translatable("job.pioneers.status." + status));
        return true;
    }

    /** Reprise du travail apres un arret note. */
    public boolean resume(ServerLevel level) {
        if (lastStop.isEmpty()) {
            return false;
        }
        lastStop = "";
        add(level, "resumed");
        return true;
    }

    public void produce(ServerLevel level, ItemStack s) {
        if (s.isEmpty()) {
            return;
        }
        roll(level);
        today.merge(s.getItem(), s.getCount(), Integer::sum);
    }

    /** Passage au jour suivant : le jour fini part dans l'historique et laisse son bilan au journal. */
    public void roll(ServerLevel level) {
        long d = dayOf(level);
        if (day == d) {
            return;
        }
        if (day >= 0 && !today.isEmpty()) {
            history.addFirst(top(today));
            while (history.size() > DAYS) {
                history.removeLast();
            }
            List<Map.Entry<Item, Integer>> best = new ArrayList<>(today.entrySet());
            best.sort((a, b) -> Integer.compare(b.getValue(), a.getValue()));
            Component[] args = new Component[Math.min(3, best.size())];
            for (int i = 0; i < args.length; i++) {
                args[i] = Component.literal(best.get(i).getValue() + " ").append(new ItemStack(best.get(i).getKey()).getHoverName());
            }
            add(level, "day_" + args.length, args);
        } else if (day >= 0) {
            history.addFirst(Map.of());
            while (history.size() > DAYS) {
                history.removeLast();
            }
        }
        today.clear();
        day = d;
    }

    private static Map<Item, Integer> top(Map<Item, Integer> m) {
        List<Map.Entry<Item, Integer>> l = new ArrayList<>(m.entrySet());
        l.sort((a, b) -> Integer.compare(b.getValue(), a.getValue()));
        Map<Item, Integer> out = new LinkedHashMap<>();
        for (int i = 0; i < l.size() && i < TOP; i++) {
            out.put(l.get(i).getKey(), l.get(i).getValue());
        }
        return out;
    }

    public Iterable<Entry> log() {
        return log;
    }

    public Map<Item, Integer> today() {
        return today;
    }

    /** Jours passes, du plus recent au plus ancien. */
    public Iterable<Map<Item, Integer>> history() {
        return history;
    }

    public int days() {
        return history.size();
    }

    /** Moyenne par jour (jours passes) des objets qui conviennent ; -1 sans aucun jour passe. */
    public int perDay(java.util.function.Predicate<Item> match) {
        if (history.isEmpty()) {
            return -1;
        }
        int sum = 0;
        for (Map<Item, Integer> d : history) {
            for (Map.Entry<Item, Integer> e : d.entrySet()) {
                if (match.test(e.getKey())) {
                    sum += e.getValue();
                }
            }
        }
        return Math.round(sum / (float) history.size());
    }

    // ------------------------------------------------------------------ sauvegarde

    CompoundTag save() {
        CompoundTag t = new CompoundTag();
        ListTag l = new ListTag();
        for (Entry e : log) {
            CompoundTag c = new CompoundTag();
            c.putLong("d", e.day);
            c.putByte("h", (byte) e.hour);
            c.putString("k", e.key);
            ListTag a = new ListTag();
            for (String s : e.args) {
                a.add(StringTag.valueOf(s));
            }
            c.put("a", a);
            l.add(c);
        }
        t.put("log", l);
        t.put("today", counts(today));
        ListTag h = new ListTag();
        for (Map<Item, Integer> m : history) {
            h.add(counts(m));
        }
        t.put("history", h);
        t.putLong("day", day);
        t.putString("stop", lastStop);
        return t;
    }

    void load(CompoundTag t) {
        log.clear();
        for (Tag x : t.getList("log", Tag.TAG_COMPOUND)) {
            CompoundTag c = (CompoundTag) x;
            List<String> a = new ArrayList<>();
            for (Tag s : c.getList("a", Tag.TAG_STRING)) {
                a.add(s.getAsString());
            }
            log.addLast(new Entry(c.getLong("d"), c.getByte("h"), c.getString("k"), a));
        }
        today.clear();
        today.putAll(counts(t.getCompound("today")));
        history.clear();
        for (Tag x : t.getList("history", Tag.TAG_COMPOUND)) {
            history.addLast(counts((CompoundTag) x));
        }
        day = t.contains("day") ? t.getLong("day") : -1;
        lastStop = t.getString("stop");
    }

    private static CompoundTag counts(Map<Item, Integer> m) {
        CompoundTag c = new CompoundTag();
        for (Map.Entry<Item, Integer> e : m.entrySet()) {
            c.putInt(BuiltInRegistries.ITEM.getKey(e.getKey()).toString(), e.getValue());
        }
        return c;
    }

    private static Map<Item, Integer> counts(CompoundTag c) {
        Map<Item, Integer> m = new LinkedHashMap<>();
        for (String k : c.getAllKeys()) {
            Item it = BuiltInRegistries.ITEM.get(ResourceLocation.tryParse(k));
            if (it != Items.AIR) {
                m.put(it, c.getInt(k));
            }
        }
        return m;
    }
}
