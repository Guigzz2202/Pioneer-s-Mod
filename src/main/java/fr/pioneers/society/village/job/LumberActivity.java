package fr.pioneers.society.village.job;

import fr.pioneers.society.village.parcel.Parcel;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 1.1.0 (lot 3) : la Cabane du bucheron et ses Bosquets. Un arbre mur (un tronc pose sur la terre, 4 buches au moins, des feuilles en
 * haut) est abattu d'un geste : buches, puis feuillage (pousses, batons, pommes), tout au stockage ; la souche est replantee avec une
 * pousse de son essence (ou une autre). Sans arbre mur, il plante les pousses du stockage sur une grille de 4 blocs.
 * Lot 12 (ecran du Bosquet) : essences a abattre (aucune cochee = toutes), replanter la souche, reboiser la grille (essence choisie ou
 * n'importe laquelle), feuillage aux cisailles du stockage (blocs de feuilles), arbres 2 x 2 (sapin geant, jungle, chene noir : 4 pousses
 * replantees ; le chene noir se reboise par carres de 4).
 */
public final class LumberActivity implements Activity {

    static final LumberActivity INSTANCE = new LumberActivity();
    static final int SCAN = 48, MAX_LOGS = 160, MAX_LEAVES = 320, FELL = 120, PLANT = 30;

    private LumberActivity() {
    }

    @Override
    public @Nullable Task next(Ctx c) {
        if (c.works.isEmpty()) {
            c.status = "no_work_parcel";
            return null;
        }
        if (!c.tile.hasTool()) {
            c.status = "no_tool";
            return null;
        }
        if (!c.tile.canStore(c.level, new ItemStack(Items.OAK_LOG, 16))) {
            c.status = "storage_full";
            return null;
        }
        boolean wantLogs = c.tile.wants(c.level, c.kind.product("logs"));
        boolean reforest = false;
        for (Parcel p : c.works) {
            reforest |= !p.settings.getBoolean("no_reforest");
        }
        //curseur : une parcelle de travail, puis ses colonnes
        int total = 0;
        for (Parcel p : c.works) {
            total += p.width() * p.depth();
        }
        if (wantLogs) {
            for (int i = 0; i < SCAN && total > 0; i++) {
                int idx = Math.floorMod(c.tile.cursor++, total);
                BlockPos col = column(c.works, idx);
                Parcel p = owner(c.works, col);
                BlockPos base = treeBase(c.level, p, col);
                if (base != null && !c.tile.skipped(base, c.now()) && allowed(p, c.level.getBlockState(base))) {
                    return new Task(base, JobLevels.ticks(FELL, c.level()), LumberActivity::fell);
                }
            }
        }
        //plantation sur la grille (une case sur 4 dans chaque sens ; carres de 2 x 2 tous les 5 pour le chene noir)
        boolean spot = false;
        if (reforest) {
            for (Parcel p : c.works) {
                if (p.settings.getBoolean("no_reforest")) {
                    continue;
                }
                java.util.function.Predicate<ItemStack> want = saplingFilter(p);
                boolean big = bigOnly(p);
                int step = big ? 5 : 4;
                for (int x = p.x0 + 1; x <= p.x1 - (big ? 2 : 1); x += step) {
                    for (int z = p.z0 + 1; z <= p.z1 - (big ? 2 : 1); z += step) {
                        BlockPos g = ground(c.level, p, x, z);
                        if (g == null || c.tile.skipped(g, c.now())) {
                            continue;
                        }
                        if (big && (ground(c.level, p, x + 1, z) == null || ground(c.level, p, x, z + 1) == null || ground(c.level, p, x + 1, z + 1) == null)) {
                            continue;
                        }
                        spot = true;
                        if (c.tile.count(c.level, want) >= (big ? 4 : 1)) {
                            return new Task(g, JobLevels.ticks(PLANT, c.level()), x2 -> plant(x2, want, big));
                        }
                    }
                }
            }
        }
        c.status = spot ? "no_sapling" : wantLogs ? "nothing" : "enough";
        return null;
    }

    // ------------------------------------------------------------------ 1.1.0 (lot 12) : reglages du Bosquet

