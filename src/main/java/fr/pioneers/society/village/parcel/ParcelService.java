package fr.pioneers.society.village.parcel;

import fr.pioneers.core.profile.RpActions;
import fr.pioneers.core.profile.RpNet;
import fr.pioneers.society.habitant.HabitantEntity;
import fr.pioneers.society.village.hall.HallBlocks;
import fr.pioneers.society.village.hall.PlayerVillages;
import fr.pioneers.society.village.hall.VillageAccess;
import fr.pioneers.society.village.job.FarmActivity;
import fr.pioneers.society.village.job.JobKind;
import fr.pioneers.society.village.job.JobService;
import fr.pioneers.society.village.job.JobTile;
import java.util.Set;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;

/**
 * 1.1.0 (lot 10) : l'ECRAN D'UNE PARCELLE (specification phase 2, Parcelles) : clic droit sur un bloc de zone, Maj + clic droit au Cordeau
 * dans une parcelle, ou « Regler » depuis un bloc metier ou le plan. Vue ({@code PARCEL_VIEW}) : nom, type, taille, hauteurs, batiment de
 * rattachement et batiments possibles, etat, vue de dessus case par case, reglages du type ; reglages ({@code PARCEL_EDIT}) : renommer,
 * hauteurs, culture du Champ (rangees alternees, engrais, jachere), rattachement, montrer, redimensionner, supprimer.
 */
public final class ParcelService {

    /** Codes de la vue de dessus (un octet par colonne). Cultures : {@link #CROP} + maturite 0..7. */
    public static final int AIR = 0, FARMLAND = 1, WATER = 2, BED = 3, LOG = 4, LEAVES = 5, SAPLING = 6, FENCE = 7, SOIL = 8, STONE = 9,
          SAND = 10, BUILT = 11, STORAGE = 12, MARKER = 13, OTHER = 14, ANIMAL = 15, CROP = 16, UNKNOWN = 255;
    /** Taille de la parcelle au-dela de laquelle la vue de dessus n'est pas envoyee (64 x 64 au plus : toujours envoyee). */
    static final int MAX_GRID = 64 * 64;

    private ParcelService() {
    }

    public static void init() {
        RpNet.onServer(RpActions.PARCEL_EDIT, ParcelService::edit);
        RpNet.onServer(RpActions.PARCEL_OPEN, (p, t) -> {
            if (p.level() instanceof ServerLevel sl) {
                Parcel q = ParcelData.get(sl).get(t.getInt("id"));
                if (q != null) {
                    open(p, sl, q);
                }
            }
        });
    }

    /** Droits du joueur sur la parcelle (ceux de son village). */
    public static boolean canUse(ServerPlayer p, ServerLevel level, Parcel q) {
        PlayerVillages.Village v = ParcelData.village(level, q);
        return v != null && VillageAccess.build(level.getServer(), p.getUUID(), v);
    }

    public static void open(ServerPlayer p, ServerLevel level, Parcel q) {
        if (!canUse(p, level, q)) {
            p.displayClientMessage(Component.translatable("parcel.pioneers.msg.no_right"), true);
            return;
        }
        CompoundTag v = view(level, q);
        v.putBoolean("open", true);
        RpNet.send(p, RpActions.PARCEL_VIEW, v);
    }

    static void push(ServerPlayer p, ServerLevel level, Parcel q) {
        RpNet.send(p, RpActions.PARCEL_VIEW, view(level, q));
    }

