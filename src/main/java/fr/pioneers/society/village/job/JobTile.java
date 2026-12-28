package fr.pioneers.society.village.job;

import fr.pioneers.society.habitant.HabitantEntity;
import fr.pioneers.society.village.parcel.Parcel;
import fr.pioneers.society.village.parcel.ParcelData;
import fr.pioneers.society.village.parcel.ParcelType;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemHandlerHelper;
import net.minecraftforge.items.ItemStackHandler;
import org.jetbrains.annotations.NotNull;

/**
 * 1.1.0 (lot 3) : le cerveau d'une activite (specification, Blocs metier) : experience et niveau, habitants affectes, case Outil, produits
 * coches avec leur « garder N », et le stockage = les conteneurs {@code pioneers:habitant_container} de la parcelle du batiment (relus au
 * plus toutes les 5 s, par les blocs-entites des chunks de la parcelle : aucun balayage de blocs).
 */
public class JobTile extends BlockEntity {

    public static final TagKey<Block> CONTAINER = BlockTags.create(new ResourceLocation("pioneers", "habitant_container"));
    /** Parcelles de travail de base (avant les niveaux) : Ferme 4 Champs et 2 Enclos, les autres 2. */
    static final int BASE_WORKS = 2, FARM_FIELDS = 4;

    public int xp;
    public final List<UUID> workers = new ArrayList<>();
    public final Map<UUID, String> names = new HashMap<>();
    /** Produits : id -> {coche (0/1), garder N}. */
    public final Map<String, int[]> products = new LinkedHashMap<>();
    public String status = "";
    /** 1.1.0 (lot 10) : journal et production (ecran du bloc, statistiques du village). */
    public final JobRecords records = new JobRecords();
    /** Cases Outil (lot 20) : rang 0 pour une recolte, une par famille pour un artisan ({@link JobTools}). */
    public final ItemStackHandler tool = new ItemStackHandler(JobTools.FAMILIES.size()) {
        @Override
        public boolean isItemValid(int slot, @NotNull ItemStack stack) {
            JobKind k = kind();
            return k != null && JobTools.fits(k, slot, stack);
        }

        @Override
        public int getSlotLimit(int slot) {
            return 1;
        }

        @Override
        protected void onContentsChanged(int slot) {
            setChanged();
        }
    };

    //memoire de travail (non sauvee) : stockage relu, curseurs de parcours, cibles injoignables
    private final List<BlockPos> storage = new ArrayList<>();
    private long storageAt = Long.MIN_VALUE;
    private boolean storageUnloaded;
    public int cursor, cursor2;
    /** 1.1.0 (lot 5) : commandes du village (Entrepot) : objet, nombre, joueur a qui l'envoyer, deja demandee au reseau. */
    public final List<Order> orders = new ArrayList<>();
    /** 1.1.0 (lot 5) : ce que porte chaque Coursier et ou (memoire de travail : rechargee, sa charge part au depot). */
    public final Map<UUID, List<Carry>> carrying = new HashMap<>();
    /** 1.1.0 (lot 5) : derniere tournee de ramassage par bloc metier (memoire de travail). */
    public final Map<BlockPos, Long> lastPickup = new HashMap<>();

    public static final class Order {
        public final ItemStack proto;
        public int count;
        public final UUID player;
        public boolean requested;

        public Order(ItemStack proto, int count, UUID player) {
            this.proto = proto.copyWithCount(1);
            this.count = count;
            this.player = player;
        }
    }

    /** Une charge du Coursier : pile et destination (bloc metier, ou null = depot a l'entrepot, ou {@code order} = commande). */
    public record Carry(ItemStack stack, @Nullable BlockPos dest, @Nullable Order order) {
    }

