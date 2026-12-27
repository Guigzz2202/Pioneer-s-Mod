package fr.pioneers.society.village.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import fr.pioneers.Pioneers;
import fr.pioneers.core.profile.RpActions;
import fr.pioneers.core.profile.RpNet;
import fr.pioneers.society.village.hall.HallBlocks;
import fr.pioneers.society.village.parcel.ParcelType;
import fr.pioneers.society.village.parcel.SurveyorCordItem;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 1.1.0 (lot 2) : contours des parcelles quand le joueur tient le Cordeau : couleur du type (rouge si la parcelle est en defaut), parcelles des
 * autres villages en gris, et le premier coin pose en cours de trace. Les contours sont demandes au serveur toutes les deux secondes tant que
 * le Cordeau est en main ({@code PARCEL_REQUEST}), jamais sinon.
 */
@Mod.EventBusSubscriber(modid = Pioneers.MODID, value = Dist.CLIENT)
public final class ParcelClient {

    record Box(AABB box, int color) {
    }

    private static final List<Box> BOXES = new ArrayList<>();
    /** 1.1.0 (lot 10) : contours montres un moment (bouton « Montrer »), meme sans Cordeau en main : boite et heure de fin. */
    private static final List<Box> SHOWN = new ArrayList<>();
    private static final List<Long> SHOWN_UNTIL = new ArrayList<>();
    private static long nextAsk;

    private ParcelClient() {
    }

    public static void handlers() {
        fr.pioneers.society.rp.client.RpClient.on(RpActions.PARCELS, ParcelClient::read);
        fr.pioneers.society.rp.client.RpClient.on(RpActions.JOB_VIEW, JobScreen::receive);
        fr.pioneers.society.rp.client.RpClient.on(RpActions.PARCEL_VIEW, ParcelScreen::receive);
        fr.pioneers.society.rp.client.RpClient.on(RpActions.HIGHLIGHT, ParcelClient::highlight);
        fr.pioneers.society.rp.client.RpClient.on(RpActions.VILLAGE_MAP, VillageMapData::receive);
        //1.1.0 (lot 11) : onglet Village du Carnet
        fr.pioneers.society.rp.client.NotebookScreen.register(new VillageTab());
        fr.pioneers.society.rp.client.RpClient.on(RpActions.HALL_VIEW, t -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc.screen instanceof HallScreen h) {
                h.read(t);
            } else {
                mc.setScreen(new HallScreen(t));
            }
        });
    }

    static void read(CompoundTag t) {
        BOXES.clear();
        ListTag l = t.getList("parcels", Tag.TAG_COMPOUND);
        for (int i = 0; i < l.size(); i++) {
            CompoundTag c = l.getCompound(i);
            int[] b = c.getIntArray("box");
            if (b.length != 6) {
                continue;
            }
            int color;
            if (c.contains("fault")) {
                color = 0xE04030;
            } else if (!c.getBoolean("mine")) {
                color = 0x909090;
            } else {
                color = ParcelType.byId(c.getString("type")).color;
            }
            BOXES.add(new Box(new AABB(b[0], b[1], b[2], b[3] + 1, b[4] + 1, b[5] + 1), color));
        }
    }

    static void highlight(CompoundTag t) {
        int[] b = t.getIntArray("box");
        Minecraft mc = Minecraft.getInstance();
        if (b.length != 6 || mc.level == null) {
            return;
        }
        SHOWN.add(new Box(new AABB(b[0], b[1], b[2], b[3] + 1, b[4] + 1, b[5] + 1), t.getInt("color")));
        SHOWN_UNTIL.add(mc.level.getGameTime() + t.getInt("ticks"));
        while (SHOWN.size() > 8) {
            SHOWN.remove(0);
            SHOWN_UNTIL.remove(0);
        }
    }

    private static boolean holding(Player p) {
        return p.getMainHandItem().is(HallBlocks.SURVEYOR_CORD.get()) || p.getOffhandItem().is(HallBlocks.SURVEYOR_CORD.get());
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            BOXES.clear();
            return;
        }
        if (!holding(mc.player)) {
            return;
        }
        long now = mc.level.getGameTime();
        if (now >= nextAsk || now < nextAsk - 400) {
            nextAsk = now + 40;
            RpNet.toServer(RpActions.PARCEL_REQUEST, new CompoundTag());
        }
    }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            return;
        }
        long now = mc.level.getGameTime();
        for (int i = SHOWN.size() - 1; i >= 0; i--) {
            if (now >= SHOWN_UNTIL.get(i) || now < SHOWN_UNTIL.get(i) - 12000) {
                SHOWN.remove(i);
                SHOWN_UNTIL.remove(i);
            }
        }
        boolean hold = holding(mc.player);
        if (!hold && SHOWN.isEmpty()) {
            return;
        }
        PoseStack ps = event.getPoseStack();
        Vec3 cam = event.getCamera().getPosition();
        MultiBufferSource.BufferSource src = mc.renderBuffers().bufferSource();
        VertexConsumer vc = src.getBuffer(RenderType.lines());
        ps.pushPose();
        ps.translate(-cam.x, -cam.y, -cam.z);
        for (Box b : hold ? BOXES : List.<Box>of()) {
            float r = (b.color >> 16 & 255) / 255F, g = (b.color >> 8 & 255) / 255F, bl = (b.color & 255) / 255F;
            LevelRenderer.renderLineBox(ps, vc, b.box.inflate(0.01), r, g, bl, 0.9F);
        }
        for (Box b : SHOWN) {
            float r = (b.color >> 16 & 255) / 255F, g = (b.color >> 8 & 255) / 255F, bl = (b.color & 255) / 255F;
            LevelRenderer.renderLineBox(ps, vc, b.box.inflate(0.03), r, g, bl, 1F);
        }
        if (!hold) {
            ps.popPose();
            src.endBatch(RenderType.lines());
            return;
        }
        ItemStack held = mc.player.getMainHandItem().is(HallBlocks.SURVEYOR_CORD.get()) ? mc.player.getMainHandItem() : mc.player.getOffhandItem();
        BlockPos corner = SurveyorCordItem.corner(held);
        if (corner != null) {
            LevelRenderer.renderLineBox(ps, vc, new AABB(corner).inflate(0.02), 1F, 1F, 0.3F, 1F);
        }
        ps.popPose();
        src.endBatch(RenderType.lines());
    }
}