    /** Pousse d'une essence d'apres sa buche ({@code <bois>_sapling}, ou {@code <bois>_propagule} pour le paletuvier), ou null. */
    @Nullable
    public static Item saplingFor(BlockState log) {
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(log.getBlock());
        String wood = id.getPath().replace("stripped_", "").replace("_log", "").replace("_wood", "");
        for (String suffix : new String[]{"_sapling", "_propagule"}) {
            Item it = BuiltInRegistries.ITEM.get(new ResourceLocation(id.getNamespace(), wood + suffix));
            if (it != Items.AIR) {
                return it;
            }
        }
        return null;
    }

    /** L'essence de cet arbre est-elle a abattre (liste « fell » du Bosquet ; vide = toutes) ? */
    static boolean allowed(Parcel p, BlockState log) {
        net.minecraft.nbt.ListTag fell = p.settings.getList("fell", net.minecraft.nbt.Tag.TAG_STRING);
        if (fell.isEmpty()) {
            return true;
        }
        Item sap = saplingFor(log);
        String id = sap == null ? "" : BuiltInRegistries.ITEM.getKey(sap).toString();
        for (int i = 0; i < fell.size(); i++) {
            if (fell.getString(i).equals(id)) {
                return true;
            }
        }
        return false;
    }

    /** Pousses a planter au reboisement : l'essence choisie (« plant »), sinon n'importe quelle pousse. */
    static java.util.function.Predicate<ItemStack> saplingFilter(Parcel p) {
        String id = p.settings.getString("plant");
        Item it = id.isEmpty() ? Items.AIR : BuiltInRegistries.ITEM.get(ResourceLocation.tryParse(id));
        if (it == Items.AIR) {
            return s -> s.is(ItemTags.SAPLINGS) && s.getItem() instanceof BlockItem && !s.is(Items.DARK_OAK_SAPLING);
        }
        return s -> s.is(it);
    }

    /** Le reboisement plante du chene noir (il ne pousse qu'en carre de 4). */
    static boolean bigOnly(Parcel p) {
        return "minecraft:dark_oak_sapling".equals(p.settings.getString("plant"));
    }

    static BlockPos column(List<Parcel> works, int idx) {
        for (Parcel p : works) {
            int n = p.width() * p.depth();
            if (idx < n) {
                return new BlockPos(p.x0 + idx % p.width(), p.base, p.z0 + idx / p.width());
            }
            idx -= n;
        }
        return works.get(0).center();
    }

    static Parcel owner(List<Parcel> works, BlockPos col) {
        for (Parcel p : works) {
            if (p.containsXZ(col)) {
                return p;
            }
        }
        return works.get(0);
    }

    /** Pied d'un arbre mur dans cette colonne (buche sur terre, 4 buches de haut, feuilles au sommet), ou null. */
    @Nullable
    public static BlockPos treeBase(ServerLevel level, Parcel p, BlockPos col) {
        for (int y = Math.max(p.y0, p.base - 3); y <= Math.min(p.y1, p.base + 4); y++) {
            BlockPos at = new BlockPos(col.getX(), y, col.getZ());
            if (level.getBlockState(at).is(BlockTags.LOGS) && level.getBlockState(at.below()).is(BlockTags.DIRT)) {
                int h = 0;
                BlockPos top = at;
                while (h < 32 && level.getBlockState(top.above()).is(BlockTags.LOGS)) {
                    top = top.above();
                    h++;
                }
                if (h < 3) {
                    return null;
                }
                for (BlockPos q : BlockPos.betweenClosed(top.offset(-2, -1, -2), top.offset(2, 2, 2))) {
                    BlockState s = level.getBlockState(q);
                    if (s.is(BlockTags.LEAVES) && !s.getValue(LeavesBlock.PERSISTENT)) {
                        return at.immutable();
                    }
                }
                return null;
            }
        }
        return null;
    }

    /** Case libre de la grille : terre au sol, air au-dessus (pas de pousse ni d'arbre deja la). */
    @Nullable
    static BlockPos ground(ServerLevel level, Parcel p, int x, int z) {
        for (int y = Math.min(p.y1 - 1, p.base + 4); y >= Math.max(p.y0, p.base - 3); y--) {
            BlockPos at = new BlockPos(x, y, z);
            BlockState s = level.getBlockState(at);
            if (s.isAir()) {
                continue;
            }
            if (s.is(BlockTags.DIRT) && level.getBlockState(at.above()).isAir() && level.getBlockState(at.above(2)).isAir()) {
                for (BlockPos q : BlockPos.betweenClosed(at.offset(-1, 1, -1), at.offset(1, 1, 1))) {
                    BlockState n = level.getBlockState(q);
                    if (n.is(BlockTags.SAPLINGS) || n.is(BlockTags.LOGS)) {
                        return null;
                    }
                }
                return at.above().immutable();
            }
            return null;
        }
        return null;
    }