    public static CompoundTag view(ServerLevel level, Parcel q) {
        CompoundTag v = JobService.parcel(level, q);
        ParcelType type = q.type();
        v.putIntArray("box", new int[]{q.x0, q.y0, q.z0, q.x1, q.y1, q.z1, q.base});
        v.put("settings", q.settings.copy());
        v.putUUID("village", q.village);
        v.putBoolean("pinned", q.pinned);
        ParcelData d = ParcelData.get(level);
        Parcel b = d.get(q.attached);
        if (type.work()) {
            if (b != null && b.jobBlock() != null) {
                v.put("attached", building(b));
            }
            ListTag cands = new ListTag();
            Set<String> ok = ParcelLogic.ACCEPTS.getOrDefault(type, Set.of());
            for (Parcel o : d.all()) {
                if (o.id != q.id && o.village.equals(q.village) && o.jobId() != null && ok.contains(o.jobId())
                    && o.center().distSqr(q.center()) <= (double) ParcelLogic.ATTACH_RANGE * ParcelLogic.ATTACH_RANGE) {
                    cands.add(building(o));
                }
            }
            v.put("buildings", cands);
        }
        BlockPos jb = q.jobBlock();
        if (jb != null) {
            v.put("job", NbtUtils.writeBlockPos(jb));
            v.putString("jobKind", q.jobId());
        }
        if (q.width() * q.depth() <= MAX_GRID) {
            v.putByteArray("grid", grid(level, q));
        }
        if (type == ParcelType.HOUSE) {
            house(level, q, v);
        }
        //1.1.0 (lot 12) : ce que montrent les ecrans du Bosquet, de la Pecherie, de la Carriere, du Puits et de l'Enclos
        JobTile work = q.jobBlock() != null && level.getBlockEntity(q.jobBlock()) instanceof JobTile jt ? jt
                       : b != null && b.jobBlock() != null && level.isLoaded(b.jobBlock()) && level.getBlockEntity(b.jobBlock()) instanceof JobTile jt2 ? jt2 : null;
        switch (type) {
            case GROVE -> grove(level, q, work, v);
            case FISHERY -> fishery(level, q, work, v);
            case QUARRY -> v.putInt("torches", work == null ? 0 : work.count(level, s -> s.is(net.minecraft.world.item.Items.TORCH)));
            case SHAFT -> {
                if (work != null && work.kind() == JobKind.MINE) {
                    v.putInt("depth", work.depth);
                    v.putInt("dug", work.cursor);
                    v.putInt("depthMax", b == null ? 320 : b.base - 2);
                    v.putInt("depthMin", fr.pioneers.society.village.job.MineActivity.MIN_DEPTH);
                }
            }
            case PEN -> {
                if (work != null && work.kind() == JobKind.ANIMAL_PEN) {
                    v.put("pen", JobService.pen(level, work));
                }
            }
            default -> {
            }
        }
        v.putString("phrase", Component.Serializer.toJson(phrase(level, q)));
        return v;
    }

    /** 1.1.0 (lot 12) : Bosquet : arbres murs par essence, pousses du stockage de la Cabane. */
    private static void grove(ServerLevel level, Parcel q, @javax.annotation.Nullable JobTile work, CompoundTag v) {
        java.util.Map<String, Integer> trees = new java.util.LinkedHashMap<>();
        for (int x = q.x0; x <= q.x1; x++) {
            for (int z = q.z0; z <= q.z1; z++) {
                if (!level.hasChunk(x >> 4, z >> 4)) {
                    continue;
                }
                BlockPos base = fr.pioneers.society.village.job.LumberActivity.treeBase(level, q, new BlockPos(x, q.base, z));
                if (base != null) {
                    Item sap = fr.pioneers.society.village.job.LumberActivity.saplingFor(level.getBlockState(base));
                    if (sap != null) {
                        trees.merge(BuiltInRegistries.ITEM.getKey(sap).toString(), 1, Integer::sum);
                    }
                }
            }
        }
        ListTag ts = new ListTag();
        trees.forEach((id, n) -> {
            CompoundTag c = new CompoundTag();
            c.putString("item", id);
            c.putInt("n", n);
            ts.add(c);
        });
        v.put("trees", ts);
        ListTag saps = new ListTag();
        if (work != null) {
            java.util.Map<Item, Integer> m = new java.util.LinkedHashMap<>();
            for (net.minecraftforge.items.IItemHandler h : work.handlersView(level)) {
                for (int i = 0; i < h.getSlots(); i++) {
                    ItemStack s = h.getStackInSlot(i);
                    if (s.is(net.minecraft.tags.ItemTags.SAPLINGS)) {
                        m.merge(s.getItem(), s.getCount(), Integer::sum);
                    }
                }
            }
            m.forEach((it, n) -> {
                CompoundTag c = new CompoundTag();
                c.putString("item", BuiltInRegistries.ITEM.getKey(it).toString());
                c.putInt("n", n);
                saps.add(c);
            });
        }
        v.put("saplings", saps);
    }

