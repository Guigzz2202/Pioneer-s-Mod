package fr.pioneers.society.village.job;

import fr.pioneers.society.village.parcel.Parcel;
import fr.pioneers.world.geology.Deposits;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 1.1.0 (lot 4) : la Mine (specification, La mine). Le Poste de mine est le bloc metier de la parcelle Mine ; le Puits (5 x 5 : une
 * ouverture de 3 x 3 et un anneau de paroi) est trace dans la Mine. Phase 1, le creusement, couche par couche : les 9 blocs de l'ouverture
 * (un par geste, tout au stockage), l'anneau colmate de sa propre roche (air, eau, lave), une echelle au milieu de la face nord ; toutes les
 * 4 couches une barriere dans chaque coin de l'ouverture (des etais), une lanterne a la place de l'etai nord-est toutes les 8 couches.
 * Phase 2, au fond regle dans le Poste (-32 par defaut) : un geste de 10 s rend un bloc de roche du fond et, avec une chance de 25 %
 * (+3 par niveau), un minerai brut tire dans la table de sa tranche de profondeur (gisement du mod sous la mine : son minerai, poids 40 ;
 * jamais de redstone). Une seule position sauvee ({@code JobTile.cursor} : couches faites, {@code cursor2} : case de la couche).
 */
public final class MineActivity implements Activity {

    static final MineActivity INSTANCE = new MineActivity();
    static final int SIZE = 5;
    /** 1.1.0 (lot 17) : durees des gestes (creuser, poser, exploiter), lues dans {@code mine.json} ({@link #load}). */
    static int dig = 40, build = 30, exploit = 200;
    /** 1.1.0 (lot 17) : chance de minerai (base et gain par niveau) et poids du gisement du mod sous la mine ({@code mine.json}). */
    static int chanceBase = 25, chancePerLevel = 3, depositWeight = 40;

    /** 1.1.0 (lot 17) : tranche de profondeur de la table de tirage (a partir de {@code fromY}) : minerais, et en plus en montagne. */
    public record Band(int fromY, List<Weighted> ores, List<Weighted> mountains) {
    }

    /** Minerai d'une tranche par son identifiant (resolu au tirage : un objet absent est saute). */
    public record Weighted(String id, int weight) {
    }

    /** Tranches par defaut (objets du mod qui remplacent les minerais vanilla : la Mine rend ce que rendent les minerais casses du monde). */
    static final List<Band> BANDS_DEFAULT = List.of(
          new Band(40, List.of(new Weighted("pioneers:coal", 50), new Weighted("pioneers:raw_copper", 30), new Weighted("pioneers:raw_iron", 20)),
                List.of()),
          new Band(0, List.of(new Weighted("pioneers:raw_iron", 35), new Weighted("pioneers:raw_copper", 25), new Weighted("pioneers:coal", 20),
                new Weighted("pioneers:raw_tin", 15), new Weighted("pioneers:raw_gold", 5)), List.of()),
          new Band(Integer.MIN_VALUE, List.of(new Weighted("pioneers:raw_iron", 30), new Weighted("pioneers:raw_gold", 20),
                new Weighted("pioneers:lapis", 20), new Weighted("pioneers:raw_tin", 15), new Weighted("pioneers:diamond", 5)),
                List.of(new Weighted("pioneers:emerald", 10))));
    static List<Band> bands = BANDS_DEFAULT;

