package fr.pioneers.society.habitant.client;

import com.mojang.blaze3d.vertex.PoseStack;
import fr.pioneers.society.habitant.HabitantEntity;
import net.minecraft.client.model.ArmedModel;
import net.minecraft.client.model.HeadedModel;
import net.minecraft.client.model.HierarchicalModel;
import net.minecraft.client.model.VillagerHeadModel;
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
 * 1.1.0 (lot 1) : MODELE de l'Habitant : la tete, le chapeau, le nez, le corps et la robe du villageois vanilla (memes coordonnees de
 * texture : textures de biome, de metier et marque du peuple s'appliquent telles quelles), mais deux BRAS LIBRES (manches du villageois,
 * mains couleur de peau) qui portent l'objet de l'habitant et font ses gestes : marche, balancement au repos, coup (outil), tete qui
 * secoue quand il est mecontent.
 */
public class HabitantModel<T extends HabitantEntity> extends HierarchicalModel<T> implements HeadedModel, VillagerHeadModel, ArmedModel {

    private final ModelPart root, head, hat, hatRim, rightArm, leftArm, rightLeg, leftLeg;

    public HabitantModel(ModelPart root) {
        this.root = root;
        head = root.getChild("head");
        hat = head.getChild("hat");
        hatRim = hat.getChild("hat_rim");
        rightArm = root.getChild("right_arm");
        leftArm = root.getChild("left_arm");
        rightLeg = root.getChild("right_leg");
        leftLeg = root.getChild("left_leg");
    }

    public static LayerDefinition create() {
        MeshDefinition mesh = new MeshDefinition();
        PartDefinition r = mesh.getRoot();
        PartDefinition head = r.addOrReplaceChild("head", CubeListBuilder.create().texOffs(0, 0).addBox(-4, -10, -4, 8, 10, 8), PartPose.ZERO);
        PartDefinition hat = head.addOrReplaceChild("hat", CubeListBuilder.create().texOffs(32, 0)
              .addBox(-4, -10, -4, 8, 10, 8, new CubeDeformation(0.51F)), PartPose.ZERO);
        hat.addOrReplaceChild("hat_rim", CubeListBuilder.create().texOffs(30, 47).addBox(-8, -8, -6, 16, 16, 1),
              PartPose.rotation(-Mth.HALF_PI, 0, 0));
        head.addOrReplaceChild("nose", CubeListBuilder.create().texOffs(24, 0).addBox(-1, -1, -6, 2, 4, 2), PartPose.offset(0, -2, 0));
        PartDefinition body = r.addOrReplaceChild("body", CubeListBuilder.create().texOffs(16, 20).addBox(-4, 0, -3, 8, 12, 6), PartPose.ZERO);
        body.addOrReplaceChild("jacket", CubeListBuilder.create().texOffs(0, 38).addBox(-4, 0, -3, 8, 20, 6, new CubeDeformation(0.5F)),
              PartPose.ZERO);
        //manches du villageois (8 px), mains prises dans la peau du cote et de l'arriere de la tete
        PartDefinition ra = r.addOrReplaceChild("right_arm", CubeListBuilder.create().texOffs(44, 22).addBox(-2, -2, -2, 4, 8, 4),
              PartPose.offset(-6, 2, 0));
        ra.addOrReplaceChild("right_hand", CubeListBuilder.create().texOffs(16, 14).addBox(-1.5F, 6, -1.5F, 3, 2, 3), PartPose.ZERO);
        PartDefinition la = r.addOrReplaceChild("left_arm", CubeListBuilder.create().texOffs(44, 22).mirror().addBox(-2, -2, -2, 4, 8, 4),
              PartPose.offset(6, 2, 0));
        la.addOrReplaceChild("left_hand", CubeListBuilder.create().texOffs(16, 14).mirror().addBox(-1.5F, 6, -1.5F, 3, 2, 3), PartPose.ZERO);
        r.addOrReplaceChild("right_leg", CubeListBuilder.create().texOffs(0, 22).addBox(-2, 0, -2, 4, 12, 4), PartPose.offset(-2, 12, 0));
        r.addOrReplaceChild("left_leg", CubeListBuilder.create().texOffs(0, 22).mirror().addBox(-2, 0, -2, 4, 12, 4), PartPose.offset(2, 12, 0));
        return LayerDefinition.create(mesh, 64, 64);
    }

    @Override
    public @NotNull ModelPart root() {
        return root;
    }

    @Override
    public void setupAnim(@NotNull T e, float limb, float amount, float age, float yaw, float pitch) {
        root.getAllParts().forEach(ModelPart::resetPose);
        head.yRot = yaw * Mth.DEG_TO_RAD;
        head.xRot = pitch * Mth.DEG_TO_RAD;
        if (e.getUnhappyCounter() > 0) {
            head.zRot = 0.3F * Mth.sin(0.45F * age);
            head.xRot = 0.4F;
        }
        //marche : jambes et bras opposes
        float swing = Mth.cos(limb * 0.6662F);
        rightLeg.xRot = swing * 1.4F * amount * 0.5F;
        leftLeg.xRot = -swing * 1.4F * amount * 0.5F;
        rightArm.xRot = -swing * amount;
        leftArm.xRot = swing * amount;
        //balancement au repos
        rightArm.zRot = Mth.cos(age * 0.09F) * 0.05F + 0.05F;
        leftArm.zRot = -(Mth.cos(age * 0.09F) * 0.05F + 0.05F);
        rightArm.xRot += Mth.sin(age * 0.067F) * 0.05F;
        leftArm.xRot -= Mth.sin(age * 0.067F) * 0.05F;
        //objet en main : bras un peu leve
        if (!e.getMainHandItem().isEmpty()) {
            rightArm.xRot = rightArm.xRot * 0.5F - Mth.PI / 10F;
        }
        //geste (coup d'outil, travail)
        if (attackTime > 0) {
            float t = attackTime;
            float s = Mth.sin(Mth.sqrt(t) * Mth.PI);
            rightArm.xRot -= Mth.sin(t * Mth.PI) * 1.2F + s * 0.4F;
            rightArm.yRot += Mth.sin(Mth.sqrt(t) * Mth.TWO_PI) * 0.2F;
        }
    }

    @Override
    public @NotNull ModelPart getHead() {
        return head;
    }

    @Override
    public void hatVisible(boolean visible) {
        head.visible = visible;
        hat.visible = visible;
        hatRim.visible = visible;
    }

    @Override
    public void translateToHand(@NotNull HumanoidArm arm, @NotNull PoseStack pose) {
        (arm == HumanoidArm.LEFT ? leftArm : rightArm).translateAndRotate(pose);
        //bras de 8 px (et non 12) : l'objet remonte de 2 px
        pose.translate(0, -0.125F, 0);
    }
}
