package fr.pioneers.society.habitant.client;

import com.mojang.blaze3d.vertex.PoseStack;
import fr.pioneers.society.habitant.HabitantEntity;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.model.ArmedModel;
import net.minecraft.client.model.HeadedModel;
import net.minecraft.client.model.HierarchicalModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import org.jetbrains.annotations.NotNull;

/**
 * 1.1.0 (lot 1, retour de Guillaume du 14/12/2026 : « un aspect realiste unique pour nos villageois ») : MODELE HUMAIN de l'Habitant.
 * Silhouette du joueur (tete 8, corps 8 x 12 x 4, bras et jambes de 12), chaque membre porte sa couche externe gonflee (coiffe, veste,
 * manches, pantalon) ; bras fins (3 px) pour les femmes. Textures 64 x 96 unites (peau du joueur + bande des bras fins), peintes a 2 px par
 * unite par {@code T:village/habitant_skins.py}. Volumes (atlas {@code gear.png}, memes coordonnees) : chapeaux (paille, casquette, bob,
 * feutre), chignon, natte, cheveux longs, barbe, tablier, sacoche, marteau a la ceinture, outil dans le dos ; le rendu choisit ce qui est
 * visible a chaque passe ({@link #body}, {@link #gear}). Apercu identique : {@code T:village/habitant_preview.py}.
 */
public class HabitantModel<T extends HabitantEntity> extends HierarchicalModel<T> implements HeadedModel, ArmedModel {

    /** Volumes de l'atlas, par nom (sans le prefixe g_). */
    public static final String[] GEAR = {"straw_crown", "straw_brim", "cap_crown", "cap_visor", "bucket_crown", "bucket_brim", "felt_crown",
          "felt_brim", "bun", "braid", "long_hair", "beard", "apron", "satchel", "hammer_handle", "hammer_head", "tool", "ponytail", "quiff"};
    /** 1.1.0 (lot 19) : vetements en volume ({@code wear_*.png}), nez et oreilles ({@code skin_*.png}). */
    public static final String[] WEAR = {"kerchief", "knot", "beanie", "hood", "scarf", "scarf_tail", "cloak", "shawl", "skirt_top", "skirt_low",
          "tunic_skirt", "pouch", "cuff_r", "cuff_l", "nose", "ears"};

    private final ModelPart root, head, body, rightArm, leftArm, rightArmSlim, leftArmSlim, rightLeg, leftLeg;
    private final Map<String, ModelPart> gear = new LinkedHashMap<>();
    private boolean slim, skirt;

    public HabitantModel(ModelPart root) {
        this.root = root;
        head = root.getChild("head");
        body = root.getChild("body");
        rightArm = root.getChild("right_arm");
        leftArm = root.getChild("left_arm");
        rightArmSlim = root.getChild("right_arm_slim");
        leftArmSlim = root.getChild("left_arm_slim");
        rightLeg = root.getChild("right_leg");
        leftLeg = root.getChild("left_leg");
        for (String g : GEAR) {
            ModelPart p = find(root, "g_" + g);
            if (p != null) {
                gear.put(g, p);
            }
        }
        for (String w : WEAR) {
            ModelPart p = find(root, "w_" + w);
            if (p != null) {
                gear.put(w, p);
            }
        }
    }

    private static ModelPart find(ModelPart from, String name) {
        if (from.hasChild(name)) {
            return from.getChild(name);
        }
        for (String parent : new String[]{"head", "body", "right_leg", "left_leg"}) {
            if (from.hasChild(parent) && from.getChild(parent).hasChild(name)) {
                return from.getChild(parent).getChild(name);
            }
        }
        return null;
    }

    private static CubeListBuilder limb(int u, int v, int ou, int ov, float x, float y, float z, float w) {
        return CubeListBuilder.create().texOffs(u, v).addBox(x, y, z, w, 12, 4).texOffs(ou, ov).addBox(x, y, z, w, 12, 4, new CubeDeformation(0.25F));
    }