    /** 1.1.0 (lot 12) : Pecherie : casiers et filets du mod, prises en attente, appats du stockage. */
    private static void fishery(ServerLevel level, Parcel q, @javax.annotation.Nullable JobTile work, CompoundTag v) {
        int pots = 0, nets = 0, caught = 0;
        for (fr.pioneers.farm.crustacean.TrapTile t : fr.pioneers.society.village.job.FishActivity.traps(level, q)) {
            if (t.kind() == fr.pioneers.farm.crustacean.TrapBlock.Kind.POT) {
                pots++;
            } else {
                nets++;
            }
            caught += t.caught();
        }
        v.putInt("pots", pots);
        v.putInt("nets", nets);
        v.putInt("caught", caught);
        v.putInt("bait", work == null ? 0 : work.count(level, s -> s.is(fr.pioneers.farm.crustacean.PiCrustaceans.BAITS)));
    }

    private static CompoundTag building(Parcel o) {
        CompoundTag c = new CompoundTag();
        c.putInt("id", o.id);
        c.putString("kind", o.jobId());
        c.putString("name", o.name);
        c.put("pos", NbtUtils.writeBlockPos(o.jobBlock()));
        return c;
    }

    /** Etat de la parcelle en une phrase. */
    static Component phrase(ServerLevel level, Parcel q) {
        String fault = ParcelLogic.fault(level, q);
        if (fault != null) {
            return Component.translatable("parcel.pioneers.fault." + fault);
        }
        ParcelType type = q.type();
        if (type.work() && q.attached < 0 && q.jobId() == null) {
            return Component.translatable("parcel.pioneers.state.unattached");
        }
        return switch (type) {
            case FIELD -> q.settings.getBoolean("fallow") ? Component.translatable("parcel.pioneers.state.fallow")
                                                          : Component.translatable("parcel.pioneers.state.field",
                                                                new ItemStack(FarmActivity.produceOf(level, FarmActivity.seedOf(q, 0))).getHoverName());
            case HOUSE -> Component.translatable("parcel.pioneers.state.house", q.beds);
            case UNTYPED -> Component.translatable("parcel.pioneers.state.untyped");
            case HALL -> Component.translatable("parcel.pioneers.state.hall");
            case BUILDING -> {
                JobKind k = JobKind.byId(q.jobId());
                yield Component.translatable("parcel.pioneers.state.building", k == null ? Component.literal("?")
                                                                                       : Component.translatable("block.pioneers." + k.id()));
            }
            //1.1.0 (lot 12) : l'Enclos et ses betes
            case PEN -> {
                int n = level.getEntitiesOfClass(net.minecraft.world.entity.animal.Animal.class, q.box(), net.minecraft.world.entity.LivingEntity::isAlive).size();
                yield q.jobId() == null ? Component.translatable("parcel.pioneers.state.work") : Component.translatable("parcel.pioneers.state.pen", n);
            }
            default -> Component.translatable("parcel.pioneers.state.work");
        };
    }

    private static void house(ServerLevel level, Parcel q, CompoundTag v) {
        v.putInt("beds", q.beds);
        ListTag people = new ListTag();
        for (HabitantEntity h : level.getEntitiesOfClass(HabitantEntity.class, q.box().inflate(64), h -> q.village.equals(h.data().village))) {
            java.util.Optional<GlobalPos> home = h.getBrain().getMemory(MemoryModuleType.HOME);
            if (home.isPresent() && home.get().dimension() == level.dimension() && q.contains(home.get().pos())) {
                CompoundTag c = new CompoundTag();
                c.putString("name", Component.Serializer.toJson(h.getName()));
                c.putString("role", h.role().id());
                c.putBoolean("baby", h.isBaby());
                c.putInt("mood", h.mood());
                people.add(c);
            }
        }
        v.put("people", people);
        //1.1.0 (lot 14) : confort de la Maison (releve relu a l'ouverture de l'ecran) : score et ce qui compte
        fr.pioneers.society.habitant.HabitantComfort.forget(level, q);
        fr.pioneers.society.habitant.HabitantComfort.Report r = fr.pioneers.society.habitant.HabitantComfort.report(level, q);
        CompoundTag comfort = new CompoundTag();
        comfort.putInt("score", r.score());
        for (fr.pioneers.society.habitant.HabitantComfort.Item it : fr.pioneers.society.habitant.HabitantComfort.Item.values()) {
            comfort.putInt(it.id(), r.got().getOrDefault(it, 0));
        }
        v.put("comfort", comfort);
    }

