package fr.pioneers.society.village.hall;

import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.world.level.ChunkPos;

/**
 * 1.1.0 (lot 2) : regles PURES des villages de joueurs (specification, sections Nation et village, Vie du village) : chunks d'un seul tenant,
 * chunk de l'Hotel de ville jamais retire, plafonds.
 */
public final class VillageRules {

    /** Habitants au plus par village (configuration du serveur a venir). */
    public static final int MAX_HABITANTS = 60;
    /** Chunks au plus par village. */
    public static final int MAX_CHUNKS = 64;

    private VillageRules() {
    }

    /** Un chunk peut-il rejoindre le village (voisin d'un chunk du village, plafond) ? */
    public static boolean canAdd(LongSet chunks, long chunk) {
        if (chunks.contains(chunk) || chunks.size() >= MAX_CHUNKS) {
            return false;
        }
        if (chunks.isEmpty()) {
            return true;
        }
        int x = ChunkPos.getX(chunk), z = ChunkPos.getZ(chunk);
        return chunks.contains(ChunkPos.asLong(x + 1, z)) || chunks.contains(ChunkPos.asLong(x - 1, z))
               || chunks.contains(ChunkPos.asLong(x, z + 1)) || chunks.contains(ChunkPos.asLong(x, z - 1));
    }

    /** Peut-on retirer ce chunk (pas celui de l'HDV, le reste reste d'un seul tenant) ? */
    public static boolean canRemove(LongSet chunks, long chunk, long hallChunk) {
        if (!chunks.contains(chunk) || chunk == hallChunk || chunks.size() <= 1) {
            return false;
        }
        LongOpenHashSet rest = new LongOpenHashSet(chunks);
        rest.remove(chunk);
        //1.1.0 (lot 18) : sans Hotel de ville pose (village suspendu), le reste doit seulement rester d'un seul tenant
        return connected(rest, rest.contains(hallChunk) ? hallChunk : rest.iterator().nextLong());
    }

    /** Tous les chunks sont-ils relies (voisinage a quatre) au chunk de depart ? */
    public static boolean connected(LongSet chunks, long start) {
        if (!chunks.contains(start)) {
            return chunks.isEmpty();
        }
        LongOpenHashSet seen = new LongOpenHashSet();
        LongArrayFIFOQueue q = new LongArrayFIFOQueue();
        q.enqueue(start);
        seen.add(start);
        while (!q.isEmpty()) {
            long c = q.dequeueLong();
            int x = ChunkPos.getX(c), z = ChunkPos.getZ(c);
            long[] n = {ChunkPos.asLong(x + 1, z), ChunkPos.asLong(x - 1, z), ChunkPos.asLong(x, z + 1), ChunkPos.asLong(x, z - 1)};
            for (long m : n) {
                if (chunks.contains(m) && seen.add(m)) {
                    q.enqueue(m);
                }
            }
        }
        return seen.size() == chunks.size();
    }
}