    private static CubeListBuilder box(int u, int v, float x, float y, float z, float w, float h, float d, float g) {
        return CubeListBuilder.create().texOffs(u, v).addBox(x, y, z, w, h, d, new CubeDeformation(g));
    }

    public static LayerDefinition create() {
        MeshDefinition mesh = new MeshDefinition();
        PartDefinition r = mesh.getRoot();
        PartDefinition head = r.addOrReplaceChild("head", CubeListBuilder.create().texOffs(0, 0).addBox(-4, -8, -4, 8, 8, 8)
              .texOffs(32, 0).addBox(-4, -8, -4, 8, 8, 8, new CubeDeformation(0.5F)), PartPose.ZERO);
        PartDefinition body = r.addOrReplaceChild("body", CubeListBuilder.create().texOffs(16, 16).addBox(-4, 0, -2, 8, 12, 4)
              .texOffs(16, 32).addBox(-4, 0, -2, 8, 12, 4, new CubeDeformation(0.25F)), PartPose.ZERO);
        r.addOrReplaceChild("right_arm", limb(40, 16, 40, 32, -3, -2, -2, 4), PartPose.offset(-5, 2, 0));
        r.addOrReplaceChild("left_arm", limb(32, 48, 48, 48, -1, -2, -2, 4), PartPose.offset(5, 2, 0));
        r.addOrReplaceChild("right_arm_slim", limb(0, 64, 16, 64, -2, -2, -2, 3), PartPose.offset(-5, 2.5F, 0));
        r.addOrReplaceChild("left_arm_slim", limb(32, 64, 48, 64, -1, -2, -2, 3), PartPose.offset(5, 2.5F, 0));
        PartDefinition rl = r.addOrReplaceChild("right_leg", limb(0, 16, 0, 32, -2, 0, -2, 4), PartPose.offset(-1.9F, 12, 0));
        PartDefinition ll = r.addOrReplaceChild("left_leg", limb(16, 48, 0, 48, -2, 0, -2, 4), PartPose.offset(1.9F, 12, 0));
        //volumes de la tete (coordonnees de gear.png : T:village/habitant_skins.py GEAR)
        head.addOrReplaceChild("g_straw_crown", box(0, 0, -4, -11, -4, 8, 3, 8, 0.2F), PartPose.ZERO);
        head.addOrReplaceChild("g_straw_brim", box(0, 11, -7, -8.6F, -7, 14, 1, 14, 0), PartPose.ZERO);
        head.addOrReplaceChild("g_cap_crown", box(32, 0, -4, -9, -4, 8, 2, 8, 0.6F), PartPose.ZERO);
        head.addOrReplaceChild("g_cap_visor", box(0, 26, -4, -8.4F, -8.2F, 8, 1, 4, 0), PartPose.ZERO);
        head.addOrReplaceChild("g_bucket_crown", box(0, 31, -4.5F, -10.5F, -4.5F, 9, 3, 9, 0), PartPose.ZERO);
        head.addOrReplaceChild("g_bucket_brim", box(0, 43, -5.5F, -8, -5.5F, 11, 1, 11, 0), PartPose.ZERO);
        head.addOrReplaceChild("g_felt_crown", box(36, 31, -3.5F, -11, -3.5F, 7, 3, 7, 0), PartPose.ZERO);
        head.addOrReplaceChild("g_felt_brim", box(0, 55, -6, -8.5F, -6, 12, 1, 12, 0), PartPose.ZERO);
        head.addOrReplaceChild("g_bun", box(44, 43, -2, -9, 2.5F, 4, 3, 3, 0), PartPose.ZERO);
        head.addOrReplaceChild("g_braid", box(56, 49, -1, -3, 4, 2, 8, 2, 0), PartPose.rotation(0.15F, 0, 0));
        head.addOrReplaceChild("g_long_hair", box(0, 68, -4, -8, 4, 8, 10, 1, 0), PartPose.ZERO);
        head.addOrReplaceChild("g_beard", box(24, 26, -3, -1.2F, -4.9F, 6, 2, 2, 0), PartPose.ZERO);
        //volumes du corps
        body.addOrReplaceChild("g_apron", box(18, 68, -4, 6, -3.3F, 8, 10, 1, 0), PartPose.ZERO);
        body.addOrReplaceChild("g_satchel", box(36, 68, -5.5F, 8, 2.2F, 4, 5, 2, 0), PartPose.ZERO);
        body.addOrReplaceChild("g_hammer_handle", box(48, 68, -3.6F, 10, -3.2F, 1, 6, 1, 0), PartPose.ZERO);
        body.addOrReplaceChild("g_hammer_head", box(52, 68, -4.6F, 9, -3.7F, 3, 2, 2, 0), PartPose.ZERO);
        PartDefinition tool = body.addOrReplaceChild("g_tool", CubeListBuilder.create(), PartPose.offsetAndRotation(0, 5, 2.8F, 0, 0, 0.7F));
        tool.addOrReplaceChild("handle", box(0, 79, -0.5F, -8, -0.5F, 1, 14, 1, 0), PartPose.ZERO);
        tool.addOrReplaceChild("blade", box(4, 79, -3.5F, -8.5F, -0.5F, 4, 2, 1, 0), PartPose.ZERO);
        head.addOrReplaceChild("g_ponytail", box(20, 80, -1, -6.4F, 4.2F, 2, 7, 2, 0.15F), PartPose.rotation(0.2F, 0, 0));
        head.addOrReplaceChild("g_quiff", box(30, 80, -4, -9.3F, -4.5F, 8, 2, 3, 0.05F), PartPose.ZERO);
        //1.1.0 (lot 19) : visage en volume, vetements portes (coordonnees : T:village/habitant_skins.py WEAR, NOSE, EARS)
        head.addOrReplaceChild("w_nose", box(0, 0, -1, -3.9F, -4.8F, 2, 2, 1, -0.12F), PartPose.ZERO);
        head.addOrReplaceChild("w_ears", box(24, 0, -4.7F, -4.7F, -0.6F, 1, 2, 2, -0.1F).texOffs(24, 0).addBox(3.7F, -4.7F, -0.6F, 1, 2, 2,
              new CubeDeformation(-0.1F)), PartPose.ZERO);
        head.addOrReplaceChild("w_kerchief", box(0, 0, -4, -8, -4, 8, 8, 8, 0.72F), PartPose.ZERO);
        head.addOrReplaceChild("w_knot", box(52, 51, -1.5F, -2.4F, 4.5F, 3, 2, 1, 0), PartPose.ZERO);
        head.addOrReplaceChild("w_beanie", box(32, 0, -4, -9, -4, 8, 4, 8, 0.75F), PartPose.ZERO);
        body.addOrReplaceChild("w_hood", box(22, 16, -4.5F, -1.1F, 1.3F, 9, 3, 3, 0), PartPose.ZERO);
        body.addOrReplaceChild("w_scarf", box(22, 23, -4.5F, -0.9F, -3, 9, 2, 6, 0), PartPose.ZERO);
        body.addOrReplaceChild("w_scarf_tail", box(46, 16, 1.2F, 0.8F, -3.3F, 2, 5, 1, 0), PartPose.rotation(0, 0, -0.08F));
        body.addOrReplaceChild("w_cloak", box(0, 16, -5, 0.3F, 2.4F, 10, 15, 1, 0), PartPose.rotation(0.05F, 0, 0));
        body.addOrReplaceChild("w_shawl", box(24, 44, -4.5F, -0.3F, -2.5F, 9, 5, 5, 0.2F), PartPose.ZERO);
        body.addOrReplaceChild("w_skirt_top", box(32, 32, -4, 10, -2, 8, 5, 4, 0.55F), PartPose.ZERO);
        body.addOrReplaceChild("w_skirt_low", box(0, 32, -5, 0, -3, 10, 6, 6, 0.05F), PartPose.offset(0, 14.8F, 0));
        body.addOrReplaceChild("w_tunic_skirt", box(0, 44, -4, 11.4F, -2, 8, 5, 4, 0.42F), PartPose.ZERO);
        body.addOrReplaceChild("w_pouch", box(52, 44, 3.6F, 10.4F, -1.4F, 2, 3, 3, 0), PartPose.ZERO);
        rl.addOrReplaceChild("w_cuff_r", box(0, 55, -2, 7.4F, -2, 4, 2, 4, 0.3F), PartPose.ZERO);
        ll.addOrReplaceChild("w_cuff_l", box(16, 55, -2, 7.4F, -2, 4, 2, 4, 0.3F), PartPose.ZERO);
        return LayerDefinition.create(mesh, 64, 96);
    }