    /**
     * 1.1.0 (lot 17) : lit {@code data/pioneers/village/mine.json} (null : valeurs par defaut) : {@code gesture_ticks} (dig, build, exploit),
     * {@code ore_chance} (base, per_level), {@code deposit_weight}, {@code bands} (from_y decroissants ; la derniere sans from_y = tout le
     * reste ; ores et mountains : [{item, weight}]).
     */
    public static void load(@Nullable com.google.gson.JsonObject o) {
        dig = 40;
        build = 30;
        exploit = 200;
        chanceBase = 25;
        chancePerLevel = 3;
        depositWeight = 40;
        bands = BANDS_DEFAULT;
        if (o == null) {
            return;
        }
        try {
            if (o.has("gesture_ticks")) {
                var g = o.getAsJsonObject("gesture_ticks");
                dig = Math.max(5, g.get("dig").getAsInt());
                build = Math.max(5, g.get("build").getAsInt());
                exploit = Math.max(5, g.get("exploit").getAsInt());
            }
            if (o.has("ore_chance")) {
                var c = o.getAsJsonObject("ore_chance");
                chanceBase = Math.max(0, Math.min(100, c.get("base").getAsInt()));
                chancePerLevel = Math.max(0, Math.min(10, c.get("per_level").getAsInt()));
            }
            if (o.has("deposit_weight")) {
                depositWeight = Math.max(0, o.get("deposit_weight").getAsInt());
            }
            if (o.has("bands")) {
                List<Band> out = new ArrayList<>();
                for (var e : o.getAsJsonArray("bands")) {
                    var b = e.getAsJsonObject();
                    out.add(new Band(b.has("from_y") ? b.get("from_y").getAsInt() : Integer.MIN_VALUE, weights(b, "ores"), weights(b, "mountains")));
                }
                out.sort((x, y) -> Integer.compare(y.fromY(), x.fromY()));
                if (!out.isEmpty() && out.get(out.size() - 1).fromY() == Integer.MIN_VALUE) {
                    bands = List.copyOf(out);
                } else {
                    fr.pioneers.Pioneers.LOGGER.error("mine.json : la derniere tranche doit couvrir tout le reste (sans from_y), tranches par defaut");
                }
            }
        } catch (RuntimeException ex) {
            fr.pioneers.Pioneers.LOGGER.error("mine.json illisible : {}", ex.toString());
        }
    }

    static List<Weighted> weights(com.google.gson.JsonObject b, String key) {
        List<Weighted> out = new ArrayList<>();
        if (b.has(key)) {
            for (var e : b.getAsJsonArray(key)) {
                var w = e.getAsJsonObject();
                out.add(new Weighted(w.get("item").getAsString(), Math.max(0, w.get("weight").getAsInt())));
            }
        }
        return List.copyOf(out);
    }
    /** Fond par defaut et bornes (Poste de mine). */
    public static final int DEFAULT_DEPTH = -32, MIN_DEPTH = -56;

    private MineActivity() {
    }

    public record Ore(Item item, int weight) {
    }

    /** 1.1.0 (lot 13) : poids du minerai vise par le Poste de mine dans la table de sa tranche. */
    public static final int TARGET_WEIGHT = 3;

    /** 1.1.0 (lot 13) : minerai vise par le Poste de mine (reglage {@code ore}), ou null : tous. */
    @Nullable
    public static Item target(JobTile t) {
        String id = t.settings.getString("ore");
        ResourceLocation rl = id.isEmpty() ? null : ResourceLocation.tryParse(id);
        Item i = rl == null ? Items.AIR : BuiltInRegistries.ITEM.get(rl);
        //1.1.0 (lot 17) : un minerai vanilla vise avant (lot 13) se lit comme l'objet du mod qui le remplace
        Item mod = fr.pioneers.core.vanilla.VanillaReplacements.replacementOf(i);
        if (mod != null) {
            i = mod;
        }
        return i == Items.AIR ? null : i;
    }

    /**
     * 1.1.0 (lot 13) : la table de tirage au fond : la tranche de profondeur, le gisement du mod sous la mine (poids 40, jamais de redstone)
     * et le minerai vise (poids ×3).
     */
    public static List<Ore> weighted(ServerLevel level, JobTile tile, Parcel s, int y) {
        List<Ore> t = table(y, level.getBiome(new BlockPos(s.x0 + 2, y, s.z0 + 2)).is(BiomeTags.IS_MOUNTAIN));
        Deposits.Deposit dep = Deposits.at(level, s.x0 >> 4, s.z0 >> 4);
        //1.1.0 (lot 17) : jamais de redstone, ni le minerai de redstone du mod (regle permanente : la redstone ne vient que des foreuses)
        if (dep != null && dep.type().result() != Items.AIR && !BuiltInRegistries.ITEM.getKey(dep.type().result()).getPath().contains("redstone")) {
            t.add(new Ore(dep.type().result(), depositWeight));
        }
        Item target = target(tile);
        if (target != null) {
            for (int i = 0; i < t.size(); i++) {
                if (t.get(i).item() == target) {
                    t.set(i, new Ore(target, t.get(i).weight() * TARGET_WEIGHT));
                }
            }
        }
        return t;
    }

    /** Table de la tranche de profondeur du fond (1.1.0, lot 17 : {@code mine.json}, sinon les valeurs de la specification). */
    public static List<Ore> table(int y, boolean mountains) {
        List<Ore> t = new ArrayList<>();
        for (Band b : bands) {
            if (y >= b.fromY()) {
                add(t, b.ores());
                if (mountains) {
                    add(t, b.mountains());
                }
                break;
            }
        }
        return t;
    }

