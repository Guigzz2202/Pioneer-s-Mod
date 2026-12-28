package fr.pioneers.society.village.hall;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import org.jetbrains.annotations.NotNull;

/**
 * 1.1.0 (lot 2) : VILLAGES DES JOUEURS (sauvegarde du monde, rangee dans l'Overworld) : un village par joueur, ses chunks (pris sur ceux de
 * la nation, c'est-a-dire du clan du fondateur), son Hotel de ville, ses reglages et le registre de ses habitants. Index chunk -> fondateur
 * reconstruit au chargement. Les regles pures (contiguite, plafonds) sont dans {@link VillageRules}.
 */
public final class PlayerVillages extends SavedData {

    public static final String NAME = "pioneers_player_villages";

    /** Un village de joueur. */
    public static final class Village {
        public final UUID founder;
        /** 1.1.0 (lot 15) : rassemblement a l'hotel de ville, alerte (tout le monde a l'abri) : jusqu'a cette heure de jeu (non sauve). */
        public long gatherUntil, alertUntil;
        public String founderName;
        public String name = "";
        public final ResourceKey<Level> dim;
        @Nullable
        public BlockPos hall;
        public final LongOpenHashSet chunks = new LongOpenHashSet();
        public VillageSettings settings = new VillageSettings();
        /** Habitants -> resume (nom, role, etat, humeur) tenu a jour par les habitants eux-memes (fiche de l'HDV, chunks non charges). */
        public final LinkedHashMap<UUID, CompoundTag> habitants = new LinkedHashMap<>();
        /** Journal court (naissances, morts, arrivees, attaques) : cles de langue et arguments. */
        public final ListTag journal = new ListTag();
        /** 1.1.0 (lot 8) : jour de jeu du dernier voyageur accueilli. */
        public long lastTraveler;

        Village(UUID founder, String founderName, ResourceKey<Level> dim) {
            this.founder = founder;
            this.founderName = founderName;
            this.dim = dim;
        }

        public String displayName() {
            return name.isEmpty() ? founderName : name;
        }

        public void log(long day, String key, String arg) {
            CompoundTag t = new CompoundTag();
            t.putLong("day", day);
            t.putString("key", key);
            t.putString("arg", arg);
            journal.add(t);
            while (journal.size() > 30) {
                journal.remove(0);
            }
        }

        CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putUUID("founder", founder);
            t.putString("founderName", founderName);
            t.putString("name", name);
            t.putString("dim", dim.location().toString());
            if (hall != null) {
                t.put("hall", NbtUtils.writeBlockPos(hall));
            }
            t.putLongArray("chunks", chunks.toLongArray());
            t.put("settings", settings.save());
            ListTag hs = new ListTag();
            for (Map.Entry<UUID, CompoundTag> e : habitants.entrySet()) {
                CompoundTag h = e.getValue().copy();
                h.putUUID("id", e.getKey());
                hs.add(h);
            }
            t.put("habitants", hs);
            t.put("journal", journal.copy());
            t.putLong("traveler", lastTraveler);
            return t;
        }

        static Village load(CompoundTag t) {
            ResourceKey<Level> dim = ResourceKey.create(Registries.DIMENSION, new ResourceLocation(t.getString("dim")));
            Village v = new Village(t.getUUID("founder"), t.getString("founderName"), dim);
            v.name = t.getString("name");
            v.hall = t.contains("hall") ? NbtUtils.readBlockPos(t.getCompound("hall")) : null;
            for (long c : t.getLongArray("chunks")) {
                v.chunks.add(c);
            }
            v.settings = VillageSettings.load(t.getCompound("settings"));
            for (Tag x : t.getList("habitants", Tag.TAG_COMPOUND)) {
                CompoundTag h = (CompoundTag) x;
                if (h.hasUUID("id")) {
                    v.habitants.put(h.getUUID("id"), h);
                }
            }
            v.journal.addAll(t.getList("journal", Tag.TAG_COMPOUND));
            v.lastTraveler = t.getLong("traveler");
            return v;
        }
    }

    private final Map<UUID, Village> villages = new LinkedHashMap<>();
    /** dimension -> (chunk -> fondateur). */
    private final Map<ResourceKey<Level>, Map<Long, UUID>> index = new HashMap<>();

    public static PlayerVillages get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(PlayerVillages::load, PlayerVillages::new, NAME);
    }

    public Collection<Village> all() {
        return villages.values();
    }

    @Nullable
    public Village of(@Nullable UUID founder) {
        return founder == null ? null : villages.get(founder);
    }

    /** Village dont ce chunk fait partie, ou null. */
    @Nullable
    public Village at(Level level, BlockPos pos) {
        Map<Long, UUID> m = index.get(level.dimension());
        if (m == null) {
            return null;
        }
        UUID f = m.get(ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4));
        return f == null ? null : villages.get(f);
    }

    @Nullable
    public Village atChunk(ResourceKey<Level> dim, long chunk) {
        Map<Long, UUID> m = index.get(dim);
        UUID f = m == null ? null : m.get(chunk);
        return f == null ? null : villages.get(f);
    }

    public Village create(UUID founder, String name, ResourceKey<Level> dim, BlockPos hall) {
        Village v = new Village(founder, name, dim);
        v.hall = hall.immutable();
        villages.put(founder, v);
        addChunk(v, ChunkPos.asLong(hall.getX() >> 4, hall.getZ() >> 4));
        setDirty();
        return v;
    }

    public void addChunk(Village v, long chunk) {
        v.chunks.add(chunk);
        index.computeIfAbsent(v.dim, k -> new HashMap<>()).put(chunk, v.founder);
        setDirty();
    }

    public void removeChunk(Village v, long chunk) {
        v.chunks.remove(chunk);
        Map<Long, UUID> m = index.get(v.dim);
        if (m != null) {
            m.remove(chunk, v.founder);
        }
        setDirty();
    }

    public void remove(Village v) {
        for (long c : v.chunks.toLongArray()) {
            removeChunk(v, c);
        }
        villages.remove(v.founder);
        setDirty();
    }

    public Set<UUID> founders() {
        return new LinkedHashSet<>(villages.keySet());
    }

    public static PlayerVillages load(CompoundTag tag) {
        PlayerVillages d = new PlayerVillages();
        for (Tag x : tag.getList("villages", Tag.TAG_COMPOUND)) {
            Village v = Village.load((CompoundTag) x);
            d.villages.put(v.founder, v);
            Map<Long, UUID> m = d.index.computeIfAbsent(v.dim, k -> new HashMap<>());
            for (long c : v.chunks) {
                m.put(c, v.founder);
            }
        }
        return d;
    }

    @Override
    public @NotNull CompoundTag save(@NotNull CompoundTag tag) {
        ListTag l = new ListTag();
        for (Village v : villages.values()) {
            l.add(v.save());
        }
        tag.put("villages", l);
        return tag;
    }
}
