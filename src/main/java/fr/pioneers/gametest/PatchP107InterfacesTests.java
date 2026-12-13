package fr.pioneers.gametest;

import com.mojang.logging.LogUtils;
import fr.pioneers.api.machine.MachineRegistry;
import fr.pioneers.api.machine.MachineSpec;
import fr.pioneers.api.machine.SlotGrid;
import fr.pioneers.core.recipe.RecipeLockable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.slf4j.Logger;

/**
 * 1.0.7 (Guillaume, 13/12/2026) : interfaces plus simples. Grilles de cases equilibrees ({@link SlotGrid}) et selecteur de recette retire des
 * machines dont chaque recette se reconnait a ses entrees ({@link fr.pioneers.core.recipe.RecipeSources#selectorNeeded}). Le releve complet
 * (une ligne « SELECTEUR bloc source recettes utile » par machine a selecteur) est ecrit dans le journal des GameTests.
 */
@GameTestHolder("pioneers")
@PrefixGameTestTemplate(false)
public final class PatchP107InterfacesTests {

    private static final Logger LOGGER = LogUtils.getLogger();

    private PatchP107InterfacesTests() {
    }

    @GameTest(template = Gt.SMALL, batch = "pioneers_p107_grilles", timeoutTicks = 20)
    public static void p107_grilles_equilibrees(GameTestHelper h) {
        Gt.begin(h);
        //entrees : 4 colonnes au plus, 3 rangees
        int[][] in = {{1}, {2}, {3}, {2, 2}, {3, 2}, {3, 3}, {4, 3}, {4, 4}, {3, 3, 3}, {4, 3, 3}, {4, 4, 3}, {4, 4, 4}};
        for (int n = 1; n <= 12; n++) {
            int[] got = SlotGrid.rows(n, 4, 3);
            Gt.check(Arrays.equals(got, in[n - 1]), n + " entrees : " + Arrays.toString(got) + " au lieu de " + Arrays.toString(in[n - 1]));
        }
        //sorties : 2 colonnes au plus
        int[][] out = {{1}, {2}, {1, 1, 1}, {2, 2}, {2, 2, 1}, {2, 2, 2}};
        for (int n = 1; n <= 6; n++) {
            int[] got = SlotGrid.rows(n, 2, 3);
            Gt.check(Arrays.equals(got, out[n - 1]), n + " sorties : " + Arrays.toString(got) + " au lieu de " + Arrays.toString(out[n - 1]));
        }
        //une rangee plus courte est centree : 5 entrees, la 2e rangee commence une demi-case plus loin
        List<int[]> five = SlotGrid.place(5, 4, 3, 0, 0, 60, 18);
        Gt.check(five.get(3)[0] - five.get(0)[0] == 9, "rangee courte centree");
        h.succeed();
    }

    @GameTest(template = Gt.SMALL, batch = "pioneers_p107_selecteur", timeoutTicks = 40)
    public static void p107_selecteur_utile(GameTestHelper h) {
        Gt.begin(h);
        BlockPos at = new BlockPos(1, 1, 1);
        List<String> kept = new ArrayList<>(), removed = new ArrayList<>();
        Boolean column = null, assembler = null, distillery = null;
        for (MachineSpec spec : MachineRegistry.all()) {
            if (!spec.selector()) {
                continue;
            }
            for (Block block : MachineRegistry.blocks(spec)) {
                h.setBlock(at, block.defaultBlockState());
                if (h.getBlockEntity(at) instanceof RecipeLockable rl && !rl.recipeChoices().isEmpty()) {
                    boolean needed = rl.selectorNeeded();
                    String id = net.minecraftforge.registries.ForgeRegistries.BLOCKS.getKey(block).getPath();
                    LOGGER.info("SELECTEUR {} {} {} {} {}", id, rl.recipeSource(), rl.recipeChoices().size(), needed ? "utile" : "retire",
                          needed ? fr.pioneers.core.recipe.RecipeSources.sharedInput(h.getLevel(), rl.recipeSource()) : "");
                    (needed ? kept : removed).add(id);
                    if ("distillation_column".equals(id)) {
                        column = needed;
                    } else if ("basic_assembler".equals(id)) {
                        assembler = needed;
                    } else if ("basic_distillery".equals(id)) {
                        distillery = needed;
                    }
                }
                h.setBlock(at, Blocks.AIR.defaultBlockState());
                break;
            }
        }
        LOGGER.info("SELECTEUR bilan : {} garde(s), {} retire(s) : {}", kept.size(), removed.size(), removed);
        Gt.check(Boolean.FALSE.equals(column), "colonne de distillation : chaque recette est unique, pas de selecteur (" + column + ")");
        Gt.check(Boolean.TRUE.equals(assembler), "assembleur : une meme piece sert a plusieurs recettes, selecteur garde (" + assembler + ")");
        Gt.check(Boolean.TRUE.equals(distillery), "distillerie compacte : une recette par fraction du meme liquide, selecteur garde (" + distillery + ")");
        h.succeed();
    }
}