    static void add(List<Ore> t, List<Weighted> ws) {
        for (Weighted w : ws) {
            ResourceLocation rl = ResourceLocation.tryParse(w.id());
            Item it = rl == null ? Items.AIR : BuiltInRegistries.ITEM.get(rl);
            if (it != Items.AIR && w.weight() > 0) {
                t.add(new Ore(it, w.weight()));
            }
        }
    }

    /** 1.1.0 (lot 17) : tous les minerais que la Mine peut rendre (toutes tranches, montagne comprise ; page JEI des metiers). */
    public static List<Item> allOres() {
        List<Item> out = new ArrayList<>();
        for (Band b : bands) {
            for (Ore o : table(b.fromY(), true)) {
                if (!out.contains(o.item())) {
                    out.add(o.item());
                }
            }
        }
        return out;
    }

    /** Chance (sur 100) qu'un geste d'exploitation rende un minerai. */
    public static int oreChance(int level) {
        return Math.min(100, chanceBase + chancePerLevel * (Math.max(1, Math.min(JobLevels.MAX, level)) - 1));
    }

    @Nullable
    static Parcel shaft(Ctx c) {
        return c.works.isEmpty() ? null : c.works.get(0);
    }

    /** Hauteur de la couche {@code k} (0 = juste sous le sol de la Mine). */
    static int layerY(Parcel shaft, int k) {
        return shaft.base - 1 - k;
    }

    static boolean opening(Parcel s, int x, int z) {
        return x > s.x0 && x < s.x1 && z > s.z0 && z < s.z1;
    }

    static BlockPos ladder(Parcel s, int y) {
        return new BlockPos(s.x0 + 2, y, s.z0 + 1);
    }

    static BlockPos cell(Parcel s, int i, int y) {
        return new BlockPos(s.x0 + 1 + i % 3, y, s.z0 + 1 + i / 3);
    }

    static boolean ours(BlockState st) {
        return st.is(Blocks.LADDER) || st.is(BlockTags.WOODEN_FENCES) || st.is(Blocks.LANTERN);
    }