    /** Vue de dessus : pour chaque colonne (x, z), ce qu'on voit d'en haut dans la parcelle. */
    static byte[] grid(ServerLevel level, Parcel q) {
        int w = q.width(), dd = q.depth();
        byte[] g = new byte[w * dd];
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int x = 0; x < w; x++) {
            for (int z = 0; z < dd; z++) {
                int wx = q.x0 + x, wz = q.z0 + z;
                if (!level.hasChunk(wx >> 4, wz >> 4)) {
                    g[z * w + x] = (byte) UNKNOWN;
                    continue;
                }
                int top = Math.min(q.y1, level.getHeight(Heightmap.Types.WORLD_SURFACE, wx, wz) - 1);
                int code = AIR;
                for (int y = top; y >= q.y0; y--) {
                    BlockState s = level.getBlockState(m.set(wx, y, wz));
                    if (s.isAir()) {
                        continue;
                    }
                    code = classify(level, s, m);
                    break;
                }
                g[z * w + x] = (byte) code;
            }
        }
        if (q.type() == ParcelType.PEN) {
            for (net.minecraft.world.entity.animal.Animal a : level.getEntitiesOfClass(net.minecraft.world.entity.animal.Animal.class, q.box())) {
                int x = a.getBlockX() - q.x0, z = a.getBlockZ() - q.z0;
                if (x >= 0 && x < w && z >= 0 && z < dd) {
                    g[z * w + x] = (byte) ANIMAL;
                }
            }
        }
        return g;
    }

    static int classify(ServerLevel level, BlockState s, BlockPos at) {
        Block b = s.getBlock();
        if (b instanceof CropBlock crop) {
            return CROP + Math.round(7F * crop.getAge(s) / Math.max(1, crop.getMaxAge()));
        }
        if (b instanceof FarmBlock) {
            return FARMLAND;
        }
        if (s.getFluidState().is(FluidTags.WATER)) {
            return WATER;
        }
        if (b instanceof BedBlock) {
            return BED;
        }
        if (s.is(BlockTags.LOGS)) {
            return LOG;
        }
        if (s.is(BlockTags.LEAVES)) {
            return LEAVES;
        }
        if (s.is(BlockTags.SAPLINGS)) {
            return SAPLING;
        }
        if (s.is(BlockTags.FENCES) || s.is(BlockTags.WALLS) || s.is(BlockTags.FENCE_GATES)) {
            return FENCE;
        }
        if (s.is(JobTile.CONTAINER)) {
            return STORAGE;
        }
        if (b instanceof fr.pioneers.society.village.job.JobBlock || b instanceof fr.pioneers.society.village.job.ZoneBlock) {
            return MARKER;
        }
        if (s.is(BlockTags.DIRT)) {
            return SOIL;
        }
        if (s.is(BlockTags.BASE_STONE_OVERWORLD) || s.is(BlockTags.STONE_ORE_REPLACEABLES)) {
            return STONE;
        }
        if (s.is(BlockTags.SAND) || s.is(net.minecraft.world.level.block.Blocks.GRAVEL)) {
            return SAND;
        }
        if (s.is(BlockTags.PLANKS) || s.is(BlockTags.STAIRS) || s.is(BlockTags.SLABS) || s.is(BlockTags.DOORS)) {
            return BUILT;
        }
        return OTHER;
    }

    // ------------------------------------------------------------------ reglages

    /**
     * {@code op} = rename (name), height (up, down | dUp, dDown), crop (slot 0/1, item), pattern (value : one/rows), flag (name :
     * fertilize/fallow), attach (id : -1 = aucun), show, resize, delete.
     */
    static void edit(ServerPlayer player, CompoundTag t) {
        if (!(player.level() instanceof ServerLevel level)) {
            return;
        }
        ParcelData d = ParcelData.get(level);
        Parcel q = d.get(t.getInt("id"));
        if (q == null || !canUse(player, level, q)) {
            return;
        }
        switch (t.getString("op")) {
            case "rename" -> q.name = t.getString("name").strip().substring(0, Math.min(32, t.getString("name").strip().length()));
            case "height" -> JobService.heights(level, q, t);
            case "crop" -> {
                Item it = BuiltInRegistries.ITEM.get(ResourceLocation.tryParse(t.getString("item")));
                if (q.type() == ParcelType.FIELD && FarmActivity.isSeed(it)) {
                    q.settings.putString(t.getInt("slot") == 1 ? "crop2" : "crop", BuiltInRegistries.ITEM.getKey(it).toString());
                }
            }
            case "pattern" -> {
                if (q.type() == ParcelType.FIELD) {
                    q.settings.putString("pattern", "rows".equals(t.getString("value")) ? "rows" : "one");
                }
            }
            case "flag" -> {
                String f = t.getString("name");
                if (FLAGS.getOrDefault(q.type(), Set.of()).contains(f)) {
                    q.settings.putBoolean(f, !q.settings.getBoolean(f));
                }
            }
            case "species" -> {
                //1.1.0 (lot 12) : Bosquet : une essence a abattre (aucune cochee = toutes)
                Item it = BuiltInRegistries.ITEM.get(ResourceLocation.tryParse(t.getString("item")));
                if (q.type() == ParcelType.GROVE && it.builtInRegistryHolder().is(net.minecraft.tags.ItemTags.SAPLINGS)) {
                    String id = BuiltInRegistries.ITEM.getKey(it).toString();
                    ListTag fell = q.settings.getList("fell", net.minecraft.nbt.Tag.TAG_STRING);
                    boolean found = false;
                    for (int i = 0; i < fell.size(); i++) {
                        if (fell.getString(i).equals(id)) {
                            fell.remove(i);
                            found = true;
                            break;
                        }
                    }
                    if (!found) {
                        fell.add(net.minecraft.nbt.StringTag.valueOf(id));
                    }
                    q.settings.put("fell", fell);
                }
            }
            case "plant" -> {
                //Bosquet : pousse du reboisement (vide = n'importe laquelle)
                String id = t.getString("item");
                Item it = id.isEmpty() ? net.minecraft.world.item.Items.AIR : BuiltInRegistries.ITEM.get(ResourceLocation.tryParse(id));
                if (q.type() == ParcelType.GROVE && (id.isEmpty() || it.builtInRegistryHolder().is(net.minecraft.tags.ItemTags.SAPLINGS))) {
                    q.settings.putString("plant", id.isEmpty() ? "" : BuiltInRegistries.ITEM.getKey(it).toString());
                }
            }
            case "depth" -> {
                //Puits : fond du puits de la Mine
                Parcel mine = d.get(q.attached);
                if (q.type() == ParcelType.SHAFT && mine != null && mine.jobBlock() != null && level.getBlockEntity(mine.jobBlock()) instanceof JobTile jt) {
                    int top = mine.base - 2;
                    jt.depth = Math.max(fr.pioneers.society.village.job.MineActivity.MIN_DEPTH, Math.min(top,
                          t.contains("value") ? t.getInt("value") : jt.depth + t.getInt("delta")));
                    jt.setChanged();
                }
            }
            case "attach" -> attach(d, q, t.getInt("to"));
            case "show" -> {
                highlight(player, q);
                return;
            }
            case "resize" -> {
                if (!resize(player, q)) {
                    return;
                }
            }
            case "delete" -> {
                d.remove(q);
                d.setDirty();
                player.displayClientMessage(Component.translatable("parcel.pioneers.msg.removed"), true);
                SurveyorCordItem.push(level, player);
                return;
            }
            default -> {
                return;
            }
        }
        d.setDirty();
        push(player, level, q);
        SurveyorCordItem.push(level, player);
    }

    /** 1.1.0 (lot 12) : reglages a cocher de chaque type de parcelle (valeur par defaut : decoche). */
    static final java.util.Map<ParcelType, Set<String>> FLAGS = java.util.Map.of(
          ParcelType.FIELD, Set.of("fertilize", "fallow", "compost", "dry"),
          ParcelType.GROVE, Set.of("no_replant", "no_reforest", "leaves"),
          ParcelType.FISHERY, Set.of("no_rod", "no_traps"),
          ParcelType.QUARRY, Set.of("no_stairs", "no_light"));

    /** Rattache a la main (le rattachement automatique le respecte) ; -1 = la detacher. */
    static void attach(ParcelData d, Parcel q, int to) {
        if (!q.type().work()) {
            return;
        }
        if (to < 0) {
            q.attached = -1;
            q.pinned = true;
            return;
        }
        Parcel b = d.get(to);
        Set<String> ok = ParcelLogic.ACCEPTS.getOrDefault(q.type(), Set.of());
        if (b != null && b.village.equals(q.village) && b.jobId() != null && ok.contains(b.jobId())) {
            q.attached = b.id;
            q.pinned = true;
        }
    }

    /** 1.1.0 (lot 18) : agrandit la parcelle jusqu'a ce bloc (sol et hauteur) et dit le resultat. */
    public static boolean growTo(ServerPlayer player, ServerLevel level, PlayerVillages.Village v, Parcel q, BlockPos to) {
        ParcelLogic.Drawn r = ParcelLogic.reshape(level, v, q, Math.min(q.x0, to.getX()), Math.min(q.z0, to.getZ()), Math.max(q.x1, to.getX()),
              Math.max(q.z1, to.getZ()), q.base, player.getUUID(), java.util.List.of());
        if (r.parcel() != null) {
            if (to.getY() < q.y0 || to.getY() > q.y1) {
                q.y0 = Math.min(q.y0, to.getY());
                q.y1 = Math.max(q.y1, to.getY());
                q.sized = true;
            }
            ParcelLogic.settle(level, ParcelData.get(level), q);
        }
        SurveyorCordItem.report(level, player, v, r);
        return r.parcel() != null;
    }

    /** Contour de la parcelle montre 30 s au joueur (meme sans Cordeau en main). */
    public static void highlight(ServerPlayer player, Parcel q) {
        CompoundTag c = new CompoundTag();
        c.putIntArray("box", new int[]{q.x0, q.y0, q.z0, q.x1, q.y1, q.z1});
        c.putInt("color", q.type().color);
        c.putInt("ticks", 600);
        RpNet.send(player, RpActions.HIGHLIGHT, c);
    }

    /** Arme le Cordeau en main : ses deux prochains coins redessinent cette parcelle. Faux sans Cordeau en main. */
    static boolean resize(ServerPlayer player, Parcel q) {
        ItemStack s = player.getMainHandItem().is(HallBlocks.SURVEYOR_CORD.get()) ? player.getMainHandItem() : player.getOffhandItem();
        if (!s.is(HallBlocks.SURVEYOR_CORD.get())) {
            player.displayClientMessage(Component.translatable("parcel.pioneers.msg.resize_cord"), true);
            return false;
        }
        s.getOrCreateTag().putInt(SurveyorCordItem.RESIZE, q.id);
        s.removeTagKey("corner");
        player.displayClientMessage(Component.translatable("parcel.pioneers.msg.resize_start"), true);
        return true;
    }

    /** Parcelle qui contient ce bloc (Maj + clic droit au Cordeau, clic droit sur un bloc de zone), ou null. */
    @Nullable
    public static Parcel at(ServerLevel level, BlockPos pos) {
        return ParcelData.get(level).at(pos);
    }

    static AABB box(Parcel q) {
        return q.box();
    }
}
