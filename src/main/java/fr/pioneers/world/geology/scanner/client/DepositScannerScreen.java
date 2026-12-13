package fr.pioneers.world.geology.scanner.client;

import fr.pioneers.client.gui.TextFit;
import fr.pioneers.core.Texts;
import fr.pioneers.core.network.PiNetwork;
import fr.pioneers.core.tooltip.GearTips;
import fr.pioneers.equipment.gear.electric.ElectricCharge;
import fr.pioneers.world.geology.DepositInfo;
import fr.pioneers.world.geology.DepositType;
import fr.pioneers.world.geology.DepositTypes;
import fr.pioneers.world.geology.fluid.FluidDepositType;
import fr.pioneers.world.geology.fluid.FluidDepositTypes;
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
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * 1.0.7 : ecran du scanner de gisements. Boitier d'acier au liseré de la couleur de son MK, ecran vert de terminal : en tete le nom, la
 * portee et l'energie ; au centre les gisements de la dimension (icone, nom ; tries par niveau de foreuse puis par nom) : un clic lance le
 * balayage ; en bas l'etat (avancement, puis gisement trouve, sa distance, sa direction et ses coordonnees).
 * <p>
 * 1.0.7 (sismographe fusionne dans le scanner) : deux sections, « Minerais » puis « Fluides et gaz » (petrole, gaz, saumure, eau, lave).
 */
public class DepositScannerScreen extends Screen {

    static final int GREEN = 0xFF5BE36A, AMBER = 0xFFE3A23B, RED = 0xFFE35050;
    private static final int DIM = 0xFF2F7A3A, TEXT = 0xFFE0E6E0;
    private static final int W = 300, COLS = 3, CELL_W = 92, CELL_H = 18, HEAD = 40, FOOT = 34;

    /** Un gisement a chercher. */
    record Choice(ResourceLocation id, boolean fluid, Component name, ItemStack icon, Component extractor) {
    }

    /** Une rangee de l'ecran : titre de section ({@code header}) ou jusqu'a {@link #COLS} gisements. */
    record Row(@Nullable Component header, List<Choice> choices) {
    }

    private final InteractionHand hand;
    private final List<Row> lines = new ArrayList<>();
    private int count;
    private int left, top, rows, h, scroll;
    private final TextFit.Hover hover = new TextFit.Hover();

    public DepositScannerScreen(InteractionHand hand) {
        super(Component.translatable("geology.pioneers.scanner.title"));
        this.hand = hand;
    }

    @Override
    protected void init() {
        lines.clear();
        count = 0;
        Minecraft mc = Minecraft.getInstance();
        List<Choice> ores = new ArrayList<>(), fluids = new ArrayList<>();
        if (mc.level != null) {
            List<DepositType> o = new ArrayList<>();
            for (DepositType t : DepositTypes.all()) {
                if (t.dimension() == mc.level.dimension()) {
                    o.add(t);
                }
            }
            o.sort(Comparator.comparingInt(DepositType::tier).thenComparing(t -> Component.translatable(t.translationKey()).getString()));
            for (DepositType t : o) {
                ores.add(new Choice(t.id(), false, Component.translatable(t.translationKey()), DepositInfo.icon(t), DepositInfo.extractor(t.id(), false)));
            }
            List<FluidDepositType> f = new ArrayList<>();
            for (FluidDepositType t : FluidDepositTypes.all()) {
                if (t.dimension() == mc.level.dimension()) {
                    f.add(t);
                }
            }
            f.sort(Comparator.comparing(FluidDepositType::category).thenComparing(t -> DepositInfo.shortName(t.id(), true).getString()));
            for (FluidDepositType t : f) {
                fluids.add(new Choice(t.id(), true, DepositInfo.shortName(t.id(), true), DepositInfo.icon(t), DepositInfo.extractor(t.id(), true)));
            }
        }
        section(Component.translatable("geology.pioneers.scanner.ores"), ores);
        section(Component.translatable("geology.pioneers.scanner.fluids"), fluids);
        rows = Math.max(3, Math.min(Math.max(1, lines.size()), (height - HEAD - FOOT - 24) / CELL_H));
        h = HEAD + rows * CELL_H + 8 + FOOT;
        left = (width - W) / 2;
        top = (height - h) / 2;
        scroll = Math.max(0, Math.min(scroll, lines.size() - rows));
    }

