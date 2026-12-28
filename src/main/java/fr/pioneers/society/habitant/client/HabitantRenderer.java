package fr.pioneers.society.habitant.client;

import com.mojang.blaze3d.vertex.PoseStack;
import fr.pioneers.Pioneers;
import fr.pioneers.society.habitant.HabitantEntity;
import fr.pioneers.society.habitant.HabitantLook;
import fr.pioneers.society.habitant.HabitantRole;
import fr.pioneers.society.village.client.VillageClient;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import javax.annotation.Nullable;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.CustomHeadLayer;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.NotNull;

/**
 * 1.1.0 (lot 1) : rendu de l'HABITANT par couches (le modele est dessine plusieurs fois, chaque couche avec sa texture et sa teinte) :
 * peau (teinte de peau), yeux, tenue (linge, cuir, pantalon), vetement principal (teinte du role melee a celle du peuple), cheveux et
 * sourcils, barbe (teinte des cheveux), puis les volumes de l'atlas : chapeaux et outils, chapeaux teints, cheveux et barbe en volume.
 * Apparence : {@link HabitantLook} (UUID) ; tenue : role tire du metier ({@link HabitantRole}). Le rendu de base (une seule texture) est
 * coupe ({@link #getRenderType} rend null) : tout passe par {@link Layers}.
 */
public class HabitantRenderer extends MobRenderer<HabitantEntity, HabitantModel<HabitantEntity>> {

    static final String DIR = "textures/entity/habitant/";
    private static final ResourceLocation GEAR = Pioneers.rl(DIR + "gear.png");
    private static final Map<String, ResourceLocation> TEX = new HashMap<>();
    /** Couleur du vetement de chaque role (melee a 45 % a celle du peuple). */
    private static final Map<HabitantRole, Integer> ROLE_TINT = Map.ofEntries(Map.entry(HabitantRole.FARMER, 0x54688C),
          Map.entry(HabitantRole.FISHER, 0xCEA63C), Map.entry(HabitantRole.QUARRYMAN, 0x806852), Map.entry(HabitantRole.MERCHANT, 0x802C2C),
          Map.entry(HabitantRole.UNEMPLOYED, 0x9C8868), Map.entry(HabitantRole.LUMBERJACK, 0x3C5434), Map.entry(HabitantRole.MINER, 0x4A4C52),
          Map.entry(HabitantRole.COURIER, 0x7A5A8C), Map.entry(HabitantRole.CARPENTER, 0x8C6A3C), Map.entry(HabitantRole.MASON, 0x6E6E74),
          Map.entry(HabitantRole.POTTER, 0xA0583A), Map.entry(HabitantRole.TANNER, 0x6A4A2E), Map.entry(HabitantRole.COOK, 0xD8D4CC),
          Map.entry(HabitantRole.MILLER, 0xC8BC9C), Map.entry(HabitantRole.SMITH, 0x3C3A3A), Map.entry(HabitantRole.COPPERSMITH, 0xA85E3A),
          Map.entry(HabitantRole.FOUNDER, 0x5A4C44), Map.entry(HabitantRole.TOOLMAKER, 0x5C6470), Map.entry(HabitantRole.GUARD, 0x2E4466),
          Map.entry(HabitantRole.ASSEMBLER, 0x46607A), Map.entry(HabitantRole.ELECTRICIAN, 0xB08C2C), Map.entry(HabitantRole.BREEDER, 0x7A6A34),
          Map.entry(HabitantRole.BUILDER, 0xB4742E));
    /** Couleurs des trois peuples de villageois ({@code data/pioneers/peoples/*.json}). */
    private static final Map<String, Integer> PEOPLE = Map.of("restorers", 0x2F4B8C, "bare_hands", 0x8C8A84, "peddlers", 0x4E8F7E);

    public HabitantRenderer(EntityRendererProvider.Context ctx) {
        super(ctx, new HabitantModel<>(ctx.bakeLayer(HabitantClient.LAYER)), 0.5F);
        addLayer(new Layers(this));
        addLayer(new CustomHeadLayer<>(this, ctx.getModelSet(), ctx.getItemInHandRenderer()));
        addLayer(new ItemInHandLayer<>(this, ctx.getItemInHandRenderer()));
    }

    static ResourceLocation tex(String name) {
        return TEX.computeIfAbsent(name, n -> Pioneers.rl(DIR + n + ".png"));
    }

    @Override
    public @NotNull ResourceLocation getTextureLocation(@NotNull HabitantEntity e) {
        return tex("skin_" + (e.look().female() ? "f" : "m"));
    }

