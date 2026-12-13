package fr.pioneers.world.geology.scanner.client;

import fr.pioneers.client.gui.TextFit;
import fr.pioneers.core.Texts;
import fr.pioneers.core.network.PiNetwork;
import fr.pioneers.core.tooltip.GearTips;
import fr.pioneers.equipment.gear.electric.ElectricCharge;
import fr.pioneers.world.geology.DepositType;
import fr.pioneers.world.geology.DepositTypes;
import fr.pioneers.world.geology.scanner.DepositScannerItem;
import fr.pioneers.world.geology.scanner.PacketDepositScan;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.NotNull;

/**
 * 1.0.7 : ecran du scanner de gisements. Boitier d'acier au liseré de la couleur de son MK, ecran vert de terminal : en tete le nom, la
 * portee et l'energie ; au centre les gisements de la dimension (icone, nom ; tries par niveau de foreuse puis par nom) : un clic lance le
 * balayage ; en bas l'etat (avancement, puis gisement trouve, sa distance, sa direction et ses coordonnees).
 */
public class DepositScannerScreen extends Screen {

    static final int GREEN = 0xFF5BE36A, AMBER = 0xFFE3A23B, RED = 0xFFE35050;
    private static final int DIM = 0xFF2F7A3A, TEXT = 0xFFE0E6E0;
    private static final int W = 300, COLS = 3, CELL_W = 92, CELL_H = 18, HEAD = 40, FOOT = 34;

    private final InteractionHand hand;
    private final List<DepositType> types = new ArrayList<>();
    private int left, top, rows, h, scroll;
    private final TextFit.Hover hover = new TextFit.Hover();

    public DepositScannerScreen(InteractionHand hand) {
        super(Component.translatable("geology.pioneers.scanner.title"));
        this.hand = hand;
    }

    @Override
    protected void init() {
        types.clear();
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null) {
            for (DepositType t : DepositTypes.all()) {
                if (t.dimension() == mc.level.dimension()) {
                    types.add(t);
                }
            }
        }
        types.sort(Comparator.comparingInt(DepositType::tier).thenComparing(t -> Component.translatable(t.translationKey()).getString()));
        int needed = Math.max(1, (types.size() + COLS - 1) / COLS);
        rows = Math.max(3, Math.min(needed, (height - HEAD - FOOT - 24) / CELL_H));
        h = HEAD + rows * CELL_H + 8 + FOOT;
        left = (width - W) / 2;
        top = (height - h) / 2;
        scroll = Math.max(0, Math.min(scroll, needed - rows));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private ItemStack held() {
        Minecraft mc = Minecraft.getInstance();
        return mc.player == null ? ItemStack.EMPTY : mc.player.getItemInHand(hand);
    }

    @Override
    public void tick() {
        if (!(held().getItem() instanceof DepositScannerItem)) {
            onClose();
        }
    }