    /** Abat l'arbre dont {@code base} est le pied. */
    static void fell(Ctx c) {
        BlockPos base = c.target;
        if (base == null || !c.level.getBlockState(base).is(BlockTags.LOGS)) {
            return;
        }
        ServerLevel level = c.level;
        Parcel grove = owner(c.works, base);
        BlockState trunk = level.getBlockState(base);
        ItemStack axe = c.tile.tool.getStackInSlot(0).copy();
        //1.1.0 (lot 12) : tronc de 2 x 2 (les quatre pieds a replanter)
        List<BlockPos> feet = feet(level, base);
        //buches reliees (26 voisins) dans le bosquet
        List<BlockPos> logs = new ArrayList<>();
        Set<BlockPos> seen = new HashSet<>();
        ArrayDeque<BlockPos> q = new ArrayDeque<>();
        q.add(base);
        seen.add(base);
        while (!q.isEmpty() && logs.size() < MAX_LOGS) {
            BlockPos at = q.poll();
            logs.add(at);
            for (BlockPos n : BlockPos.betweenClosed(at.offset(-1, 0, -1), at.offset(1, 1, 1))) {
                if (!seen.contains(n) && n.getY() >= base.getY() && grove.containsXZ(n) && level.getBlockState(n).is(BlockTags.LOGS)) {
                    BlockPos im = n.immutable();
                    seen.add(im);
                    q.add(im);
                }
            }
        }
        //feuillage naturel autour des buches (3 blocs au plus du bosquet)
        List<BlockPos> leaves = new ArrayList<>();
        for (BlockPos l : logs) {
            for (BlockPos n : BlockPos.betweenClosed(l.offset(-1, -1, -1), l.offset(1, 1, 1))) {
                if (!seen.contains(n)) {
                    BlockState s = level.getBlockState(n);
                    if (s.is(BlockTags.LEAVES) && !s.getValue(LeavesBlock.PERSISTENT)) {
                        BlockPos im = n.immutable();
                        seen.add(im);
                        q.add(im);
                    }
                }
            }
        }
        while (!q.isEmpty() && leaves.size() < MAX_LEAVES) {
            BlockPos at = q.poll();
            leaves.add(at);
            if (leaves.size() >= MAX_LEAVES) {
                break;
            }
            for (BlockPos n : BlockPos.betweenClosed(at.offset(-1, -1, -1), at.offset(1, 1, 1))) {
                if (!seen.contains(n) && n.closerThan(base, 8) && Math.abs(n.getX() - base.getX()) <= 6 && Math.abs(n.getZ() - base.getZ()) <= 6) {
                    BlockState s = level.getBlockState(n);
                    if (s.is(BlockTags.LEAVES) && !s.getValue(LeavesBlock.PERSISTENT)) {
                        BlockPos im = n.immutable();
                        seen.add(im);
                        q.add(im);
                    }
                }
            }
        }
        for (BlockPos l : logs) {
            BlockState s = level.getBlockState(l);
            for (ItemStack d : Block.getDrops(s, level, l, null, c.h, axe)) {
                d.setCount(c.bonus(d.getCount()));
                c.produce(d);
            }
            level.setBlock(l, Blocks.AIR.defaultBlockState(), 3);
            c.tile.wear(level, level.random);
            c.tile.addXp(1);
        }
        //feuillage : aux cisailles du stockage si le Bosquet le demande (blocs de feuilles), sinon ce qui tombe (pousses, batons, pommes)
        ItemStack shears = grove.settings.getBoolean("leaves") && !leaves.isEmpty() ? c.tile.take(level, s -> s.is(Items.SHEARS), 1) : ItemStack.EMPTY;
        for (BlockPos l : leaves) {
            BlockState s = level.getBlockState(l);
            for (ItemStack d : shears.isEmpty() ? Block.getDrops(s, level, l, null) : Block.getDrops(s, level, l, null, c.h, shears)) {
                c.produce(d);
            }
            level.setBlock(l, Blocks.AIR.defaultBlockState(), 3);
        }
        if (!shears.isEmpty()) {
            if (shears.hurt(1, level.random, null)) {
                shears = ItemStack.EMPTY;
            }
            c.store(shears);
        }
        level.levelEvent(2001, base, Block.getId(trunk));
        if (grove.settings.getBoolean("no_replant")) {
            return;
        }
        //replanter la souche (les quatre pieds d'un arbre de 2 x 2) : pousse de la meme essence, sinon n'importe laquelle (arbre simple)
        if (feet.size() == 4) {
            if (c.tile.count(level, s -> s.getItem() instanceof BlockItem bi && sameWood(trunk, bi.getBlock())) >= 4) {
                for (BlockPos f : feet) {
                    ItemStack sap = c.tile.take(level, s -> s.getItem() instanceof BlockItem bi && sameWood(trunk, bi.getBlock()), 1);
                    if (sap.getItem() instanceof BlockItem bi && bi.getBlock().defaultBlockState().canSurvive(level, f)) {
                        level.setBlock(f, bi.getBlock().defaultBlockState(), 3);
                    } else {
                        c.store(sap);
                    }
                }
            }
            return;
        }
        ItemStack sapling = c.tile.take(level, s -> s.getItem() instanceof BlockItem bi && sameWood(trunk, bi.getBlock()), 1);
        if (sapling.isEmpty()) {
            sapling = c.tile.take(level, s -> s.is(ItemTags.SAPLINGS) && s.getItem() instanceof BlockItem && !s.is(Items.DARK_OAK_SAPLING), 1);
        }
        if (!sapling.isEmpty() && sapling.getItem() instanceof BlockItem bi) {
            BlockState st = bi.getBlock().defaultBlockState();
            if (st.canSurvive(level, base)) {
                level.setBlock(base, st, 3);
            } else {
                c.store(sapling);
            }
        }
    }