    @Override
    protected @Nullable RenderType getRenderType(@NotNull HabitantEntity e, boolean visible, boolean ghost, boolean glowing) {
        return null;
    }

    @Override
    public void render(@NotNull HabitantEntity e, float yaw, float partial, @NotNull PoseStack pose, @NotNull MultiBufferSource buffers,
          int light) {
        getModel().slim(e.look().female());
        super.render(e, yaw, partial, pose, buffers, light);
        //1.1.0 (lot 9) : bulle d'etat au-dessus de la tete (activite arretee : « ! » rouge ; maitrise : etoile doree)
        //1.1.0 (lot 10) : arretee faute d'un objet : l'objet qui manque flotte a cote du « ! »
        int bubble = e.bubble();
        if (bubble != 0 && !e.isInvisible() && entityRenderDispatcher.distanceToSqr(e) < 24 * 24) {
            net.minecraft.world.item.ItemStack need = bubble == 1 ? e.need() : net.minecraft.world.item.ItemStack.EMPTY;
            float lift = e.getBbHeight() + (e.hasCustomName() ? 0.85F : 0.55F);
            pose.pushPose();
            pose.translate(0, lift, 0);
            pose.mulPose(entityRenderDispatcher.cameraOrientation());
            pose.scale(-0.035F, -0.035F, 0.035F);
            net.minecraft.client.gui.Font font = getFont();
            String txt = bubble == 1 ? "!" : "★";
            int color = bubble == 1 ? 0xFFE3735F : 0xFFE8C04A;
            float x = need.isEmpty() ? -font.width(txt) / 2F : -font.width(txt) - 5;
            font.drawInBatch(txt, x, 0, color, false, pose.last().pose(), buffers, net.minecraft.client.gui.Font.DisplayMode.NORMAL, 0x40000000,
                  light);
            pose.popPose();
            if (!need.isEmpty()) {
                float bob = (float) Math.sin(fr.pioneers.core.RenderClock.time(partial) * 0.12) * 0.03F;
                pose.pushPose();
                pose.translate(0, lift + 0.15F + bob, 0);
                pose.mulPose(entityRenderDispatcher.cameraOrientation());
                //l'orientation de la camera tourne le dos au joueur : demi-tour pour voir la face de l'objet, a droite du « ! »
                pose.mulPose(com.mojang.math.Axis.YP.rotationDegrees(180));
                pose.translate(0.12F, 0, 0);
                pose.scale(0.38F, 0.38F, 0.38F);
                net.minecraft.client.Minecraft.getInstance().getItemRenderer().renderStatic(need, net.minecraft.world.item.ItemDisplayContext.FIXED,
                      net.minecraft.client.renderer.LightTexture.FULL_BRIGHT, net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY, pose,
                      buffers, e.level(), e.getId());
                pose.popPose();
            }
        }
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

    static int mix(int a, int b, float t) {
        int r = Math.round(((a >> 16) & 255) * (1 - t) + ((b >> 16) & 255) * t);
        int g = Math.round(((a >> 8) & 255) * (1 - t) + ((b >> 8) & 255) * t);
        int bl = Math.round((a & 255) * (1 - t) + (b & 255) * t);
        return (r << 16) | (g << 8) | bl;
    }

    static int clothTint(HabitantEntity e, HabitantRole role) {
        Integer people = PEOPLE.get(VillageClient.people(e.getId()));
        int base = ROLE_TINT.getOrDefault(role, 0x9C8868);
        return people == null ? base : mix(base, people, 0.45F);
    }

    /** Toutes les couches de l'Habitant, dans l'ordre. */
    static final class Layers extends RenderLayer<HabitantEntity, HabitantModel<HabitantEntity>> {

        private final Set<String> shown = new HashSet<>();

        Layers(RenderLayerParent<HabitantEntity, HabitantModel<HabitantEntity>> parent) {
            super(parent);
        }

        @Override
        public void render(@NotNull PoseStack pose, @NotNull MultiBufferSource buffers, int light, @NotNull HabitantEntity e, float limb,
              float amount, float partial, float age, float yaw, float pitch) {
            if (e.isInvisible()) {
                return;
            }
            HabitantModel<HabitantEntity> m = getParentModel();
            HabitantLook look = e.look();
            HabitantRole role = e.isBaby() ? HabitantRole.UNEMPLOYED : e.role();
            String sex = look.female() ? "f" : "m";
            int overlay = LivingEntityRenderer.getOverlayCoords(e, 0F);
            int hair = look.hairColor();
            int cloth = clothTint(e, role);
            m.body();
            pass(m, pose, buffers, light, overlay, tex("skin_" + sex), HabitantLook.TONES[look.tone()]);
            pass(m, pose, buffers, light, overlay, tex("eyes_" + sex + "_" + look.eyes()), 0xFFFFFF);
            boolean skirt = look.female() && (role == HabitantRole.MERCHANT || role == HabitantRole.UNEMPLOYED);
            pass(m, pose, buffers, light, overlay, tex("outfit_" + role.id() + (skirt ? "_f" : "") + "_detail"), 0xFFFFFF);
            pass(m, pose, buffers, light, overlay, tex("outfit_" + role.id() + "_cloth"), cloth);
            pass(m, pose, buffers, light, overlay, tex("hair_" + look.hair()), hair);
            if (look.beard() != null) {
                pass(m, pose, buffers, light, overlay, tex("beard_" + look.beard()), hair);
            }
            //volumes : non teints (paille, cuir, outils), teints du vetement (casquette, bob, feutre), teints des cheveux
            if (!e.isBaby()) {
                gearPass(m, pose, buffers, light, overlay, plain(role), 0xFFFFFF);
                gearPass(m, pose, buffers, light, overlay, dyed(role), cloth);
            }
            shown.clear();
            if (look.bun()) {
                shown.add("bun");
            }
            if (look.braid()) {
                shown.add("braid");
            }
            if (look.longHair()) {
                shown.add("long_hair");
            }
            if (look.fullBeard()) {
                shown.add("beard");
            }
            gearPass(m, pose, buffers, light, overlay, shown, hair);
            m.body();
        }

        private static final Set<String> FARMER = Set.of("straw_crown", "straw_brim", "tool");
        private static final Set<String> FISHER = Set.of("satchel");
        private static final Set<String> QUARRY = Set.of("apron", "hammer_handle", "hammer_head");
        private static final Set<String> MERCHANT = Set.of("satchel");
        private static final Set<String> FISHER_HAT = Set.of("bucket_crown", "bucket_brim");
        private static final Set<String> QUARRY_HAT = Set.of("cap_crown", "cap_visor");
        private static final Set<String> MERCHANT_HAT = Set.of("felt_crown", "felt_brim");
        //1.1.0 (lot 3) : Bucheron, hache dans le dos et bonnet a visiere
        private static final Set<String> LUMBER = Set.of("tool");
        //1.1.0 (lot 6) : artisans, tablier de cuir
        private static final Set<String> CRAFT = Set.of("apron");
        //1.1.0 (lot 4) : Mineur, sacoche et marteau a la ceinture
        private static final Set<String> MINER_GEAR = Set.of("satchel", "hammer_handle", "hammer_head");
        //1.1.0 (lot 16) : Batisseur, tablier et marteau a la ceinture
        private static final Set<String> BUILDER_GEAR = Set.of("apron", "hammer_handle", "hammer_head");

        private static Set<String> plain(HabitantRole role) {
            return switch (role) {
                case FARMER, BREEDER -> FARMER;
                case FISHER -> FISHER;
                case QUARRYMAN -> QUARRY;
                case MERCHANT -> MERCHANT;
                case LUMBERJACK -> LUMBER;
                case MINER -> MINER_GEAR;
                case COURIER -> FISHER;
                case CARPENTER, MASON, POTTER, TANNER, COOK, MILLER, SMITH, COPPERSMITH, FOUNDER, TOOLMAKER, ASSEMBLER, ELECTRICIAN -> CRAFT;
                case GUARD -> LUMBER;
                case BUILDER -> BUILDER_GEAR;
                default -> Set.of();
            };
        }

        private static Set<String> dyed(HabitantRole role) {
            return switch (role) {
                case FISHER -> FISHER_HAT;
                case QUARRYMAN, LUMBERJACK, MINER, COURIER, MASON, GUARD, BUILDER -> QUARRY_HAT;
                case MERCHANT -> MERCHANT_HAT;
                default -> Set.of();
            };
        }

        private static void gearPass(HabitantModel<HabitantEntity> m, PoseStack pose, MultiBufferSource buffers, int light, int overlay,
              Set<String> parts, int rgb) {
            if (parts.isEmpty()) {
                return;
            }
            m.gear(parts);
            pass(m, pose, buffers, light, overlay, GEAR, rgb);
        }

        private static void pass(HabitantModel<HabitantEntity> m, PoseStack pose, MultiBufferSource buffers, int light, int overlay,
              ResourceLocation tex, int rgb) {
            m.renderToBuffer(pose, buffers.getBuffer(RenderType.entityCutoutNoCull(tex)), light, overlay, ((rgb >> 16) & 255) / 255F,
                  ((rgb >> 8) & 255) / 255F, (rgb & 255) / 255F, 1F);
        }
    }
}
