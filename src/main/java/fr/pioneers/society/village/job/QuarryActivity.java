package fr.pioneers.society.village.job;

import fr.pioneers.society.village.parcel.Parcel;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 1.1.0 (lot 3) : l'Atelier du carrier et ses Carrieres. Il extrait couche par couche, du haut de la parcelle vers le bas, en gradins : sous
 * le sol, chaque couche est plus etroite d'un bloc de chaque cote (un escalier ou l'on marche). Il ne touche qu'a la roche naturelle, la
 * terre, le sable, le gravier et l'argile (jamais une buche ni un bloc-entite). Un produit decoche (ou a son « garder N ») est
 * extrait mais pas garde. Lot 12 (ecran de la Carriere) : gradins ou parois droites, torches du stockage sur les gradins (tous les 6 blocs),
 * minerais extraits et gardes si le produit « Minerai » est coche (sinon laisses en place).
 */
public final class QuarryActivity implements Activity {

    static final QuarryActivity INSTANCE = new QuarryActivity();
    static final int SCAN = 1024, DIG = 40;

    private QuarryActivity() {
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
        if (!c.tile.canStore(c.level, new ItemStack(Items.COBBLESTONE, 16))) {
            c.status = "storage_full";
            return null;
        }
        boolean any = false;
        for (JobKind.Product p : c.kind.products) {
            any |= c.tile.wants(c.level, p);
        }
        if (!any) {
            c.status = "enough";
            return null;
        }
        Parcel p = c.works.get(Math.floorMod(c.tile.cursor2, c.works.size()));
        boolean stairs = !p.settings.getBoolean("no_stairs");
        JobKind.Product ore = c.kind.product("ore");
        boolean ores = ore != null && c.tile.on(ore.id);
        for (int tries = 0; tries < SCAN; tries++) {
            int top = Math.min(p.y1, p.base + 20);
            int layer = top - c.tile.cursor / (p.width() * p.depth());
            if (layer < p.y0) {
                //carriere epuisee : parcelle suivante
                c.tile.cursor = 0;
                c.tile.cursor2++;
                c.status = "quarry_done";
                return null;
            }
            int d = stairs ? Math.max(0, p.base - 1 - layer) : 0;
            int x0 = p.x0 + d, x1 = p.x1 - d, z0 = p.z0 + d, z1 = p.z1 - d;
            if (x0 > x1 || z0 > z1) {
                c.tile.cursor = 0;
                c.tile.cursor2++;
                c.status = "quarry_done";
                return null;
            }
            int cell = c.tile.cursor % (p.width() * p.depth());
            int x = p.x0 + cell % p.width(), z = p.z0 + cell / p.width();
            c.tile.cursor++;
            if (x < x0 || x > x1 || z < z0 || z > z1) {
                continue;
            }
            BlockPos at = new BlockPos(x, layer, z);
            BlockState st = c.level.getBlockState(at);
            if ((diggable(st) || ores && st.is(net.minecraftforge.common.Tags.Blocks.ORES) && !st.is(net.minecraftforge.common.Tags.Blocks.ORES_REDSTONE)) && !c.tile.skipped(at, c.now()) && !st.hasBlockEntity()) {
                c.tile.cursor--;
                //gradin : la case du bord d'une couche sous le sol reste le sol de la marche (torche possible)
                boolean step = stairs && layer < p.base - 1 && (x == x0 || x == x1 || z == z0 || z == z1);
                boolean torch = step && !p.settings.getBoolean("no_light") && Math.floorMod(x + z, 6) == 0;
                return new Task(at, JobLevels.ticks(DIG, c.level()), x2 -> dig(x2, torch));
            }
        }
        c.status = "nothing";
        return null;
    }

    static boolean diggable(BlockState s) {
        return s.is(BlockTags.BASE_STONE_OVERWORLD) || s.is(BlockTags.DIRT) || s.is(BlockTags.SAND) || s.is(Blocks.GRAVEL) || s.is(Blocks.CLAY)
               || s.is(Blocks.COBBLESTONE) || s.is(Blocks.COBBLED_DEEPSLATE) || s.is(Blocks.SANDSTONE) || s.is(Blocks.FARMLAND)
               || s.is(Blocks.DIRT_PATH);
    }

    static void dig(Ctx c, boolean torch) {
        BlockState s = c.level.getBlockState(c.target);
        if (!diggable(s) && !s.is(net.minecraftforge.common.Tags.Blocks.ORES)) {
            return;
        }
        ItemStack pick = c.tile.tool.getStackInSlot(0).copy();
        for (ItemStack d : Block.getDrops(s, c.level, c.target, null, c.h, pick)) {
            boolean keep = false;
            for (JobKind.Product p : c.kind.products) {
                if (p.match.test(d) && c.tile.wants(c.level, p)) {
                    keep = true;
                }
            }
            if (keep) {
                c.produce(d);
            }
        }
        c.level.destroyBlock(c.target, false, c.h);
        c.tile.wear(c.level, c.level.random);
        c.tile.addXp(1);
        //1.1.0 (lot 12) : une torche du stockage sur la marche (contre les monstres de la carriere)
        if (torch && c.level.getBlockState(c.target).isAir()
            && c.level.getBlockState(c.target.below()).isFaceSturdy(c.level, c.target.below(), net.minecraft.core.Direction.UP)) {
            ItemStack t = c.tile.take(c.level, x -> x.is(Items.TORCH), 1);
            if (!t.isEmpty()) {
                c.level.setBlock(c.target, Blocks.TORCH.defaultBlockState(), 3);
            }
        }
    }
}
