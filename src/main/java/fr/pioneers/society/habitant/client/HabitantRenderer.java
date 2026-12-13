package fr.pioneers.society.habitant.client;

import com.mojang.blaze3d.vertex.PoseStack;
import fr.pioneers.society.habitant.HabitantEntity;
import fr.pioneers.society.village.client.VillageClient;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.client.renderer.entity.layers.CustomHeadLayer;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.client.renderer.entity.layers.VillagerProfessionLayer;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.NotNull;

/**
 * 1.1.0 (lot 1) : rendu de l'Habitant : peau du villageois vanilla, couches de biome et de metier ({@link VillagerProfessionLayer}),
 * marque du peuple, tete portee, objet en main ; meme echelle que le villageois (enfant a moitie).
 */
public class HabitantRenderer extends MobRenderer<HabitantEntity, HabitantModel<HabitantEntity>> {

    private static final ResourceLocation SKIN = new ResourceLocation("textures/entity/villager/villager.png");

    public HabitantRenderer(EntityRendererProvider.Context ctx) {
        super(ctx, new HabitantModel<>(ctx.bakeLayer(HabitantClient.LAYER)), 0.5F);
        addLayer(new CustomHeadLayer<>(this, ctx.getModelSet(), ctx.getItemInHandRenderer()));
        addLayer(new VillagerProfessionLayer<>(this, ctx.getResourceManager(), "villager"));
        addLayer(new VillageClient.MarkLayer<>(this));
        addLayer(new ItemInHandLayer<>(this, ctx.getItemInHandRenderer()));
    }

    @Override
    public @NotNull ResourceLocation getTextureLocation(@NotNull HabitantEntity e) {
        return SKIN;
    }

    @Override
    protected void scale(@NotNull HabitantEntity e, @NotNull PoseStack pose, float partial) {
        float f = 0.9375F;
        if (e.isBaby()) {
            f *= 0.5F;
            shadowRadius = 0.25F;
        } else {
            shadowRadius = 0.5F;
        }
        pose.scale(f, f, f);
    }
}