    @Override
    public @NotNull ModelPart root() {
        return root;
    }

    /** Bras fins (femmes) ou larges. */
    public void slim(boolean s) {
        slim = s;
    }

    /** 1.1.0 (lot 19) : jupe longue : petits pas, et le bas de la jupe suit les jambes. */
    public void skirt(boolean s) {
        skirt = s;
    }

    private ModelPart rightArm() {
        return slim ? rightArmSlim : rightArm;
    }

    private ModelPart leftArm() {
        return slim ? leftArmSlim : leftArm;
    }

    /** Passe du corps : membres visibles, volumes caches. */
    public void body() {
        head.visible = body.visible = rightLeg.visible = leftLeg.visible = true;
        head.skipDraw = body.skipDraw = rightLeg.skipDraw = leftLeg.skipDraw = false;
        rightArm.visible = leftArm.visible = !slim;
        rightArmSlim.visible = leftArmSlim.visible = slim;
        for (ModelPart p : gear.values()) {
            p.visible = false;
        }
    }

    /** Passe des volumes : seuls ceux-ci sont dessines (tete et corps portent les volumes mais ne sont pas dessines). */
    public void gear(Set<String> shown) {
        head.visible = body.visible = rightLeg.visible = leftLeg.visible = true;
        head.skipDraw = body.skipDraw = rightLeg.skipDraw = leftLeg.skipDraw = true;
        rightArm.visible = leftArm.visible = rightArmSlim.visible = leftArmSlim.visible = false;
        for (Map.Entry<String, ModelPart> e : gear.entrySet()) {
            e.getValue().visible = shown.contains(e.getKey());
        }
    }