    /** 1.1.0 (lot 4) : fond du puits de la Mine (hauteur absolue). */
    public int depth = MineActivity.DEFAULT_DEPTH;
    public final Map<BlockPos, Long> skip = new HashMap<>();
    /**
     * 1.1.0 (lot 13) : reglages du bloc metier : {@code ore} (minerai vise par la Mine, identifiant d'objet), {@code no_answer} (un artisan
     * ne repond pas aux demandes du village), {@code no_fetch} (l'ouvrier bloque ne va pas chercher ce qui manque).
     */
    public final CompoundTag settings = new CompoundTag();
    /** 1.1.0 (lot 13) : commandes « faire N » d'un artisan : recette -> fabrications qui restent a faire. */
    public final Map<String, Integer> make = new LinkedHashMap<>();

    public JobTile(BlockPos pos, BlockState state) {
        super(JobBlocks.JOB_TILE.get(), pos, state);
    }

    @Nullable
    public JobKind kind() {
        return getBlockState().getBlock() instanceof JobBlock b ? b.kind : null;
    }

    public int level() {
        return JobLevels.level(xp);
    }

    public void addXp(int n) {
        int before = level();
        xp += n;
        if (level() > before && level instanceof ServerLevel sl) {
            records.add(sl, "level_up", Component.literal(String.valueOf(level())));
            //1.1.0 (lot 11) : annonce aux gestionnaires du village
            fr.pioneers.society.village.map.VillageNotices.notify(sl.getServer(),
                  fr.pioneers.society.village.hall.PlayerVillages.get(sl.getServer()).at(sl, worldPosition),
                  fr.pioneers.society.village.map.VillageNotices.Kind.LEVEL,
                  Component.translatable("village.pioneers.notice.level", getBlockState().getBlock().getName(), level()));
        }
        setChanged();
    }

    public int[] product(String id) {
        int def = "herd".equals(id) ? 6 : 0;
        //1.1.0 (lot 6) : un produit d'artisan (une recette d'etabli) n'est fait que coche
        JobKind k = kind();
        int on = k != null && k.bench != null ? 0 : 1;
        return products.computeIfAbsent(id, x -> new int[]{on, def});
    }

    /** Lecture sans ecriture (les 300 recettes d'un etabli ne vont pas toutes dans la sauvegarde). */
    public int[] peek(String id) {
        int[] v = products.get(id);
        if (v != null) {
            return v;
        }
        JobKind k = kind();
        //1.1.0 (lot 12) : troupeau voulu d'une espece de l'Enclos (« herd:<espece> ») : 6 par defaut
        return new int[]{k != null && k.bench != null ? 0 : 1, id.startsWith("herd") ? 6 : 0};
    }

    public boolean on(String id) {
        return peek(id)[0] != 0;
    }

    public int keep(String id) {
        return peek(id)[1];
    }

    // ------------------------------------------------------------------ parcelles

    @Nullable
    public Parcel building(ServerLevel level) {
        ParcelData d = ParcelData.get(level);
        Parcel p = d.at(worldPosition);
        //1.1.0 (lot 18) : bloc pose avant le trace de sa parcelle (monde d'avant, plan bati) : il s'y inscrit
        if (p != null && p.blocks.isEmpty() && kind() != null) {
            ParcelData.register(level, worldPosition, kind().id());
        }
        return p != null && worldPosition.equals(p.jobBlock()) ? p : null;
    }

