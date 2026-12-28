package fr.pioneers.society.habitant.client;

import com.mojang.blaze3d.vertex.PoseStack;
import fr.pioneers.Pioneers;
import fr.pioneers.society.habitant.HabitantEntity;
import fr.pioneers.society.habitant.HabitantLook;
import fr.pioneers.society.habitant.HabitantRole;
import fr.pioneers.society.village.client.VillageClient;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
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
        getModel().skirt(skirt(e));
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
        //1.1.0 (lot 19) : taille et carrure de chacun (la boite de l'entite ne change pas)
        float f = 0.9375F * e.look().height(), w = f * e.look().build();
        if (e.isBaby()) {
            f *= 0.5F;
            w = f;
            shadowRadius = 0.25F;
        } else {
            shadowRadius = 0.5F;
        }
        pose.scale(w, f, w);
    }

    /** 1.1.0 (lot 19) : les femmes sans emploi (deux tenues sur quatre plus la robe a cape) et les marchandes portent la jupe longue. */
    static boolean skirt(HabitantEntity e) {
        HabitantRole role = e.isBaby() ? HabitantRole.UNEMPLOYED : e.role();
        return e.look().female() && (role == HabitantRole.MERCHANT || role == HabitantRole.UNEMPLOYED && e.look().outfit() != 2);
    }

    /** Clignement : 4 ticks toutes les 3 a 5 s, decale par l'identifiant ; un dormeur a les yeux fermes. */
    static boolean blink(HabitantEntity e, float age) {
        int period = 64 + (e.getId() * 31 & 31);
        return e.isSleeping() || (age + e.getId() * 13) % period < 4;
    }

    static int mix(int a, int b, float t) {
        int r = Math.round(((a >> 16) & 255) * (1 - t) + ((b >> 16) & 255) * t);
        int g = Math.round(((a >> 8) & 255) * (1 - t) + ((b >> 8) & 255) * t);
        int bl = Math.round((a & 255) * (1 - t) + (b & 255) * t);
        return (r << 16) | (g << 8) | bl;
    }

    static int clothTint(HabitantEntity e, HabitantRole role) {
        Integer people = PEOPLE.get(VillageClient.people(e.getId()));
        //1.1.0 (lot 19) : un sans-emploi porte SES couleurs, a peine celles de son peuple
        boolean free = role == HabitantRole.UNEMPLOYED;
        int base = free ? e.look().cloth() : ROLE_TINT.getOrDefault(role, 0x9C8868);
        return people == null ? base : mix(base, people, free ? 0.2F : 0.45F);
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
            if (blink(e, age)) {
                pass(m, pose, buffers, light, overlay, tex("lids"), HabitantLook.TONES[look.tone()]);
            } else {
                pass(m, pose, buffers, light, overlay, tex("eyes_" + sex + "_" + look.eyes()), 0xFFFFFF);
            }
            boolean free = role == HabitantRole.UNEMPLOYED;
            String outfit = free ? "base_" + sex + look.outfit() : "outfit_" + role.id();
            pass(m, pose, buffers, light, overlay, tex(outfit + "_detail"), 0xFFFFFF);
            pass(m, pose, buffers, light, overlay, tex(outfit + "_cloth"), cloth);
            pass(m, pose, buffers, light, overlay, tex("hair_" + look.hair()), hair);
            if (look.beard() != null) {
                pass(m, pose, buffers, light, overlay, tex("beard_" + look.beard()), hair);
            }
            //1.1.0 (lot 19) : nez et oreilles, puis les vetements en volume (teinte du vetement, teinte de l'accessoire, cuir et tablier)
            wearPass(m, pose, buffers, light, overlay, look.ears() && !hooded(look, free) ? FACE : NOSE, "skin_" + sex, HabitantLook.TONES[look.tone()]);
            boolean skirt = skirt(e);
            wearPass(m, pose, buffers, light, overlay, main(look, free, skirt), "wear_main", free ? cloth : SKIRT);
            if (free) {
                wearPass(m, pose, buffers, light, overlay, accent(look), "wear_accent", look.accent());
            }
            wearPass(m, pose, buffers, light, overlay, leather(look, role), "wear_plain", 0xFFFFFF);
            //volumes : non teints (paille, cuir, outils), teints du vetement (casquette, bob, feutre), teints des cheveux
            if (!e.isBaby()) {
                gearPass(m, pose, buffers, light, overlay, plain(role), 0xFFFFFF);
                gearPass(m, pose, buffers, light, overlay, free && !look.female() && look.outfit() == 1 ? QUARRY_HAT : dyed(role), free ? look.accent() : cloth);
            }
            shown.clear();
            //1.1.0 (lot 19) : le chignon tient sous le foulard de tete
            if (look.bun() && !hooded(look, free)) {
                shown.add("bun");
            }
            if (look.braid()) {
                shown.add("braid");
            }
            if (look.longHair()) {
                shown.add("long_hair");
            }
            if (look.ponytail()) {
                shown.add("ponytail");
            }
            if (look.quiff() && !hat(role) && !(free && look.outfit() < 3 && look.outfit() > 0)) {
                shown.add("quiff");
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

        //1.1.0 (lot 19) : vetements en volume, par tenue des sans-emploi (T:village/habitant_skins.py, jobless_*)
        private static final int SKIRT = 0x6E5064;
        private static final Set<String> FACE = Set.of("nose", "ears"), NOSE = Set.of("nose"), NONE = Set.of();
        private static final Set<String> SKIRTS = Set.of("skirt_top", "skirt_low"), TUNIC = Set.of("tunic_skirt");
        private static final List<Set<String>> ACCENT_M = List.of(Set.of("hood"), Set.of("scarf", "scarf_tail"), Set.of("beanie"), Set.of("scarf"));
        private static final List<Set<String>> ACCENT_F = List.of(Set.of("kerchief", "knot"), Set.of("shawl"), Set.of("scarf", "scarf_tail"),
              Set.of("cloak", "hood"));
        private static final Set<String> CUFFS = Set.of("cuff_r", "cuff_l"), CUFFS_POUCH = Set.of("cuff_r", "cuff_l", "pouch"), POUCH = Set.of("pouch");

        /** Le foulard de tete couvre les oreilles et les cheveux du dessus. */
        private static boolean hooded(HabitantLook l, boolean free) {
            return free && (l.female() ? l.outfit() == 0 : l.outfit() == 2);
        }

        private static Set<String> main(HabitantLook l, boolean free, boolean skirt) {
            return skirt ? SKIRTS : free && (l.female() ? l.outfit() == 2 : l.outfit() == 0) ? TUNIC : NONE;
        }

        private static Set<String> accent(HabitantLook l) {
            return (l.female() ? ACCENT_F : ACCENT_M).get(l.outfit());
        }

        private static Set<String> leather(HabitantLook l, HabitantRole role) {
            return switch (role) {
                case UNEMPLOYED -> l.female() ? l.outfit() == 0 ? SKIRTS : l.outfit() == 2 ? CUFFS_POUCH : NONE
                                              : l.outfit() == 0 ? CUFFS_POUCH : l.outfit() == 2 ? CUFFS : POUCH;
                case FARMER, BREEDER, QUARRYMAN, LUMBERJACK, GUARD, MINER, BUILDER -> CUFFS;
                default -> NONE;
            };
        }

        private static boolean hat(HabitantRole role) {
            return role == HabitantRole.FARMER || role == HabitantRole.BREEDER || !dyed(role).isEmpty();
        }

        private static void wearPass(HabitantModel<HabitantEntity> m, PoseStack pose, MultiBufferSource buffers, int light, int overlay,
              Set<String> parts, String tex, int rgb) {
            if (!parts.isEmpty()) {
                m.gear(parts);
                pass(m, pose, buffers, light, overlay, tex(tex), rgb);
            }
        }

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