    @Override
    public void setupAnim(@NotNull T e, float limb, float amount, float age, float yaw, float pitch) {
        root.getAllParts().forEach(ModelPart::resetPose);
        head.yRot = yaw * Mth.DEG_TO_RAD;
        head.xRot = pitch * Mth.DEG_TO_RAD;
        if (e.isBaby()) {
            head.xScale = head.yScale = head.zScale = 1.25F;
        }
        if (e.getUnhappyCounter() > 0) {
            head.zRot = 0.3F * Mth.sin(0.45F * age);
            head.xRot = 0.4F;
        }
        ModelPart ra = rightArm(), la = leftArm();
        //marche : jambes et bras opposes
        float swing = Mth.cos(limb * 0.6662F);
        float stride = skirt ? 0.42F : 0.7F;
        rightLeg.xRot = swing * stride * amount;
        leftLeg.xRot = -rightLeg.xRot;
        ModelPart low = gear.get("skirt_low"), cloak = gear.get("cloak"), tail = gear.get("ponytail");
        if (low != null) {
            low.zScale = 1 + Math.abs(Mth.sin(rightLeg.xRot)) * 1.35F;
            low.zRot = Mth.cos(limb * 0.6662F) * 0.05F * amount;
        }
        if (cloak != null) {
            cloak.xRot = 0.05F + amount * 0.45F + Mth.sin(age * 0.06F) * 0.015F;
        }
        if (tail != null) {
            tail.xRot = 0.2F + amount * 0.25F * Math.abs(swing);
            tail.zRot = Mth.sin(limb * 0.6662F) * 0.18F * amount;
        }
        ra.xRot = -swing * amount * 0.8F;
        la.xRot = swing * amount * 0.8F;
        //respiration et balancement au repos
        ra.zRot = Mth.cos(age * 0.09F) * 0.04F + 0.05F;
        la.zRot = -(Mth.cos(age * 0.09F) * 0.04F + 0.05F);
        ra.xRot += Mth.sin(age * 0.067F) * 0.04F;
        la.xRot -= Mth.sin(age * 0.067F) * 0.04F;
        idle(e, ra, la, amount, age);
        //assis (monture) : jambes en avant
        if (riding) {
            rightLeg.xRot = leftLeg.xRot = -1.4F;
            rightLeg.yRot = 0.3F;
            leftLeg.yRot = -0.3F;
        }
        //objet en main : bras un peu leve
        if (!e.getMainHandItem().isEmpty()) {
            ra.xRot = ra.xRot * 0.5F - Mth.PI / 10F;
        }
        //geste (coup d'outil, travail)
        if (attackTime > 0) {
            float t = attackTime;
            float s = Mth.sin(Mth.sqrt(t) * Mth.PI);
            body.yRot = Mth.sin(Mth.sqrt(t) * Mth.TWO_PI) * 0.2F;
            ra.xRot -= Mth.sin(t * Mth.PI) * 1.2F + s * 0.4F;
            ra.yRot += body.yRot;
            la.yRot += body.yRot;
        }
        //les bras de l'autre largeur suivent (l'objet en main est pris sur le bras visible)
        turn(slim ? rightArm : rightArmSlim, ra);
        turn(slim ? leftArm : leftArmSlim, la);
    }

