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
                if (base != null && !c.tile.skipped(base, c.now())) {
                    return new Task(base, JobLevels.ticks(FELL, c.level()), LumberActivity::fell);
                }
            }
        }
        //plantation sur la grille (une case sur 4 dans chaque sens)
        if (c.tile.count(c.level, s -> s.is(ItemTags.SAPLINGS)) > 0) {
            for (Parcel p : c.works) {
                for (int x = p.x0 + 1; x <= p.x1 - 1; x += 4) {
                    for (int z = p.z0 + 1; z <= p.z1 - 1; z += 4) {
                        BlockPos g = ground(c.level, p, x, z);
                        if (g != null && !c.tile.skipped(g, c.now())) {
                            return new Task(g, JobLevels.ticks(PLANT, c.level()), LumberActivity::plant);
                        }
                    }
                }
            }
        }
        c.status = wantLogs ? "nothing" : "enough";
        return null;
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
    static BlockPos treeBase(ServerLevel level, Parcel p, BlockPos col) {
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
        for (BlockPos l : leaves) {
            BlockState s = level.getBlockState(l);
            for (ItemStack d : Block.getDrops(s, level, l, null)) {
                c.produce(d);
            }
            level.setBlock(l, Blocks.AIR.defaultBlockState(), 3);
        }
        level.levelEvent(2001, base, Block.getId(trunk));
        //replanter la souche : pousse de la meme essence, sinon n'importe laquelle
        ItemStack sapling = c.tile.take(level, s -> s.getItem() instanceof BlockItem bi && sameWood(trunk, bi.getBlock()), 1);
        if (sapling.isEmpty()) {
            sapling = c.tile.take(level, s -> s.is(ItemTags.SAPLINGS) && s.getItem() instanceof BlockItem, 1);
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

    static boolean sameWood(BlockState trunk, Block sapling) {
        ResourceLocation log = BuiltInRegistries.BLOCK.getKey(trunk.getBlock());
        ResourceLocation sap = BuiltInRegistries.BLOCK.getKey(sapling);
        String wood = log.getPath().replace("stripped_", "").replace("_log", "").replace("_wood", "");
        return sap.getNamespace().equals(log.getNamespace()) && sap.getPath().equals(wood + "_sapling");
    }

    static void plant(Ctx c) {
        BlockPos at = c.target;
        if (at == null || !c.level.getBlockState(at).isAir()) {
            return;
        }
        ItemStack sapling = c.tile.take(c.level, s -> s.is(ItemTags.SAPLINGS) && s.getItem() instanceof BlockItem, 1);
        if (sapling.getItem() instanceof BlockItem bi) {
            BlockState st = bi.getBlock().defaultBlockState();
            if (st.canSurvive(c.level, at)) {
                c.level.setBlock(at, st, 3);
            } else {
                c.store(sapling);
            }
        }
    }
}
