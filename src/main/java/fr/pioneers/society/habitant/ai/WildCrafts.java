package fr.pioneers.society.habitant.ai;

import fr.pioneers.core.block.ScanFilter;
import fr.pioneers.society.habitant.HabitantEntity;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 1.1.0 (lot 17) : ZONES IMPLICITES des villages sauvages (ni parcelle ni bloc metier) : autour de son poste vanilla, le Fermier recolte et
 * replante les champs (terres labourees a {@link #FIELD_R} blocs du composteur), le Pecheur peche (eau a {@link #WATER_R} blocs du tonneau),
 * le Carrier taille la roche (a {@link #ROCK_R} blocs du tailleur de pierre). Les gestes ne produisent rien : le village vit, il ne fabrique
 * pas pour le joueur (la recolte du Fermier reste au champ : il replante aussitot).
 * <p>
 * La zone est relevee une fois (liste de cases, {@link #scan}) puis relue a chaque geste : rien n'est balaye a chaque tick.
 */
final class WildCrafts {

    static final int FIELD_R = 12, WATER_R = 8, ROCK_R = 6, MAX = 128;

    enum Craft {
        /** Fermier : recolter une culture mure et la replanter, semer une terre labouree vide. */
        FIELD,
        /** Pecheur : lancer la ligne au bord de l'eau. */
        FISH,
        /** Carrier : tailler une roche (fissures, jamais cassee). */
        STONE;

        ItemStack tool() {
            net.minecraft.world.item.Item it = switch (this) {
                case FIELD -> Items.STONE_HOE;
                case FISH -> Items.FISHING_ROD;
                case STONE -> Items.STONE_PICKAXE;
            };
            //l'outil du mod qui remplace l'outil vanilla (houe et pioche de silex, canne en bambou)
            net.minecraft.world.item.Item mod = fr.pioneers.core.vanilla.VanillaReplacements.replacementOf(it);
            return new ItemStack(mod != null ? mod : it);
        }

        /** Ticks entre deux coups. */
        int stroke(net.minecraft.util.RandomSource r) {
            return switch (this) {
                case FIELD -> 10;
                case FISH -> 80 + r.nextInt(60);
                case STONE -> 7 + r.nextInt(3);
            };
        }

        /** Pause avant la cible suivante. */
        int pause(net.minecraft.util.RandomSource r) {
            return switch (this) {
                case FIELD -> 15 + r.nextInt(20);
                case FISH -> 60 + r.nextInt(80);
                case STONE -> 50 + r.nextInt(50);
            };
        }
    }

    /** Une cible ({@code target}) et la case d'ou faire le geste ({@code stand}). */
    record Spot(BlockPos target, BlockPos stand) {
    }

    private WildCrafts() {
    }

    /** Le geste du metier vanilla de cet habitant, ou null (les autres travaillent a leur poste). */
    @Nullable
    static Craft of(HabitantEntity h) {
        VillagerProfession p = h.getVillagerData().getProfession();
        if (p == VillagerProfession.FARMER) {
            return Craft.FIELD;
        }
        if (p == VillagerProfession.FISHERMAN) {
            return Craft.FISH;
        }
        return p == VillagerProfession.MASON ? Craft.STONE : null;
    }

    /** Releve de la zone autour du poste : terres labourees, eau (surface) ou roche exposee. Au plus {@link #MAX} cases. */
    static List<BlockPos> scan(ServerLevel level, Craft c, BlockPos site) {
        int r = c == Craft.FIELD ? FIELD_R : c == Craft.FISH ? WATER_R : ROCK_R;
        int down = c == Craft.FISH ? 3 : 2, up = c == Craft.STONE ? 2 : 1;
        BlockPos a = site.offset(-r, -down, -r), b = site.offset(r, up, r);
        List<BlockPos> out = new ArrayList<>();
        java.util.function.Predicate<BlockState> what = switch (c) {
            case FIELD -> s -> s.is(Blocks.FARMLAND);
            case FISH -> s -> s.getFluidState().is(FluidTags.WATER);
            case STONE -> WildCrafts::rock;
        };
        if (!ScanFilter.mayContain(level, a, b, what)) {
            return out;
        }
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int y = a.getY(); y <= b.getY() && out.size() < MAX; y++) {
            for (int x = a.getX(); x <= b.getX() && out.size() < MAX; x++) {
                for (int z = a.getZ(); z <= b.getZ() && out.size() < MAX; z++) {
                    m.set(x, y, z);
                    if (!level.isLoaded(m) || !what.test(level.getBlockState(m))) {
                        continue;
                    }
                    //eau : la surface seulement ; roche : une face libre ou se tenir
                    if (c == Craft.FISH && !level.getBlockState(m.above()).isAir()) {
                        continue;
                    }
                    if (c != Craft.FIELD && stand(level, m, c == Craft.FISH ? 1 : 0) == null) {
                        continue;
                    }
                    out.add(m.immutable());
                }
            }
        }
        return out;
    }

    static boolean rock(BlockState s) {
        return s.is(BlockTags.BASE_STONE_OVERWORLD) || s.is(Blocks.COBBLESTONE) || s.is(Blocks.MOSSY_COBBLESTONE) || s.is(Blocks.STONE_BRICKS);
    }

    /**
     * Case seche a cote de {@code p} (pieds et tete dans l'air, sol plein) d'ou travailler ; null s'il n'y en a pas. Au bord de l'eau, la
     * berge peut etre un bloc plus haut ; une roche se taille de cote (meme hauteur : jamais le sol sous ses pieds).
     */
    @Nullable
    static BlockPos stand(ServerLevel level, BlockPos p, int maxUp) {
        for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockPos n = p.relative(d);
            for (int dy = 0; dy <= maxUp; dy++) {
                BlockPos q = n.above(dy);
                if (level.getBlockState(q).isAir() && level.getBlockState(q.above()).isAir()
                    && level.getBlockState(q.below()).isFaceSturdy(level, q.below(), Direction.UP)) {
                    return q;
                }
            }
        }
        return null;
    }

    /** Rayon de la zone d'un geste (blocs autour du poste). */
    static int radius(Craft c) {
        return c == Craft.FIELD ? FIELD_R : c == Craft.FISH ? WATER_R : ROCK_R;
    }

    /**
     * Prochaine cible de la zone, ou null : rien a faire pour l'instant. Le Fermier va a la culture mure (ou la terre vide) la plus proche
     * de lui ; le Pecheur et le Carrier changent de place a chaque fois (a partir de {@code from}).
     */
    @Nullable
    static Spot next(ServerLevel level, Craft c, List<BlockPos> zone, int from, BlockPos near) {
        if (c == Craft.FIELD) {
            BlockPos best = null;
            double d = Double.MAX_VALUE;
            for (BlockPos p : zone) {
                if (!level.isLoaded(p) || p.distSqr(near) >= d) {
                    continue;
                }
                BlockState soil = level.getBlockState(p), above = level.getBlockState(p.above());
                if (soil.is(Blocks.FARMLAND) && (above.isAir() || above.getBlock() instanceof CropBlock crop && crop.isMaxAge(above))) {
                    best = p;
                    d = p.distSqr(near);
                }
            }
            return best == null ? null : new Spot(best.above(), best.above());
        }
        int n = zone.size();
        for (int i = 0; i < n; i++) {
            BlockPos p = zone.get(Math.floorMod(from + i, n));
            if (!level.isLoaded(p)) {
                continue;
            }
            switch (c) {
                case FIELD -> {
                }
                case FISH -> {
                    if (level.getBlockState(p).getFluidState().is(FluidTags.WATER) && level.getBlockState(p.above()).isAir()) {
                        BlockPos s = stand(level, p, 1);
                        if (s != null) {
                            return new Spot(p, s);
                        }
                    }
                }
                case STONE -> {
                    if (rock(level.getBlockState(p))) {
                        BlockPos s = stand(level, p, 0);
                        if (s != null) {
                            return new Spot(p, s);
                        }
                    }
                }
            }
        }
        return null;
    }

    /** Culture semee sur une terre vide : celle qui pousse le plus pres dans la zone, sinon du ble. */
    static Block seed(ServerLevel level, List<BlockPos> zone, BlockPos at) {
        Block best = Blocks.WHEAT;
        double d = Double.MAX_VALUE;
        for (BlockPos p : zone) {
            BlockState s = level.getBlockState(p.above());
            if (s.getBlock() instanceof CropBlock && p.distSqr(at) < d) {
                d = p.distSqr(at);
                best = s.getBlock();
            }
        }
        return best;
    }

    /**
     * Un coup du geste sur la cible ({@code stroke} : coups deja donnes) ; vrai s'il faut continuer sur la meme cible. Le Fermier recolte (la
     * culture mure se casse sans rien laisser tomber et repart de zero) ou seme ; le Pecheur fait des ronds dans l'eau ; le Carrier fissure la
     * roche en dix coups puis la laisse (jamais cassee).
     */
    static boolean act(ServerLevel level, HabitantEntity h, Craft c, Spot spot, int stroke, List<BlockPos> zone) {
        BlockPos t = spot.target();
        switch (c) {
            case FIELD -> {
                BlockState s = level.getBlockState(t);
                if (s.getBlock() instanceof CropBlock crop && crop.isMaxAge(s)) {
                    level.destroyBlock(t, false, h);
                    level.setBlock(t, crop.getStateForAge(0), Block.UPDATE_ALL);
                } else if (s.isAir() && level.getBlockState(t.below()).is(Blocks.FARMLAND)) {
                    level.setBlock(t, seed(level, zone, t).defaultBlockState(), Block.UPDATE_ALL);
                    level.playSound(null, t, SoundEvents.CROP_PLANTED, SoundSource.NEUTRAL, 0.8F, 1.0F);
                }
                return false;
            }
            case FISH -> {
                level.sendParticles(ParticleTypes.FISHING, t.getX() + 0.5, t.getY() + 1.0, t.getZ() + 0.5, 6, 0.25, 0.0, 0.25, 0.02);
                if (h.getRandom().nextBoolean()) {
                    level.playSound(null, t, SoundEvents.FISHING_BOBBER_SPLASH, SoundSource.NEUTRAL, 0.3F, 0.9F + h.getRandom().nextFloat() * 0.2F);
                }
                return stroke < 3 + h.getRandom().nextInt(4);
            }
            case STONE -> {
                if (stroke >= 9) {
                    level.destroyBlockProgress(h.getId(), t, -1);
                    return false;
                }
                level.destroyBlockProgress(h.getId(), t, stroke);
                level.playSound(null, t, SoundEvents.STONE_HIT, SoundSource.NEUTRAL, 0.5F, 0.8F + h.getRandom().nextFloat() * 0.2F);
                return true;
            }
        }
        return false;
    }

    /** Fin du geste avant son terme : les fissures de la roche s'effacent. */
    static void release(ServerLevel level, HabitantEntity h, Craft c, @Nullable Spot spot) {
        if (c == Craft.STONE && spot != null) {
            level.destroyBlockProgress(h.getId(), spot.target(), -1);
        }
    }
}
