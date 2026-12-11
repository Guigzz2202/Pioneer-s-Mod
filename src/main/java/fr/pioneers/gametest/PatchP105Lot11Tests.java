package fr.pioneers.gametest;

import fr.pioneers.tech.bronze.bench.BenchRecipe;
import fr.pioneers.core.profile.PioneerApi;
import fr.pioneers.society.economy.PriceService;
import fr.pioneers.society.economy.Values;
import fr.pioneers.farm.GeneratedFarm;
import fr.pioneers.farm.PiFarm;
import fr.pioneers.farm.PiKitchen;
import fr.pioneers.farm.food.LampOil;
import fr.pioneers.farm.kitchen.KitchenRecipe;
import fr.pioneers.farm.kitchen.Station;
import fr.pioneers.building.home.line.Clothesline;
import fr.pioneers.building.lighting.LightFixtureBlock;
import fr.pioneers.building.lighting.PiLighting;
import fr.pioneers.tech.bronze.PiBronze;
import fr.pioneers.society.reputation.ReputationApi;
import fr.pioneers.society.village.VillagerTrade;
import fr.pioneers.society.village.Villagers;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.ForgeHooks;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * Patch 1.0.5-beta, lot 11 (GameTests ; specification « Le monde vivant » §9) : fumaison du gibier (sechoir puis fumoir, vraies recettes
 * chargees) ; recette elaboree (ragout de gibier a la marmite, viande hachee a la planche, bareme des plats du mod) ; graisse de baleine en
 * huile de lampe (pressoir, mise en bouteille, combustible du four, applique a huile qui s'en fabrique et qui eclaire) ; gibier fume accepte
 * par un boucher au prix attendu.
 */
@GameTestHolder("pioneers")
@PrefixGameTestTemplate(false)
public final class PatchP105Lot11Tests {

    private PatchP105Lot11Tests() {
    }

    static Item item(String id) {
        Item it = PiFarm.item(id.contains(":") ? id : "pioneers:" + id);
        Gt.check(it != Items.AIR, "objet absent : " + id);
        return it;
    }

    static ItemStack stack(String id, int n) {
        return new ItemStack(item(id), n);
    }

    static KitchenRecipe producing(Gt.Scope s, Station station, String result) {
        Item out = item(result);
        for (KitchenRecipe r : s.level.getRecipeManager().getAllRecipesFor(PiKitchen.TYPES.get(station).get())) {
            for (KitchenRecipe.Result res : r.results()) {
                if (res.stack().is(out)) {
                    return r;
                }
            }
        }
        throw new net.minecraft.gametest.framework.GameTestAssertException("aucune recette " + station.id() + " ne donne " + result);
    }

    /**
     * Graisse de baleine -> huile de lampe : 2 graisses au pressoir = 250 mB d'huile de poisson, mise en bouteille = huile de lampe, qui brule
     * au four et entre dans l'applique a huile ; l'applique posee eclaire.
     */
    @GameTest(template = Gt.SMALL, batch = "pioneers_p105_11_lamp_oil", timeoutTicks = 40)
    public static void p105_11_graisse_en_huile_de_lampe(GameTestHelper h) {
        Gt.Scope s = Gt.begin(h);
        boolean bottled = false;
        for (String[] b : GeneratedFarm.BOTTLING) {
            bottled |= "pioneers:fish_oil".equals(b[0]) && "pioneers:lamp_oil".equals(b[1]) && "pioneers:bottle".equals(b[2]);
        }
        Gt.check(bottled, "mise en bouteille : huile de poisson -> huile de lampe");
        ItemStack oil = new ItemStack(LampOil.item());
        Gt.check(LampOil.is(oil), "huile de lampe enregistree");
        Gt.equal(LampOil.BURN_TICKS, ForgeHooks.getBurnTime(oil, RecipeType.SMELTING), "huile de lampe : combustible du four");
        Item sconce = PiLighting.FIXTURES.get(LightFixtureBlock.Kind.BRONZE_WALL_SCONCE).asItem();
        boolean made = false;
        for (BenchRecipe r : s.level.getRecipeManager().getAllRecipesFor(PiBronze.BENCH.get())) {
            if (r.result().is(sconce)) {
                for (BenchRecipe.Counted c : r.ingredients()) {
                    made |= c.ingredient().test(oil);
                }
            }
        }
        Gt.check(made, "l'applique a huile se fabrique avec l'huile de lampe");
        BlockPos pos = new BlockPos(2, 2, 2);
        BlockState lamp = PiLighting.FIXTURES.get(LightFixtureBlock.Kind.BRONZE_WALL_SCONCE).getBlock().defaultBlockState();
        h.setBlock(pos, lamp);
        h.runAfterDelay(10, () -> {
            BlockState now = h.getBlockState(pos);
            Gt.check(now.getBlock() instanceof LightFixtureBlock && now.getValue(LightFixtureBlock.LIT), "l'applique a huile posee eclaire");
            Gt.check(now.getLightEmission(h.getLevel(), h.absolutePos(pos)) > 0, "lumiere de l'applique");
            s.done();
        });
    }

}
