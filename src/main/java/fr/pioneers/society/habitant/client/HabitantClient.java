package fr.pioneers.society.habitant.client;

import fr.pioneers.Pioneers;
import fr.pioneers.society.habitant.HabitantTypes;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** 1.1.0 (lot 1) : enregistrement du rendu de l'Habitant (couche de modele et rendu). */
@Mod.EventBusSubscriber(modid = Pioneers.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class HabitantClient {

    public static final ModelLayerLocation LAYER = new ModelLayerLocation(Pioneers.rl("habitant"), "main");

    private HabitantClient() {
    }

    @SubscribeEvent
    public static void layers(EntityRenderersEvent.RegisterLayerDefinitions event) {
        event.registerLayerDefinition(LAYER, HabitantModel::create);
    }

    @SubscribeEvent
    public static void renderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(HabitantTypes.HABITANT.get(), HabitantRenderer::new);
    }
}
