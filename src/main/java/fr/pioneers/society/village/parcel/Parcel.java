package fr.pioneers.society.village.parcel;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.world.phys.AABB;

/**
 * 1.1.0 (lot 2) : une PARCELLE (specification, section Parcelles) : un volume entier [x0..x1] x [y0..y1] x [z0..z1] dans les chunks d'un
 * village, trace au Cordeau d'arpenteur. Ce qu'elle est vient des blocs inscrits dedans ({@link #blocks} : blocs metier et de zone, qui
 * s'inscrivent a la pose) et de ses lits ({@link #beds}) : voir {@link ParcelRules#type}. Une parcelle de travail est rattachee a une
 * parcelle de batiment ({@link #attached}).
 */
public final class Parcel {

    public final int id;
    public final UUID village;
    public int x0, y0, z0, x1, y1, z1;
    /** Sol (y des coins poses) : les hauteurs se comptent depuis lui. */
    public int base;
    /** Blocs inscrits : position -> identifiant du bloc metier ou de zone (ex. « lumber_camp », « zone:grove »). */
    public final Map<BlockPos, String> blocks = new HashMap<>();
    public int beds;
    public int attached = -1;
    public String name = "";
    /** 1.1.0 (lot 10) : rattachement choisi a la main dans l'ecran de la parcelle (le rattachement automatique le respecte). */
    public boolean pinned;
    /** 1.1.0 (lot 18) : tracee d'elle-meme a la pose du bloc et jamais retouchee : elle part avec lui. */
    public boolean auto;
    /** 1.1.0 (lot 18) : hauteurs reglees a la main : un changement de type les garde (bornees), au lieu de remettre celles du type. */
    public boolean sized;
    /** 1.1.0 (lot 10) : reglages propres au type (Champ : culture, motif ; Enclos : espece...), lus par l'activite. */
    public final CompoundTag settings = new CompoundTag();

    public Parcel(int id, UUID village, int x0, int y0, int z0, int x1, int y1, int z1, int base) {
        this.id = id;
        this.village = village;
        this.x0 = Math.min(x0, x1);
        this.x1 = Math.max(x0, x1);
        this.y0 = Math.min(y0, y1);
        this.y1 = Math.max(y0, y1);
        this.z0 = Math.min(z0, z1);
        this.z1 = Math.max(z0, z1);
        this.base = base;
    }

    public boolean contains(BlockPos p) {
        return p.getX() >= x0 && p.getX() <= x1 && p.getY() >= y0 && p.getY() <= y1 && p.getZ() >= z0 && p.getZ() <= z1;
    }

    public boolean containsXZ(BlockPos p) {
        return p.getX() >= x0 && p.getX() <= x1 && p.getZ() >= z0 && p.getZ() <= z1;
    }

    public int width() {
        return x1 - x0 + 1;
    }

    public int depth() {
        return z1 - z0 + 1;
    }

    public int height() {
        return y1 - y0 + 1;
    }

    public long volume() {
        return (long) width() * depth() * height();
    }

    public AABB box() {
        return new AABB(x0, y0, z0, x1 + 1, y1 + 1, z1 + 1);
    }

    public BlockPos center() {
        return new BlockPos((x0 + x1) / 2, base, (z0 + z1) / 2);
    }

    public ParcelType type() {
        return ParcelRules.type(blocks.values(), beds);
    }

    /** Bloc metier de la parcelle (sa position), ou null. */
    @Nullable
    public BlockPos jobBlock() {
        for (Map.Entry<BlockPos, String> e : blocks.entrySet()) {
            if (!e.getValue().startsWith("zone:")) {
                return e.getKey();
            }
        }
        return null;
    }

    @Nullable
    public String jobId() {
        for (String b : blocks.values()) {
            if (!b.startsWith("zone:")) {
                return b;
            }
        }
        return null;
    }

    /** 1.1.0 (lot 18) : boite [x0, y0, z0, x1, y1, z1] pour le client. */
    public int[] corners() {
        return new int[]{x0, y0, z0, x1, y1, z1};
    }

    public boolean overlaps(Parcel o) {
        return x0 <= o.x1 && x1 >= o.x0 && y0 <= o.y1 && y1 >= o.y0 && z0 <= o.z1 && z1 >= o.z0;
    }

    /** Hauteurs relatives au sol : {@code up} au-dessus, {@code down} en dessous. */
    public void heights(int up, int down) {
        y0 = base - down;
        y1 = base + up;
    }

    public CompoundTag save() {
        CompoundTag t = new CompoundTag();
        t.putInt("id", id);
        t.putUUID("village", village);
        t.putIntArray("box", new int[]{x0, y0, z0, x1, y1, z1, base});
        ListTag bl = new ListTag();
        for (Map.Entry<BlockPos, String> e : blocks.entrySet()) {
            CompoundTag b = NbtUtils.writeBlockPos(e.getKey());
            b.putString("b", e.getValue());
            bl.add(b);
        }
        t.put("blocks", bl);
        t.putInt("beds", beds);
        t.putInt("attached", attached);
        t.putString("name", name);
        if (pinned) {
            t.putBoolean("pinned", true);
        }
        if (sized) {
            t.putBoolean("sized", true);
        }
        if (auto) {
            t.putBoolean("auto", true);
        }
        if (!settings.isEmpty()) {
            t.put("settings", settings.copy());
        }
        return t;
    }

    public static Parcel load(CompoundTag t) {
        int[] b = t.getIntArray("box");
        Parcel p = new Parcel(t.getInt("id"), t.getUUID("village"), b[0], b[1], b[2], b[3], b[4], b[5], b.length > 6 ? b[6] : b[1]);
        boolean pen = false;
        for (Tag x : t.getList("blocks", Tag.TAG_COMPOUND)) {
            CompoundTag c = (CompoundTag) x;
            String id = c.getString("b");
            //1.1.0 (lot 12) : l'ancien piquet d'Enclos est devenu le bloc metier Enclos (remappe dans le monde : PiRemaps.onMissingVillage)
            if ("zone:pen".equals(id)) {
                id = ParcelRules.PEN_JOB;
                pen = true;
            }
            p.blocks.put(NbtUtils.readBlockPos(c), id);
        }
        p.beds = t.getInt("beds");
        p.attached = pen ? -1 : t.contains("attached") ? t.getInt("attached") : -1;
        p.name = t.getString("name");
        p.pinned = t.getBoolean("pinned");
        p.sized = t.getBoolean("sized");
        p.auto = t.getBoolean("auto");
        p.settings.merge(t.getCompound("settings"));
        return p;
    }
}
