package fr.pioneers.society.village.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import fr.pioneers.Pioneers;
import fr.pioneers.core.profile.RpActions;
import fr.pioneers.core.profile.RpNet;
import fr.pioneers.society.village.hall.HallBlocks;
import fr.pioneers.society.village.parcel.ParcelRules;
import fr.pioneers.society.village.parcel.ParcelType;
import fr.pioneers.society.village.parcel.SurveyorCordItem;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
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

    record Box(AABB box, int base, int color, @Nullable Component name, @Nullable String fault, boolean mine) {
    }

    /** 1.1.0 (lot 18) : chunks des villages geres et des autres villages, autour du joueur (frontieres dessinees avec le Cordeau). */
    private static final LongOpenHashSet OWN = new LongOpenHashSet(), OTHERS = new LongOpenHashSet();
    /** Aide au-dessus de la barre d'objets : pas avant cette heure (elle ne couvre pas un message du serveur). */
    private static long quietUntil, nextText;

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
        OWN.clear();
        OTHERS.clear();
        for (long c : t.getLongArray("own")) {
            OWN.add(c);
        }
        for (long c : t.getLongArray("others")) {
            OTHERS.add(c);
        }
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
            BOXES.add(new Box(new AABB(b[0], b[1], b[2], b[3] + 1, b[4] + 1, b[5] + 1), c.getInt("base"), color,
                  Component.Serializer.fromJson(c.getString("name")), c.contains("fault") ? c.getString("fault") : null, c.getBoolean("mine")));
        }
    }

    static void highlight(CompoundTag t) {
        int[] b = t.getIntArray("box");
        Minecraft mc = Minecraft.getInstance();
        if (b.length != 6 || mc.level == null) {
            return;
        }
        SHOWN.add(new Box(new AABB(b[0], b[1], b[2], b[3] + 1, b[4] + 1, b[5] + 1), b[1], t.getInt("color"), null, null, true));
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
        if (mc.options.keyUse.isDown()) {
            quietUntil = now + 50;
        }
        if (now >= nextText || now < nextText - 100) {
            nextText = now + 5;
            help(mc, now);
        }
    }

    /** Bloc vise (32 blocs au plus : le deuxieme coin se voit de loin), ou null. */
    @Nullable
    private static BlockPos aimed(Minecraft mc) {
        return mc.player.pick(32, 1, false) instanceof BlockHitResult h && h.getType() == HitResult.Type.BLOCK ? h.getBlockPos() : null;
    }

    @Nullable
    private static BlockPos corner(Minecraft mc) {
        ItemStack held = mc.player.getMainHandItem().is(HallBlocks.SURVEYOR_CORD.get()) ? mc.player.getMainHandItem() : mc.player.getOffhandItem();
        return SurveyorCordItem.corner(held);
    }

    /** Boite du trace en cours, du premier coin au bloc vise (hauteurs d'une parcelle libre). */
    private static AABB traced(BlockPos a, BlockPos b) {
        int base = Math.min(a.getY(), b.getY()) + 1;
        return new AABB(Math.min(a.getX(), b.getX()), base - ParcelType.UNTYPED.down, Math.min(a.getZ(), b.getZ()), Math.max(a.getX(), b.getX()) + 1,
              base + ParcelType.UNTYPED.up + 1, Math.max(a.getZ(), b.getZ()) + 1);
    }

    /** Chunks de ce trace hors du village ; -1 : l'un d'eux est a un autre village. */
    private static int growth(AABB q) {
        int n = 0;
        for (int cx = (int) q.minX >> 4; cx <= (int) q.maxX - 1 >> 4; cx++) {
            for (int cz = (int) q.minZ >> 4; cz <= (int) q.maxZ - 1 >> 4; cz++) {
                long c = ChunkPos.asLong(cx, cz);
                if (OTHERS.contains(c)) {
                    return -1;
                }
                if (!OWN.contains(c)) {
                    n++;
                }
            }
        }
        return n;
    }

    @Nullable
    private static Box touched(AABB q) {
        for (Box b : BOXES) {
            if (b.box.intersects(q)) {
                return b;
            }
        }
        return null;
    }

    /** 1.1.0 (lot 18) : une ligne d'aide tant que le Cordeau est en main : la parcelle visee, ou ce que donnera le trace en cours. */
    private static void help(Minecraft mc, long now) {
        BlockPos at = aimed(mc), a = corner(mc);
        if (at == null || now < quietUntil && a == null) {
            return;
        }
        Component line;
        if (a == null) {
            Box best = null;
            Vec3 p = Vec3.atCenterOf(at.above());
            for (Box b : BOXES) {
                if (b.box.contains(p) && (best == null || b.box.getXsize() * b.box.getZsize() < best.box.getXsize() * best.box.getZsize())) {
                    best = b;
                }
            }
            if (best != null) {
                Component state = best.fault == null ? Component.translatable("parcel.pioneers.ok") : Component.translatable("parcel.pioneers.fault." + best.fault);
                line = Component.translatable("parcel.pioneers.cord.parcel", best.name == null ? Component.empty() : best.name, (int) best.box.getXsize(),
                      (int) best.box.getZsize(), state).withStyle(best.fault == null ? ChatFormatting.GREEN : ChatFormatting.RED);
            } else {
                boolean in = OWN.contains(ChunkPos.asLong(at.getX() >> 4, at.getZ() >> 4));
                line = Component.translatable(in ? "parcel.pioneers.cord.start" : "parcel.pioneers.cord.outside");
            }
        } else {
            AABB q = traced(a, at);
            int w = (int) q.getXsize(), d = (int) q.getZsize(), grow = growth(q);
            String size = ParcelRules.sizeFault(w, d);
            Box hit = touched(q);
            MutableComponent c = Component.literal(w + " × " + d + " · ");
            if (size != null) {
                line = c.append(Component.translatable("parcel.pioneers.fault." + size)).withStyle(ChatFormatting.RED);
            } else if (grow < 0) {
                line = c.append(Component.translatable("parcel.pioneers.fault.claim_village")).withStyle(ChatFormatting.RED);
            } else if (hit != null) {
                line = c.append(Component.translatable("parcel.pioneers.cord.touches", hit.name == null ? Component.empty() : hit.name))
                        .withStyle(ChatFormatting.YELLOW);
            } else if (grow > 0) {
                line = c.append(Component.translatable("parcel.pioneers.cord.grow", grow)).withStyle(ChatFormatting.AQUA);
            } else {
                line = c.append(Component.translatable("parcel.pioneers.cord.ready")).withStyle(ChatFormatting.GREEN);
            }
        }
        mc.gui.setOverlayMessage(line, false);
    }

    /**
     * 1.1.0 (lot 18) : frontieres d'un ensemble de chunks : pieux aux coins et deux lisses sur les cotes qui donnent dehors, a hauteur du joueur.
     */
    private static void borders(PoseStack ps, VertexConsumer vc, LongOpenHashSet set, double y, float r, float g, float b) {
        for (long c : set) {
            int x = ChunkPos.getX(c), z = ChunkPos.getZ(c), x0 = x << 4, z0 = z << 4;
            if (!set.contains(ChunkPos.asLong(x - 1, z))) {
                side(ps, vc, x0, z0, x0, z0 + 16, y, r, g, b);
            }
            if (!set.contains(ChunkPos.asLong(x + 1, z))) {
                side(ps, vc, x0 + 16, z0, x0 + 16, z0 + 16, y, r, g, b);
            }
            if (!set.contains(ChunkPos.asLong(x, z - 1))) {
                side(ps, vc, x0, z0, x0 + 16, z0, y, r, g, b);
            }
            if (!set.contains(ChunkPos.asLong(x, z + 1))) {
                side(ps, vc, x0, z0 + 16, x0 + 16, z0 + 16, y, r, g, b);
            }
        }
    }

    /** 1.1.0 (lot 18) : une parcelle : son cadre au ras du sol, bien marque, sur 3 blocs de haut ; son volume entier en trait leger. */
    private static void frame(PoseStack ps, VertexConsumer vc, AABB b, double base, float r, float g, float bl) {
        double lo = Math.max(b.minY, base + 0.03), hi = Math.min(b.maxY, base + 3);
        LevelRenderer.renderLineBox(ps, vc, b.minX, lo, b.minZ, b.maxX, lo + 0.06, b.maxZ, r, g, bl, 1F);
        LevelRenderer.renderLineBox(ps, vc, b.minX, lo, b.minZ, b.maxX, Math.max(lo, hi), b.maxZ, r, g, bl, 0.9F);
        LevelRenderer.renderLineBox(ps, vc, b, r, g, bl, 0.2F);
    }

    private static void side(PoseStack ps, VertexConsumer vc, int x0, int z0, int x1, int z1, double y, float r, float g, float b) {
        for (int k = 0; k <= 4; k++) {
            double x = x0 + (x1 - x0) * k / 4.0, z = z0 + (z1 - z0) * k / 4.0;
            LevelRenderer.renderLineBox(ps, vc, x, y - 6, z, x, y + 6, z, r, g, b, k % 4 == 0 ? 0.9F : 0.35F);
        }
        LevelRenderer.renderLineBox(ps, vc, x0, y - 1, z0, x1, y - 1, z1, r, g, b, 0.8F);
        LevelRenderer.renderLineBox(ps, vc, x0, y + 3, z0, x1, y + 3, z1, r, g, b, 0.8F);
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
            frame(ps, vc, b.box.inflate(0.01), b.base, r, g, bl);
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
        //1.1.0 (lot 18) : limites des villages (dore : le mien ; gris : un autre), et le trace en cours jusqu'au bloc vise
        double y = Math.floor(mc.player.getY());
        borders(ps, vc, OWN, y, 1F, 0.8F, 0.25F);
        borders(ps, vc, OTHERS, y, 0.6F, 0.6F, 0.6F);
        BlockPos corner = corner(mc);
        if (corner != null) {
            LevelRenderer.renderLineBox(ps, vc, new AABB(corner).inflate(0.02), 1F, 1F, 0.3F, 1F);
            BlockPos at = aimed(mc);
            if (at != null) {
                AABB q = traced(corner, at);
                boolean bad = ParcelRules.sizeFault((int) q.getXsize(), (int) q.getZsize()) != null || growth(q) < 0;
                boolean warn = touched(q) != null;
                frame(ps, vc, q.inflate(0.02), q.minY + ParcelType.UNTYPED.down, bad || warn ? 1F : 0.35F, bad ? 0.25F : warn ? 0.8F : 1F,
                      bad || warn ? 0.2F : 0.5F);
            }
        }
        ps.popPose();
        src.endBatch(RenderType.lines());
    }
}