    @Override
    public void render(@NotNull GuiGraphics g, int mx, int my, float pt) {
        renderBackground(g);
        hover.at(mx, my);
        ItemStack stack = held();
        if (!(stack.getItem() instanceof DepositScannerItem scanner)) {
            return;
        }
        int accent = 0xFF000000 | GearTips.rankColor(GearTips.MK1 + scanner.mk() - 1);
        //boitier
        g.fill(left - 2, top - 2, left + W + 2, top + h + 2, 0xFF101010);
        g.fill(left, top, left + W, top + h, 0xFF30353C);
        g.fill(left, top, left + W, top + 3, accent);
        g.fill(left, top + h - 3, left + W, top + h, accent);
        //en-tete : nom, portee, energie
        TextFit.fit(g, font, stack.getHoverName(), left + 8, top + 7, 170, TEXT, 1F, hover);
        TextFit.right(g, font, Component.translatable("geology.pioneers.scanner.range_short", Texts.grouped(scanner.range())), left + 180,
              top + 7, W - 188, accent, 1F, hover);
        long energy = ElectricCharge.energy(stack), cap = scanner.energyCapacity();
        int bx = left + 8, by = top + 20, bw = W - 16;
        g.fill(bx, by, bx + bw, by + 5, 0xFF15181C);
        g.fill(bx, by, bx + (int) (bw * Math.min(1D, energy / (double) Math.max(1, cap))), by + 5, 0xFFF5D442);
        TextFit.fit(g, font, Component.translatable("geology.pioneers.scanner.energy", Texts.grouped(energy), Texts.grouped(cap),
              Texts.grouped(scanner.scanCost())), bx, by + 8, bw, energy >= scanner.scanCost() ? 0xFFB8C0C8 : RED, 0.75F, hover);
        //ecran
        int sx = left + 6, sy = top + HEAD, sw = W - 12, sh = rows * CELL_H + 8 + FOOT - 6;
        g.fill(sx, sy, sx + sw, sy + sh, 0xFF071208);
        if (types.isEmpty()) {
            TextFit.wrap(g, font, Component.translatable("geology.pioneers.scanner.empty"), sx + 6, sy + 6, sw - 12, AMBER, 1F, 3, hover);
        }
        for (int i = scroll * COLS; i < types.size() && i < (scroll + rows) * COLS; i++) {
            int k = i - scroll * COLS;
            int cx = sx + 4 + (k % COLS) * (CELL_W + 2), cy = sy + 4 + (k / COLS) * CELL_H;
            DepositType t = types.get(i);
            boolean on = !DepositScannerClient.busy() && mx >= cx && mx < cx + CELL_W && my >= cy && my < cy + CELL_H - 1;
            boolean last = t.id().equals(DepositScannerClient.lastType);
            g.fill(cx, cy, cx + CELL_W, cy + CELL_H - 1, on ? 0xFF1C4A26 : last ? 0xFF123A1C : 0xFF0D2412);
            if (last) {
                g.renderOutline(cx, cy, CELL_W, CELL_H - 1, GREEN);
            }
            g.renderItem(icon(t), cx + 1, cy);
            TextFit.fit(g, font, Component.translatable(t.translationKey()), cx + 19, cy + 5, CELL_W - 21, on || last ? GREEN : 0xFF9FD8A8, 1F, hover);
            if (on) {
                hover.tip(cx, cy, CELL_W, CELL_H, List.of(Component.translatable(t.translationKey()),
                      Component.translatable("geology.pioneers.scanner.tip_tier", t.tier()),
                      Component.translatable("geology.pioneers.scanner.tip_click")));
            }
        }
        int pages = (types.size() + COLS - 1) / COLS;
        if (pages > rows) {
            int track = rows * CELL_H, knob = Math.max(8, track * rows / pages), ky = sy + 4 + (track - knob) * scroll / Math.max(1, pages - rows);
            g.fill(sx + sw - 3, sy + 4, sx + sw - 1, sy + 4 + track, 0xFF0D2412);
            g.fill(sx + sw - 3, ky, sx + sw - 1, ky + knob, DIM);
        }
        //etat
        int fy = sy + 4 + rows * CELL_H + 4;
        g.fill(sx + 4, fy - 2, sx + sw - 4, fy - 1, DIM);
        Component status = DepositScannerClient.lastType == null ? Component.translatable("geology.pioneers.scanner.pick")
              : DepositScannerClient.status;
        TextFit.fit(g, font, status, sx + 6, fy + 2, sw - 12, DepositScannerClient.statusColor, 1F, hover);
        if (DepositScannerClient.busy()) {
            int pw = sw - 12;
            g.fill(sx + 6, fy + 14, sx + 6 + pw, fy + 17, 0xFF0D2412);
            g.fill(sx + 6, fy + 14, sx + 6 + pw * DepositScannerClient.percent / 100, fy + 17, GREEN);
        } else {
            TextFit.fit(g, font, DepositScannerClient.detail, sx + 6, fy + 14, sw - 12, 0xFF9FD8A8, 0.85F, hover);
        }
        super.render(g, mx, my, pt);
        hover.render(g, font);
    }

    private static ItemStack icon(DepositType t) {
        if (t.outcrop() != null && t.outcrop().asItem() != net.minecraft.world.item.Items.AIR) {
            return new ItemStack(t.outcrop());
        }
        return new ItemStack(t.result());
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (button == 0 && !DepositScannerClient.busy()) {
            int sx = left + 6, sy = top + HEAD;
            for (int i = scroll * COLS; i < types.size() && i < (scroll + rows) * COLS; i++) {
                int k = i - scroll * COLS;
                int cx = sx + 4 + (k % COLS) * (CELL_W + 2), cy = sy + 4 + (k / COLS) * CELL_H;
                if (mx >= cx && mx < cx + CELL_W && my >= cy && my < cy + CELL_H - 1) {
                    DepositType t = types.get(i);
                    Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.2F));
                    DepositScannerClient.requested(t.id());
                    PiNetwork.sendToServer(new PacketDepositScan.Request(t.id(), hand == InteractionHand.OFF_HAND));
                    return true;
                }
            }
        }
        return super.mouseClicked(mx, my, button);
    }

    /** Outil de developpement (galerie des ecrans, J:client/dev/ScreenGallery) : clic sur la case {@code index}. */
    public void galleryClick(int index) {
        int k = index - scroll * COLS;
        mouseClicked(left + 6 + 4 + (k % COLS) * (CELL_W + 2) + 2, top + HEAD + 4 + (k / COLS) * CELL_H + 2, 0);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        int pages = (types.size() + COLS - 1) / COLS;
        scroll = Math.max(0, Math.min(Math.max(0, pages - rows), scroll - (int) Math.signum(delta)));
        return true;
    }
}