    private void section(Component title, List<Choice> choices) {
        if (choices.isEmpty()) {
            return;
        }
        lines.add(new Row(title, List.of()));
        for (int i = 0; i < choices.size(); i += COLS) {
            lines.add(new Row(null, List.copyOf(choices.subList(i, Math.min(choices.size(), i + COLS)))));
        }
        count += choices.size();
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
        if (count == 0) {
            TextFit.wrap(g, font, Component.translatable("geology.pioneers.scanner.empty"), sx + 6, sy + 6, sw - 12, AMBER, 1F, 3, hover);
        }
        for (int r = scroll; r < lines.size() && r < scroll + rows; r++) {
            Row row = lines.get(r);
            int ry = sy + 4 + (r - scroll) * CELL_H;
            if (row.header() != null) {
                TextFit.fit(g, font, row.header(), sx + 6, ry + 6, sw - 16, GREEN, 0.85F, hover);
                g.fill(sx + 6, ry + 15, sx + sw - 8, ry + 16, DIM);
                continue;
            }
            for (int c = 0; c < row.choices().size(); c++) {
                Choice t = row.choices().get(c);
                int cx = sx + 4 + c * (CELL_W + 2), cy = ry;
                boolean on = !DepositScannerClient.busy() && mx >= cx && mx < cx + CELL_W && my >= cy && my < cy + CELL_H - 1;
                boolean last = t.id().equals(DepositScannerClient.lastType) && t.fluid() == DepositScannerClient.lastFluid;
                g.fill(cx, cy, cx + CELL_W, cy + CELL_H - 1, on ? 0xFF1C4A26 : last ? 0xFF123A1C : 0xFF0D2412);
                if (last) {
                    g.renderOutline(cx, cy, CELL_W, CELL_H - 1, GREEN);
                }
                g.renderItem(t.icon(), cx + 1, cy);
                TextFit.fit(g, font, t.name(), cx + 19, cy + 5, CELL_W - 21, on || last ? GREEN : 0xFF9FD8A8, 1F, hover);
                if (on) {
                    hover.tip(cx, cy, CELL_W, CELL_H, List.of(DepositInfo.name(t.id(), t.fluid()), t.extractor(),
                          Component.translatable("geology.pioneers.scanner.tip_click")));
                }
            }
        }
        if (lines.size() > rows) {
            int track = rows * CELL_H, knob = Math.max(8, track * rows / lines.size()), ky = sy + 4 + (track - knob) * scroll / Math.max(1, lines.size() - rows);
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

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (button == 0 && !DepositScannerClient.busy()) {
            Choice t = at(mx, my);
            if (t != null) {
                Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.2F));
                DepositScannerClient.requested(t.id(), t.fluid());
                PiNetwork.sendToServer(new PacketDepositScan.Request(t.id(), t.fluid(), hand == InteractionHand.OFF_HAND));
                return true;
            }
        }
        return super.mouseClicked(mx, my, button);
    }

    /** Le gisement sous la souris (null : aucun). */
    @Nullable
    private Choice at(double mx, double my) {
        int sx = left + 6, sy = top + HEAD;
        for (int r = scroll; r < lines.size() && r < scroll + rows; r++) {
            Row row = lines.get(r);
            int ry = sy + 4 + (r - scroll) * CELL_H;
            for (int c = 0; c < row.choices().size(); c++) {
                int cx = sx + 4 + c * (CELL_W + 2);
                if (mx >= cx && mx < cx + CELL_W && my >= ry && my < ry + CELL_H - 1) {
                    return row.choices().get(c);
                }
            }
        }
        return null;
    }

    /** Outil de developpement (galerie des ecrans, J:client/dev/ScreenGallery) : clic sur le gisement {@code index} (0 : le premier). */
    public void galleryClick(int index) {
        int n = 0;
        for (int r = 0; r < lines.size(); r++) {
            for (int c = 0; c < lines.get(r).choices().size(); c++) {
                if (n++ == index) {
                    scroll = Math.max(0, Math.min(r, lines.size() - rows));
                    int x = left + 6 + 4 + c * (CELL_W + 2) + 2, y = top + HEAD + 4 + (r - scroll) * CELL_H + 2;
                    mouseClicked(x, y, 0);
                    return;
                }
            }
        }
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        scroll = Math.max(0, Math.min(Math.max(0, lines.size() - rows), scroll - (int) Math.signum(delta)));
        return true;
    }
}