    /** Pieds d'un tronc de 2 x 2 dont {@code base} est un pied (les quatre, a la meme hauteur, sur la terre), sinon une liste vide. */
    static List<BlockPos> feet(ServerLevel level, BlockPos base) {
        int[][] q = {{1, 1}, {1, -1}, {-1, 1}, {-1, -1}};
        for (int[] d : q) {
            BlockPos a = base.offset(d[0], 0, 0), b = base.offset(0, 0, d[1]), ab = base.offset(d[0], 0, d[1]);
            if (foot(level, a) && foot(level, b) && foot(level, ab)) {
                return List.of(base, a, b, ab);
            }
        }
        return List.of();
    }

    private static boolean foot(ServerLevel level, BlockPos p) {
        return level.getBlockState(p).is(BlockTags.LOGS) && level.getBlockState(p.below()).is(BlockTags.DIRT);
    }

    static boolean sameWood(BlockState trunk, Block sapling) {
        ResourceLocation log = BuiltInRegistries.BLOCK.getKey(trunk.getBlock());
        ResourceLocation sap = BuiltInRegistries.BLOCK.getKey(sapling);
        String wood = log.getPath().replace("stripped_", "").replace("_log", "").replace("_wood", "");
        return sap.getNamespace().equals(log.getNamespace()) && sap.getPath().equals(wood + "_sapling");
    }

    /** Plante une pousse du filtre (ou quatre en carre pour le chene noir) sur la case de la grille. */
    static void plant(Ctx c, java.util.function.Predicate<ItemStack> want, boolean big) {
        BlockPos at = c.target;
        if (at == null || !c.level.getBlockState(at).isAir()) {
            return;
        }
        List<BlockPos> spots = big ? List.of(at, at.east(), at.south(), at.east().south()) : List.of(at);
        if (big && c.tile.count(c.level, want) < 4) {
            return;
        }
        for (BlockPos q : spots) {
            if (!c.level.getBlockState(q).isAir()) {
                continue;
            }
            ItemStack sapling = c.tile.take(c.level, want, 1);
            if (sapling.getItem() instanceof BlockItem bi) {
                BlockState st = bi.getBlock().defaultBlockState();
                if (st.canSurvive(c.level, q)) {
                    c.level.setBlock(q, st, 3);
                    continue;
                }
            }
            c.store(sapling);
        }
        c.tile.addXp(1);
    }
}