    @Override
    public @Nullable Task next(Ctx c) {
        Parcel s = shaft(c);
        if (s == null) {
            c.status = "no_work_parcel";
            return null;
        }
        if (s.width() != SIZE || s.depth() != SIZE) {
            c.status = "shaft_size";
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
        int bottom = Math.max(c.level.getMinBuildHeight() + 1, Math.min(s.base - 2, c.tile.depth));
        int k = c.tile.cursor;
        int y = layerY(s, k);
        if (y < bottom) {
            //exploitation au pied du puits
            boolean want = c.tile.wants(c.level, c.kind.product("ore")) || c.tile.wants(c.level, c.kind.product("rock"));
            if (!want) {
                c.status = "enough";
                return null;
            }
            c.via = ladder(s, s.base);
            return climb(new Task(cell(s, 4, y), JobLevels.ticks(exploit, c.level()), MineActivity::exploit));
        }
        //creusement : ouverture (une case par geste), puis anneau, echelle, etais
        c.via = ladder(s, s.base);
        for (int i = c.tile.cursor2; i < 9; i++) {
            BlockPos at = cell(s, i, y);
            BlockState st = c.level.getBlockState(at);
            if (!st.isAir() && !ours(st) && st.getFluidState().isEmpty()) {
                c.tile.cursor2 = i;
                return climb(new Task(at, JobLevels.ticks(dig, c.level()), MineActivity::dig));
            }
            if (!st.getFluidState().isEmpty()) {
                c.tile.cursor2 = i;
                return climb(new Task(at, JobLevels.ticks(build, c.level()), MineActivity::dig));
            }
        }
        c.tile.cursor2 = 9;
        if (c.tile.count(c.level, s2 -> s2.is(Items.LADDER)) <= 0 && !c.level.getBlockState(ladder(s, y)).is(Blocks.LADDER)) {
            c.status = "no_ladder";
            return null;
        }
        if (k % 4 == 0 && c.tile.count(c.level, s2 -> s2.is(net.minecraft.tags.ItemTags.WOODEN_FENCES)) < 4 && !c.level.getBlockState(cell(s, 0, y)).is(BlockTags.WOODEN_FENCES)) {
            c.status = "no_fence";
            return null;
        }
        return climb(new Task(cell(s, 4, y), JobLevels.ticks(build, c.level()), MineActivity::build));
    }

    /** Une tache dans le puits : l'habitant descend et remonte par l'echelle ({@link Task#climb}). */
    static Task climb(Task t) {
        return new Task(t.target(), t.ticks(), t.effect(), true);
    }

    static void dig(Ctx c) {
        BlockState st = c.level.getBlockState(c.target);
        if (!st.getFluidState().isEmpty()) {
            c.level.setBlock(c.target, Blocks.AIR.defaultBlockState(), 3);
        } else if (!st.isAir() && !ours(st)) {
            ItemStack pick = c.tile.tool.getStackInSlot(0).copy();
            for (ItemStack d : Block.getDrops(st, c.level, c.target, c.level.getBlockEntity(c.target), c.h, pick)) {
                c.produce(d);
            }
            c.level.destroyBlock(c.target, false, c.h);
            c.tile.wear(c.level, c.level.random);
            c.tile.addXp(1);
        }
        c.tile.cursor2++;
        c.tile.setChanged();
    }

    /** Fin de couche : colmate l'anneau, pose l'echelle, les etais (toutes les 4 couches) et la lanterne (toutes les 8). */
    static void build(Ctx c) {
        Parcel s = shaft(c);
        if (s == null) {
            return;
        }
        int k = c.tile.cursor;
        int y = layerY(s, k);
        Block rock = y < 0 ? Blocks.COBBLED_DEEPSLATE : Blocks.COBBLESTONE;
        for (int x = s.x0; x <= s.x1; x++) {
            for (int z = s.z0; z <= s.z1; z++) {
                if (opening(s, x, z)) {
                    continue;
                }
                BlockPos at = new BlockPos(x, y, z);
                BlockState st = c.level.getBlockState(at);
                if (st.isAir() || st.getFluidState().is(FluidTags.WATER) || st.getFluidState().is(FluidTags.LAVA) || st.canBeReplaced()) {
                    ItemStack r = c.tile.take(c.level, i -> i.is(Items.COBBLESTONE) || i.is(Items.COBBLED_DEEPSLATE), 1);
                    if (r.isEmpty()) {
                        c.status = "no_rock";
                        continue;
                    }
                    c.level.setBlock(at, r.is(Items.COBBLED_DEEPSLATE) ? Blocks.COBBLED_DEEPSLATE.defaultBlockState() : rock.defaultBlockState(), 3);
                }
            }
        }
        BlockPos lp = ladder(s, y);
        if (!c.level.getBlockState(lp).is(Blocks.LADDER) && !c.tile.take(c.level, i -> i.is(Items.LADDER), 1).isEmpty()) {
            c.level.setBlock(lp, Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING, Direction.SOUTH), 3);
        }
        if (k % 4 == 0) {
            for (int i : new int[]{0, 2, 6, 8}) {
                BlockPos at = cell(s, i, y);
                if (!c.level.getBlockState(at).isAir()) {
                    continue;
                }
                if (i == 2 && k % 8 == 0) {
                    if (!c.tile.take(c.level, it -> it.is(Items.LANTERN), 1).isEmpty()) {
                        c.level.setBlock(at, Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, false), 3);
                        continue;
                    }
                }
                ItemStack f = c.tile.take(c.level, it -> it.is(net.minecraft.tags.ItemTags.WOODEN_FENCES), 1);
                if (f.getItem() instanceof net.minecraft.world.item.BlockItem bi) {
                    c.level.setBlock(at, bi.getBlock().defaultBlockState(), 3);
                }
            }
        }
        c.tile.cursor = k + 1;
        c.tile.cursor2 = 0;
        c.tile.setChanged();
    }

    static void exploit(Ctx c) {
        Parcel s = shaft(c);
        if (s == null) {
            return;
        }
        int y = c.target.getY();
        boolean deep = y < 0;
        if (c.tile.wants(c.level, c.kind.product("rock"))) {
            c.produce(new ItemStack(deep ? Items.COBBLED_DEEPSLATE : Items.COBBLESTONE));
        }
        if (c.level.random.nextInt(100) < oreChance(c.level()) && c.tile.wants(c.level, c.kind.product("ore"))) {
            List<Ore> t = weighted(c.level, c.tile, s, y);
            int total = 0;
            for (Ore o : t) {
                total += o.weight();
            }
            int r = c.level.random.nextInt(Math.max(1, total));
            for (Ore o : t) {
                r -= o.weight();
                if (r < 0) {
                    c.produce(new ItemStack(o.item(), c.bonus(1)));
                    break;
                }
            }
        }
        c.tile.wear(c.level, c.level.random);
        c.tile.addXp(1);
    }
}