    /**
     * 1.1.0 (lot 19) : a l'arret, mains vides, chacun prend de temps en temps sa pose (bras croises, mains dans le dos, main sur la hanche) ;
     * une periode de 20 s environ, decalee par l'identifiant, entree et sortie en une seconde. Client seulement, rien n'est envoye.
     */
    private void idle(T e, ModelPart ra, ModelPart la, float amount, float age) {
        if (riding || amount > 0.05F || attackTime > 0 || !e.getMainHandItem().isEmpty() || e.isBaby() || e.isSleeping()) {
            return;
        }
        float t = (age + (e.getId() * 97 & 1023)) % 400;
        float k = Mth.clamp(Math.min(t / 20, (260 - t) / 20), 0, 1);
        if (k <= 0) {
            return;
        }
        k = k * k * (3 - 2 * k) * (1 - amount * 20);
        switch (e.look().pose()) {
            case 0 -> {
                //bras croises
                pose(ra, k, -0.95F, -0.62F, 0.05F);
                pose(la, k, -0.85F, 0.66F, -0.05F);
            }
            case 1 -> {
                //mains dans le dos
                pose(ra, k, 0.55F, 0.35F, -0.22F);
                pose(la, k, 0.6F, -0.35F, 0.22F);
            }
            case 2 -> pose(ra, k, -0.25F, 0.75F, 0.62F);
            default -> {
            }
        }
    }

    private static void pose(ModelPart p, float k, float x, float y, float z) {
        p.xRot = Mth.lerp(k, p.xRot, x);
        p.yRot = Mth.lerp(k, p.yRot, y);
        p.zRot = Mth.lerp(k, p.zRot, z);
    }

    private static void turn(ModelPart to, ModelPart from) {
        to.xRot = from.xRot;
        to.yRot = from.yRot;
        to.zRot = from.zRot;
    }

    @Override
    public @NotNull ModelPart getHead() {
        return head;
    }

    @Override
    public void translateToHand(@NotNull HumanoidArm arm, @NotNull PoseStack pose) {
        ModelPart p = arm == HumanoidArm.LEFT ? leftArm() : rightArm();
        if (slim) {
            float f = 0.5F * (arm == HumanoidArm.RIGHT ? 1 : -1);
            p.x += f;
            p.translateAndRotate(pose);
            p.x -= f;
        } else {
            p.translateAndRotate(pose);
        }
    }
}