    /** Parcelles de travail rattachees, dans la limite du niveau. */
    public List<Parcel> works(ServerLevel level, Parcel building) {
        JobKind k = kind();
        List<Parcel> out = new ArrayList<>();
        if (k == null) {
            return out;
        }
        //1.1.0 (lot 12) : l'Enclos travaille dans sa propre parcelle
        if (k.selfWork()) {
            if (k.works.contains(building.type())) {
                out.add(building);
            }
            return out;
        }
        int extra = JobLevels.extraWorks(level());
        int fields = 0, other = 0;
        List<Parcel> all = new ArrayList<>(ParcelData.get(level).all());
        all.sort((a, b) -> Integer.compare(a.id, b.id));
        for (Parcel p : all) {
            if (p.attached != building.id || !k.works.contains(p.type())) {
                continue;
            }
            if (k == JobKind.MINE) {
                if (other++ < 1) {
                    out.add(p);
                }
            } else if (k == JobKind.FARM) {
                if (fields++ < FARM_FIELDS + extra) {
                    out.add(p);
                }
            } else if (other++ < BASE_WORKS + extra) {
                out.add(p);
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ stockage

    /** 1.1.0 (lot 18) : un conteneur a change dans la parcelle : le stockage est relu tout de suite (sinon toutes les 5 s). */
    public void rereadStorage() {
        storageAt = Long.MIN_VALUE;
    }

    /** Conteneurs charges de cette parcelle ; un coffre double n'y compte qu'une fois (chaque moitie donne tout son contenu). */
    private void containers(ServerLevel level, Parcel b) {
        for (int cx = b.x0 >> 4; cx <= b.x1 >> 4; cx++) {
            for (int cz = b.z0 >> 4; cz <= b.z1 >> 4; cz++) {
                if (!level.hasChunk(cx, cz)) {
                    storageUnloaded = true;
                    continue;
                }
                LevelChunk ch = level.getChunk(cx, cz);
                for (BlockPos p : ch.getBlockEntities().keySet()) {
                    if (!b.contains(p)) {
                        continue;
                    }
                    BlockState s = level.getBlockState(p);
                    if (s.is(CONTAINER) && !storage.contains(p) && !(s.getBlock() instanceof ChestBlock && s.getValue(ChestBlock.TYPE) != ChestType.SINGLE
                          && storage.contains(p.relative(ChestBlock.getConnectedDirection(s))))) {
                        storage.add(p.immutable());
                    }
                }
            }
        }
    }

    /**
     * 1.1.0 (lot 18) : le conteneur le plus proche pose juste HORS des parcelles de ce metier (8 blocs autour, et au-dessus ou en dessous) :
     * la cause habituelle de « Stockage : aucun ». Null : il n'y en a pas.
     */
    @Nullable
    public BlockPos strayStorage(ServerLevel level) {
        Parcel b = building(level);
        if (b == null) {
            return null;
        }
        ParcelData d = ParcelData.get(level);
        BlockPos best = null;
        for (int cx = b.x0 - 8 >> 4; cx <= b.x1 + 8 >> 4; cx++) {
            for (int cz = b.z0 - 8 >> 4; cz <= b.z1 + 8 >> 4; cz++) {
                if (!level.hasChunk(cx, cz)) {
                    continue;
                }
                for (BlockPos p : level.getChunk(cx, cz).getBlockEntities().keySet()) {
                    if (p.getX() >= b.x0 - 8 && p.getX() <= b.x1 + 8 && p.getZ() >= b.z0 - 8 && p.getZ() <= b.z1 + 8 && p.getY() >= b.y0 - 16
                        && p.getY() <= b.y1 + 16 && level.getBlockState(p).is(CONTAINER) && d.at(p) == null
                        && (best == null || p.distSqr(worldPosition) < best.distSqr(worldPosition))) {
                        best = p.immutable();
                    }
                }
            }
        }
        return best;
    }

    List<IItemHandler> handlers(ServerLevel level) {
        long now = level.getGameTime();
        if (now >= storageAt + 100 || now < storageAt) {
            storageAt = now;
            storage.clear();
            storageUnloaded = false;
            Parcel b = building(level);
            if (b != null) {
                containers(level, b);
                //1.1.0 (lot 18) : un coffre pose dans une parcelle de travail rattachee (au bord du Champ...) sert aussi
                for (Parcel w : works(level, b)) {
                    if (w != b) {
                        containers(level, w);
                    }
                }
                storage.sort((a, c) -> Double.compare(a.distSqr(worldPosition), c.distSqr(worldPosition)));
            }
        }
        List<IItemHandler> out = new ArrayList<>(storage.size());
        for (BlockPos p : storage) {
            BlockEntity be = level.getBlockEntity(p);
            if (be != null) {
                be.getCapability(ForgeCapabilities.ITEM_HANDLER, null).ifPresent(out::add);
            }
        }
        return out;
    }

    /** 1.1.0 (lot 12) : cases du stockage, en lecture (ecrans des parcelles). */
    public List<IItemHandler> handlersView(ServerLevel level) {
        return handlers(level);
    }

    /** Une partie des parcelles n'est pas chargee : l'absence de coffre n'est pas certaine. */
    public boolean storageUnloaded() {
        return storageUnloaded;
    }

    public boolean hasStorage(ServerLevel level) {
        return !handlers(level).isEmpty();
    }

    /** Le stockage peut-il recevoir toute cette pile ? */
    public boolean canStore(ServerLevel level, ItemStack stack) {
        ItemStack rest = stack.copy();
        for (IItemHandler h : handlers(level)) {
            rest = ItemHandlerHelper.insertItemStacked(h, rest, true);
            if (rest.isEmpty()) {
                return true;
            }
        }
        return false;
    }

    /** Range la pile ; rend ce qui n'a pas trouve de place. */
    public ItemStack store(ServerLevel level, ItemStack stack) {
        ItemStack rest = stack;
        for (IItemHandler h : handlers(level)) {
            rest = ItemHandlerHelper.insertItemStacked(h, rest, false);
            if (rest.isEmpty()) {
                break;
            }
        }
        return rest;
    }

    public int count(ServerLevel level, Predicate<ItemStack> match) {
        int n = 0;
        for (IItemHandler h : handlers(level)) {
            for (int i = 0; i < h.getSlots(); i++) {
                ItemStack s = h.getStackInSlot(i);
                if (!s.isEmpty() && match.test(s)) {
                    n += s.getCount();
                }
            }
        }
        return n;
    }

    /** Retire jusqu'a {@code n} objets qui conviennent (une seule sorte : la premiere trouvee). */
    public ItemStack take(ServerLevel level, Predicate<ItemStack> match, int n) {
        ItemStack got = ItemStack.EMPTY;
        for (IItemHandler h : handlers(level)) {
            for (int i = 0; i < h.getSlots() && got.getCount() < n; i++) {
                ItemStack s = h.getStackInSlot(i);
                if (s.isEmpty() || !match.test(s) || (!got.isEmpty() && !ItemStack.isSameItemSameTags(s, got))) {
                    continue;
                }
                ItemStack ex = h.extractItem(i, n - got.getCount(), false);
                if (got.isEmpty()) {
                    got = ex;
                } else {
                    got.grow(ex.getCount());
                }
            }
        }
        return got;
    }

    /** Un produit coche dont le stock n'a pas atteint son « garder N » (0 = sans limite). */
    public boolean wants(ServerLevel level, JobKind.Product p) {
        int[] v = peek(p.id);
        return v[0] != 0 && (v[1] <= 0 || count(level, p.match) < v[1]);
    }

    // ------------------------------------------------------------------ outil

    public boolean hasTool() {
        return !shownTool().isEmpty();
    }

    /** 1.1.0 (lot 20) : l'outil montre dans la main de l'ouvrier : le premier pose. */
    public ItemStack shownTool() {
        for (int i = 0; i < tool.getSlots(); i++) {
            if (!tool.getStackInSlot(i).isEmpty()) {
                return tool.getStackInSlot(i);
            }
        }
        return ItemStack.EMPTY;
    }

    /** Use l'outil d'un geste (le niveau epargne une part des gestes) ; faux s'il n'y a pas d'outil. */
    public boolean wear(ServerLevel level, RandomSource r) {
        return wear(level, r, 0);
    }

    /** 1.1.0 (lot 20) : use l'outil de cette case. */
    public boolean wear(ServerLevel level, RandomSource r, int slot) {
        ItemStack t = tool.getStackInSlot(slot);
        if (t.isEmpty()) {
            return false;
        }
        if (t.isDamageableItem() && r.nextInt(100) >= JobLevels.wearSaved(level())) {
            if (t.hurt(1, r, null)) {
                records.add(level, "tool_broke", t.getHoverName());
                tool.setStackInSlot(slot, ItemStack.EMPTY);
            } else {
                setChanged();
            }
        }
        return true;
    }

    // ------------------------------------------------------------------ habitants

    public int maxWorkers() {
        return JobLevels.workers(level());
    }

    public boolean assign(HabitantEntity h) {
        JobKind k = kind();
        if (k == null || workers.contains(h.getUUID()) || workers.size() >= maxWorkers()) {
            return false;
        }
        workers.add(h.getUUID());
        if (level instanceof ServerLevel sl) {
            h.identity(sl);
        }
        names.put(h.getUUID(), Component.Serializer.toJson(h.getName()));
        if (level instanceof ServerLevel sl) {
            records.add(sl, "hired", h.getName());
        }
        h.data().job = worldPosition.immutable();
        h.data().jobKind = k.id();
        h.syncRole();
        setChanged();
        return true;
    }

    public void release(UUID id) {
        if (workers.remove(id)) {
            String n = names.remove(id);
            if (level instanceof ServerLevel sl) {
                Component c = n == null || n.isEmpty() ? null : Component.Serializer.fromJson(n);
                records.add(sl, "left", c == null ? Component.literal("?") : c);
            }
            setChanged();
        }
    }

    /** Nom d'un ouvrier (enregistre a l'embauche). */
    public Component workerName(UUID id) {
        String n = names.get(id);
        Component c = n == null || n.isEmpty() ? null : Component.Serializer.fromJson(n);
        return c == null ? Component.literal("?") : c;
    }

    public boolean skipped(BlockPos p, long now) {
        Long until = skip.get(p);
        if (until == null) {
            return false;
        }
        if (now >= until) {
            skip.remove(p);
            return false;
        }
        return true;
    }

    // ------------------------------------------------------------------ sauvegarde, menu

    @Override
    protected void saveAdditional(@NotNull CompoundTag tag) {
        super.saveAdditional(tag);
        tag.putInt("xp", xp);
        ListTag w = new ListTag();
        for (UUID u : workers) {
            CompoundTag c = new CompoundTag();
            c.putUUID("id", u);
            c.putString("name", names.getOrDefault(u, ""));
            w.add(c);
        }
        tag.put("workers", w);
        CompoundTag p = new CompoundTag();
        for (Map.Entry<String, int[]> e : products.entrySet()) {
            p.putIntArray(e.getKey(), e.getValue());
        }
        tag.put("products", p);
        tag.put("tool", tool.serializeNBT());
        tag.putString("status", status);
        tag.put("records", records.save());
        if (!carrying.isEmpty()) {
            //1.1.0 (lot 5) : charges des Coursiers (rien ne se perd au rechargement)
            ListTag cs = new ListTag();
            for (Map.Entry<UUID, List<Carry>> e : carrying.entrySet()) {
                for (Carry x : e.getValue()) {
                    CompoundTag c = new CompoundTag();
                    c.putUUID("courier", e.getKey());
                    c.put("item", x.stack().save(new CompoundTag()));
                    if (x.dest() != null) {
                        c.put("dest", NbtUtils.writeBlockPos(x.dest()));
                    }
                    if (x.order() != null) {
                        c.putUUID("player", x.order().player);
                    }
                    cs.add(c);
                }
            }
            tag.put("carrying", cs);
        }
        if (!orders.isEmpty()) {
            ListTag os = new ListTag();
            for (Order o : orders) {
                CompoundTag c = new CompoundTag();
                c.put("item", o.proto.save(new CompoundTag()));
                c.putInt("count", o.count);
                c.putUUID("player", o.player);
                c.putBoolean("requested", o.requested);
                os.add(c);
            }
            tag.put("orders", os);
        }
        if (!settings.isEmpty()) {
            tag.put("settings", settings.copy());
        }
        if (!make.isEmpty()) {
            CompoundTag m = new CompoundTag();
            make.forEach(m::putInt);
            tag.put("make", m);
        }
        //1.1.0 (lot 4) : la Mine garde sa position de creusement (une seule position sauvee)
        if (kind() == JobKind.MINE) {
            tag.putInt("cursor", cursor);
            tag.putInt("cursor2", cursor2);
            tag.putInt("depth", depth);
        }
    }

    @Override
    public void load(@NotNull CompoundTag tag) {
        super.load(tag);
        xp = tag.getInt("xp");
        workers.clear();
        names.clear();
        for (Tag x : tag.getList("workers", Tag.TAG_COMPOUND)) {
            CompoundTag c = (CompoundTag) x;
            if (c.hasUUID("id")) {
                workers.add(c.getUUID("id"));
                names.put(c.getUUID("id"), c.getString("name"));
            }
        }
        products.clear();
        CompoundTag p = tag.getCompound("products");
        for (String k : p.getAllKeys()) {
            int[] v = p.getIntArray(k);
            if (v.length == 2) {
                products.put(k, v);
            }
        }
        if (tag.contains("tool")) {
            //1.1.0 (lot 20) : un bloc d'avant n'avait qu'une case ; l'outil d'un artisan va a celle de sa famille
            ItemStackHandler old = new ItemStackHandler();
            old.deserializeNBT(tag.getCompound("tool"));
            JobKind k = kind();
            for (int i = 0; i < tool.getSlots(); i++) {
                tool.setStackInSlot(i, ItemStack.EMPTY);
            }
            for (int i = 0; i < old.getSlots(); i++) {
                ItemStack s = old.getStackInSlot(i);
                for (int n = 0; n < tool.getSlots() && !s.isEmpty(); n++) {
                    int to = (i + n) % tool.getSlots();
                    if (k == null || k.bench == null || JobTools.fits(k, to, s)) {
                        tool.setStackInSlot(to, s);
                        break;
                    }
                }
            }
        }
        status = tag.getString("status");
        records.load(tag.getCompound("records"));
        carrying.clear();
        for (Tag x : tag.getList("carrying", Tag.TAG_COMPOUND)) {
            CompoundTag c = (CompoundTag) x;
            ItemStack it = ItemStack.of(c.getCompound("item"));
            if (!it.isEmpty() && c.hasUUID("courier")) {
                Order o = c.hasUUID("player") ? new Order(it, it.getCount(), c.getUUID("player")) : null;
                carrying.computeIfAbsent(c.getUUID("courier"), k -> new ArrayList<>())
                      .add(new Carry(it, c.contains("dest") ? NbtUtils.readBlockPos(c.getCompound("dest")) : null, o));
            }
        }
        orders.clear();
        for (Tag x : tag.getList("orders", Tag.TAG_COMPOUND)) {
            CompoundTag c = (CompoundTag) x;
            ItemStack it = ItemStack.of(c.getCompound("item"));
            if (!it.isEmpty() && c.hasUUID("player")) {
                Order o = new Order(it, c.getInt("count"), c.getUUID("player"));
                o.requested = c.getBoolean("requested");
                orders.add(o);
            }
        }
        for (String k : settings.getAllKeys().toArray(new String[0])) {
            settings.remove(k);
        }
        CompoundTag st = tag.getCompound("settings");
        for (String k : st.getAllKeys()) {
            Tag v = st.get(k);
            if (v != null) {
                settings.put(k, v.copy());
            }
        }
        make.clear();
        CompoundTag mk = tag.getCompound("make");
        for (String k : mk.getAllKeys()) {
            if (mk.getInt(k) > 0) {
                make.put(k, mk.getInt(k));
            }
        }
        if (tag.contains("depth")) {
            cursor = tag.getInt("cursor");
            cursor2 = tag.getInt("cursor2");
            depth = tag.getInt("depth");
        }
    }

    public @NotNull Component getDisplayName() {
        return getBlockState().getBlock().getName();
    }

    static long chunkKey(BlockPos p) {
        return ChunkPos.asLong(p.getX() >> 4, p.getZ() >> 4);
    }

    static CompoundTag pos(BlockPos p) {
        return NbtUtils.writeBlockPos(p);
    }
}
