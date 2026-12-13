package fr.pioneers.world.geology;

import fr.pioneers.Pioneers;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.jetbrains.annotations.NotNull;

/**
 * Ce qui a deja ete extrait de chaque gisement d'une dimension (cle = region).
 * <p>
 * 1.0.7 (gisements dans plus de biomes) : version 2. A la premiere ouverture d'un monde d'avant (version 0), chaque region deja entamee est
 * notee dans {@code legacy} : elle reste tiree avec les listes de biomes d'avant ({@link Deposits#legacy}), son minerai ne change pas sous
 * une foreuse en marche.
 */
@Mod.EventBusSubscriber(modid = Pioneers.MODID)
public class DepositData extends SavedData {

    private static final String NAME = "pioneers_deposits";
    /** Version des tirages : 2 = listes de biomes de la 1.0.7. */
    public static final int VERSION = 2;
    private final Long2IntOpenHashMap mined = new Long2IntOpenHashMap();
    private final LongOpenHashSet legacy = new LongOpenHashSet();
    private int version = VERSION;

    public static DepositData get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(DepositData::load, DepositData::new, NAME);
    }

    public int mined(long region) {
        return mined.get(region);
    }

    public void mine(long region, int amount) {
        mined.addTo(region, amount);
        setDirty();
    }

    /** Regions tirees avec les listes d'avant la 1.0.7. */
    public LongOpenHashSet legacy() {
        return legacy;
    }

    /** Monde d'avant la 1.0.7 : chaque region entamee garde son minerai d'avant. */
    public void migrate(ServerLevel level) {
        if (version >= VERSION) {
            return;
        }
        int kept = 0;
        for (long region : mined.keySet()) {
            if (mined.get(region) > 0 && Deposits.legacyType(level, ChunkPos.getX(region), ChunkPos.getZ(region)) != null) {
                legacy.add(region);
                kept++;
            }
        }
        version = VERSION;
        setDirty();
        Pioneers.LOGGER.info("Gisements ({}) : {} gisement(s) entame(s) garde(s) tel(s) quel(s) (listes de biomes d'avant la 1.0.7)",
              level.dimension().location(), kept);
    }

    public static DepositData load(CompoundTag tag) {
        DepositData data = new DepositData();
        for (Tag t : tag.getList("mined", Tag.TAG_COMPOUND)) {
            CompoundTag c = (CompoundTag) t;
            data.mined.put(c.getLong("r"), c.getInt("n"));
        }
        for (long r : tag.getLongArray("legacy")) {
            data.legacy.add(r);
        }
        data.version = tag.getInt("version");
        return data;
    }

    @NotNull
    @Override
    public CompoundTag save(@NotNull CompoundTag tag) {
        ListTag list = new ListTag();
        mined.long2IntEntrySet().forEach(e -> {
            CompoundTag c = new CompoundTag();
            c.putLong("r", e.getLongKey());
            c.putInt("n", e.getIntValue());
            list.add(c);
        });
        tag.put("mined", list);
        tag.putLongArray("legacy", legacy.toLongArray());
        tag.putInt("version", version);
        return tag;
    }

    @SubscribeEvent
    public static void onLoad(LevelEvent.Load event) {
        if (event.getLevel() instanceof ServerLevel level) {
            DepositData data = get(level);
            data.migrate(level);
            Deposits.legacy(level.dimension(), data.legacy);
        }
    }

    @SubscribeEvent
    public static void onUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) {
            Deposits.forget(level.dimension());
        }
    }
}
