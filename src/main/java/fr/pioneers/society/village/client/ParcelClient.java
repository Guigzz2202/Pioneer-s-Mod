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
import net.minecraft.util.Mth;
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
        SHOWN.add(new Box(new AABB(b[0], b[1], b[2], b[3] + 1, b[4] + 1, b[5] + 1), Math.max(b[1], Math.min(b[4], mc.player.getBlockY())), t.getInt("color"), null, null, true));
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

    /**
     * 1.1.0 (lot 20, Guillaume : « il faut que les parcelles se forment en coin et non en rectangle car cela prete a confusion ») : une parcelle
     * est marquee a ses QUATRE COINS : un piquet et deux equerres au sol, comme un terrain borne par un geometre. Plus de cadre ferme ni de
     * boite autour du batiment. {@code post} : hauteur des piquets.
     */
    private static void corners(PoseStack ps, VertexConsumer vc, AABB b, double base, double post, float r, float g, float bl) {
        double w = 0.09;
        b = b.inflate(0.02);
        double ax = arm(b.getXsize()), az = arm(b.getZsize());
        for (int c = 0; c < 4; c++) {
            boolean east = (c & 1) != 0, south = (c & 2) != 0;
            double x = east ? b.maxX : b.minX, z = south ? b.maxZ : b.minZ, dx = east ? -1 : 1, dz = south ? -1 : 1;
            double y = ground(Mth.floor(x + dx * 0.5), (int) Math.floor(base), Mth.floor(z + dz * 0.5)) + 0.02;
            beam(ps, vc, x, y, z, x + dx * w, y + post, z + dz * w, r, g, bl, 0.95F);
            beam(ps, vc, x + dx * w, y, z, x + dx * ax, y + w, z + dz * w, r, g, bl, 0.95F);
            beam(ps, vc, x, y, z + dz * w, x + dx * w, y + w, z + dz * az, r, g, bl, 0.95F);
        }
    }

    private static final BlockPos.MutableBlockPos AT = new BlockPos.MutableBlockPos();

    /** Sol sous un coin (terrain en pente) : premier bloc libre a 3 blocs au plus de la base ; sinon la base (coin dans un mur). */
    private static int ground(int x, int base, int z) {
        net.minecraft.client.multiplayer.ClientLevel level = Minecraft.getInstance().level;
        if (free(level, x, base, z)) {
            for (int y = base; y > base - 4; y--) {
                if (!free(level, x, y - 1, z)) {
                    return y;
                }
            }
            return base;
        }
        for (int y = base + 1; y <= base + 3; y++) {
            if (free(level, x, y, z)) {
                return y;
            }
        }
        return base;
    }

    private static boolean free(net.minecraft.client.multiplayer.ClientLevel level, int x, int y, int z) {
        return level.getBlockState(AT.set(x, y, z)).getCollisionShape(level, AT).isEmpty();
    }

    /** Longueur d'une equerre : le quart du cote, de 0,75 a 3 blocs (jamais assez pour se rejoindre). */
    private static double arm(double side) {
        return Math.min(side * 0.4, Math.max(0.75, Math.min(3, side / 4)));
    }

    /** Une petite poutre pleine (type de rendu vanilla des boites de mise au point). */
    private static void beam(PoseStack ps, VertexConsumer vc, double x0, double y0, double z0, double x1, double y1, double z1, float r, float g, float b,
                             float a) {
        LevelRenderer.addChainedFilledBoxVertices(ps, vc, Math.min(x0, x1), y0, Math.min(z0, z1), Math.max(x0, x1), y1, Math.max(z0, z1), r, g, b, a);
    }

    /** Limite d'un village sur un cote de chunk : un trait au sol et deux pieux (lot 20 : plus de grillage). */
    private static void side(PoseStack ps, VertexConsumer vc, int x0, int z0, int x1, int z1, double y, float r, float g, float b) {
        LevelRenderer.renderLineBox(ps, vc, x0, y + 0.05, z0, x1, y + 0.05, z1, r, g, b, 0.8F);
        LevelRenderer.renderLineBox(ps, vc, x0, y - 6, z0, x0, y + 6, z0, r, g, b, 0.7F);
        LevelRenderer.renderLineBox(ps, vc, x1, y - 6, z1, x1, y + 6, z1, r, g, b, 0.7F);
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
        ps.pushPose();
        ps.translate(-cam.x, -cam.y, -cam.z);
        //1) les coins, pleins (un seul tampon ouvert a la fois)
        VertexConsumer solid = src.getBuffer(RenderType.debugFilledBox());
        for (Box b : hold ? BOXES : List.<Box>of()) {
            corners(ps, solid, b.box, b.base, b.fault == null ? 1.5 : 2.5, (b.color >> 16 & 255) / 255F, (b.color >> 8 & 255) / 255F, (b.color & 255) / 255F);
        }
        for (Box b : SHOWN) {
            corners(ps, solid, b.box, b.base, 3, (b.color >> 16 & 255) / 255F, (b.color >> 8 & 255) / 255F, (b.color & 255) / 255F);
        }
        BlockPos corner = hold ? corner(mc) : null, at = corner == null ? null : aimed(mc);
        if (at != null) {
            AABB q = traced(corner, at);
            boolean bad = ParcelRules.sizeFault((int) q.getXsize(), (int) q.getZsize()) != null || growth(q) < 0;
            boolean warn = touched(q) != null;
            corners(ps, solid, q, q.minY + ParcelType.UNTYPED.down, 2, bad || warn ? 1F : 0.35F, bad ? 0.25F : warn ? 0.8F : 1F, bad || warn ? 0.2F : 0.5F);
        }
        src.endBatch(RenderType.debugFilledBox());
        if (hold) {
            //2) limites des villages (dore : le mien ; gris : un autre) et premier coin pose
            VertexConsumer vc = src.getBuffer(RenderType.lines());
            double y = Math.floor(mc.player.getY());
            borders(ps, vc, OWN, y, 1F, 0.8F, 0.25F);
            borders(ps, vc, OTHERS, y, 0.6F, 0.6F, 0.6F);
            if (corner != null) {
                LevelRenderer.renderLineBox(ps, vc, new AABB(corner).inflate(0.02), 1F, 1F, 0.3F, 1F);
            }
            src.endBatch(RenderType.lines());
        }
        ps.popPose();
    }
}
