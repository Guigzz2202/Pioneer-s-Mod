package fr.pioneers.society.village.client;

import fr.pioneers.client.gui.GuiDraw;
import fr.pioneers.core.profile.RpActions;
import fr.pioneers.core.profile.RpNet;
import java.util.UUID;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.NotNull;

/**
 * 1.1.0 (lot 2) : ecran de l'HOTEL DE VILLE : onglets Village (nom, fondateur, population, humeur, journal), Habitants (role, etat, humeur),
 * Parcelles (type, taille, etat en rouge avec sa raison), Reglages (interrupteurs et horaires) et Chunks (carte 11 x 11 : clic = ajouter ou
 * retirer un chunk de la nation au village). Tout reglage part au serveur ({@code HALL_EDIT}) qui renvoie la vue a jour.
 */
public class HallScreen extends Screen {

    static final int W = 300, H = 214;
    private static final int TEXT = 0xFFE8E8E8, DIM = 0xFF8A96A2, ACCENT = 0xFF3FD0A0, BAD = 0xFFE3735F, GOOD = 0xFF6FCF7F;
    private static final String[] TABS = {"village", "habitants", "parcels", "warehouse", "settings", "chunks"};
    private static final String[] TOGGLES = {"job", "home", "curfew", "births", "travelers", "bell"};
    private static final String[] HOURS = {"wake", "work_start", "work_end", "sleep"};
    private CompoundTag view;
    private int tab, left, top, scroll;

    public HallScreen(CompoundTag t) {
        super(Component.translatable("hall.pioneers.screen"));
        view = t;
    }

    public void read(CompoundTag t) {
        view = t;
    }

    @Override
    protected void init() {
        left = (width - W) / 2;
        top = (height - H) / 2;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private boolean manage() {
        return view.getBoolean("manage");
    }

    private UUID founder() {
        return view.getUUID("founder");
    }

    @Override
    public void render(@NotNull GuiGraphics g, int mx, int my, float pt) {
        renderBackground(g);
        GuiDraw.panel(g, left, top, W, H);
        GuiDraw.text(g, font, Component.literal(view.getString("name")), left + 8, top + 8, 1, TEXT, W - 16);
        int tw = (W - 16) / TABS.length;
        for (int i = 0; i < TABS.length; i++) {
            int x = left + 8 + i * tw;
            boolean on = i == tab, hover = inside(mx, my, x, top + 22, tw - 2, 14);
            g.fill(x, top + 22, x + tw - 2, top + 36, on ? 0xFF2C3E46 : hover ? 0xFF252F36 : 0xFF1A2026);
            GuiDraw.text(g, font, Component.translatable("hall.pioneers.tab." + TABS[i]), x + 4, top + 26, 0.75F, on ? ACCENT : TEXT, tw - 8);
        }
        int x = left + 10, y = top + 44, w = W - 20;
        switch (TABS[tab]) {
            case "village" -> village(g, x, y, w);
            case "habitants" -> habitants(g, x, y, w);
            case "parcels" -> parcels(g, x, y, w);
            case "settings" -> settings(g, x, y, w, mx, my);
            case "warehouse" -> warehouse(g, x, y, w, mx, my);
            default -> chunks(g, x, y, mx, my);
        }
        super.render(g, mx, my, pt);
    }

    private void village(GuiGraphics g, int x, int y, int w) {
        GuiDraw.text(g, font, Component.translatable("hall.pioneers.founder", view.getString("founderName")), x, y, 0.8F, DIM, w);
        GuiDraw.text(g, font, Component.translatable("hall.pioneers.population", view.getList("habitants", Tag.TAG_COMPOUND).size()), x, y + 12, 0.8F,
              TEXT, w);
        GuiDraw.text(g, font, Component.translatable("hall.pioneers.mood", view.getInt("mood")), x, y + 24, 0.8F, TEXT, w);
        GuiDraw.text(g, font, Component.translatable("hall.pioneers.chunks", view.getInt("chunks")), x, y + 36, 0.8F, TEXT, w);
        GuiDraw.text(g, font, Component.translatable("hall.pioneers.journal"), x, y + 54, 0.8F, ACCENT, w);
        ListTag j = view.getList("journal", Tag.TAG_COMPOUND);
        int line = 0;
        for (int i = j.size() - 1; i >= 0 && line < 9; i--, line++) {
            CompoundTag e = j.getCompound(i);
            GuiDraw.text(g, font, Component.translatable("hall.pioneers.log.line", e.getLong("day") + 1,
                  Component.translatable(e.getString("key"), e.getString("arg"))), x, y + 66 + line * 10, 0.7F, DIM, w);
        }
    }

    private void habitants(GuiGraphics g, int x, int y, int w) {
        ListTag hs = view.getList("habitants", Tag.TAG_COMPOUND);
        if (hs.isEmpty()) {
            GuiDraw.text(g, font, Component.translatable("hall.pioneers.no_habitants"), x, y, 0.8F, DIM, w);
            return;
        }
        int rows = 15;
        scroll = Mth.clamp(scroll, 0, Math.max(0, hs.size() - rows));
        for (int i = 0; i < rows && i + scroll < hs.size(); i++) {
            CompoundTag h = hs.getCompound(i + scroll);
            int yy = y + i * 10;
            Component name = Component.Serializer.fromJson(h.getString("name"));
            GuiDraw.text(g, font, name == null ? Component.literal("?") : name, x, yy, 0.75F, TEXT, w * 0.34F);
            GuiDraw.text(g, font, Component.translatable("habitant.pioneers.role." + h.getString("role")), x + w * 0.35F, yy, 0.75F, DIM, w * 0.22F);
            GuiDraw.text(g, font, Component.translatable("habitant.pioneers.state." + h.getString("state")), x + w * 0.58F, yy, 0.75F, ACCENT,
                  w * 0.3F);
            int mood = h.getInt("mood");
            GuiDraw.right(g, font, Component.literal(mood + "/10"), x + w, yy, 0.75F, mood >= 6 ? GOOD : mood >= 3 ? TEXT : BAD);
        }
    }

    private void parcels(GuiGraphics g, int x, int y, int w) {
        ListTag ps = view.getList("parcels", Tag.TAG_COMPOUND);
        if (ps.isEmpty()) {
            GuiDraw.text(g, font, Component.translatable("hall.pioneers.no_parcels"), x, y, 0.8F, DIM, w);
            return;
        }
        int rows = 15;
        scroll = Mth.clamp(scroll, 0, Math.max(0, ps.size() - rows));
        for (int i = 0; i < rows && i + scroll < ps.size(); i++) {
            CompoundTag p = ps.getCompound(i + scroll);
            int yy = y + i * 10;
            Component type = p.contains("job") ? Component.translatable("block.pioneers." + p.getString("job"))
                                               : Component.translatable("parcel.pioneers.type." + p.getString("type"));
            GuiDraw.text(g, font, type, x, yy, 0.75F, TEXT, w * 0.4F);
            GuiDraw.text(g, font, Component.literal(p.getInt("w") + " × " + p.getInt("d") + "  (" + p.getInt("x") + ", " + p.getInt("z") + ")"),
                  x + w * 0.41F, yy, 0.75F, DIM, w * 0.3F);
            if (p.contains("fault")) {
                GuiDraw.text(g, font, Component.translatable("parcel.pioneers.fault." + p.getString("fault")), x + w * 0.72F, yy, 0.7F, BAD, w * 0.28F);
            } else {
                GuiDraw.text(g, font, Component.translatable("parcel.pioneers.ok"), x + w * 0.72F, yy, 0.7F, GOOD, w * 0.28F);
            }
        }
    }

    private void settings(GuiGraphics g, int x, int y, int w, int mx, int my) {
        CompoundTag s = view.getCompound("settings");
        for (int i = 0; i < TOGGLES.length; i++) {
            int yy = y + i * 14;
            boolean on = s.getBoolean(TOGGLES[i]);
            GuiDraw.text(g, font, Component.translatable("hall.pioneers.setting." + TOGGLES[i]), x, yy + 2, 0.8F, TEXT, w - 50);
            int bx = x + w - 40;
            g.fill(bx, yy, bx + 40, yy + 12, manage() && inside(mx, my, bx, yy, 40, 12) ? 0xFF33424A : 0xFF222A30);
            GuiDraw.text(g, font, Component.translatable(on ? "hall.pioneers.on" : "hall.pioneers.off"), bx + 6, yy + 2, 0.8F, on ? GOOD : DIM, 30);
        }
        int[] hours = s.getIntArray("hours");
        for (int i = 0; i < HOURS.length && i < hours.length; i++) {
            int yy = y + (TOGGLES.length + i) * 14 + 6;
            GuiDraw.text(g, font, Component.translatable("hall.pioneers.setting." + HOURS[i]), x, yy + 2, 0.8F, TEXT, w - 70);
            int bx = x + w - 64;
            g.fill(bx, yy, bx + 12, yy + 12, 0xFF222A30);
            g.fill(bx + 52, yy, bx + 64, yy + 12, 0xFF222A30);
            GuiDraw.text(g, font, Component.literal("−"), bx + 3, yy + 2, 0.8F, TEXT, 10);
            GuiDraw.text(g, font, Component.literal("+"), bx + 55, yy + 2, 0.8F, TEXT, 10);
            GuiDraw.text(g, font, Component.literal(hours[i] + " h"), bx + 18, yy + 2, 0.8F, ACCENT, 30);
        }
    }

    // ------------------------------------------------------------------ 1.1.0 (lot 5) : Entrepot du village

    private static final int WCELL = 18, WCOLS = 8, WROWS = 5;

    private void warehouse(GuiGraphics g, int x, int y, int w, int mx, int my) {
        if (!view.contains("warehouse")) {
            GuiDraw.wrapped(g, font, Component.translatable("hall.pioneers.no_warehouse"), x, y, 0.75F, DIM, w, 4, 9);
            return;
        }
        CompoundTag wh = view.getCompound("warehouse");
        ListTag stock = wh.getList("stock", Tag.TAG_COMPOUND);
        GuiDraw.text(g, font, Component.translatable(wh.getBoolean("linked") ? "hall.pioneers.wh.stock" : "hall.pioneers.wh.unlinked"), x, y,
              0.7F, wh.getBoolean("linked") ? ACCENT : BAD, WCOLS * WCELL);
        net.minecraft.world.item.ItemStack hover = net.minecraft.world.item.ItemStack.EMPTY;
        for (int i = 0; i < WCOLS * WROWS; i++) {
            int cx = x + (i % WCOLS) * WCELL, cy = y + 10 + (i / WCOLS) * WCELL;
            GuiDraw.slot(g, cx + 1, cy + 1);
            if (i < stock.size()) {
                CompoundTag e = stock.getCompound(i);
                net.minecraft.world.item.ItemStack it = net.minecraft.world.item.ItemStack.of(e);
                g.renderItem(it, cx + 1, cy + 1);
                long n = e.getLong("n");
                String label = n >= 10000 ? (n / 1000) + "k" : String.valueOf(n);
                g.pose().pushPose();
                g.pose().translate(0, 0, 200);
                GuiDraw.right(g, font, Component.literal(label), cx + 17, cy + 11, 0.6F, TEXT);
                g.pose().popPose();
                if (inside(mx, my, cx, cy, WCELL, WCELL)) {
                    hover = it;
                }
            }
        }
        GuiDraw.text(g, font, Component.translatable("hall.pioneers.wh.hint"), x, y + 14 + WROWS * WCELL, 0.6F, DIM, WCOLS * WCELL);
        int rx = x + WCOLS * WCELL + 8, rw = w - WCOLS * WCELL - 8;
        ListTag ds = wh.getList("demands", Tag.TAG_COMPOUND);
        GuiDraw.text(g, font, Component.translatable("hall.pioneers.wh.demands", ds.size()), rx, y, 0.7F, ACCENT, rw);
        for (int i = 0; i < ds.size() && i < 8; i++) {
            CompoundTag d = ds.getCompound(i);
            g.renderItem(net.minecraft.world.item.ItemStack.of(d), rx, y + 10 + i * 17);
            GuiDraw.text(g, font, Component.literal("× " + d.getInt("n")), rx + 18, y + 15 + i * 17, 0.7F, BAD, rw - 18);
        }
        GuiDraw.text(g, font, Component.translatable("hall.pioneers.wh.orders", wh.getInt("orders")), rx, y + 12 + 8 * 17, 0.7F, TEXT, rw);
        if (!hover.isEmpty()) {
            g.renderTooltip(font, hover, mx, my);
        }
    }

    private boolean warehouseClick(double mx, double my) {
        CompoundTag wh = view.getCompound("warehouse");
        ListTag stock = wh.getList("stock", Tag.TAG_COMPOUND);
        int x = left + 10, y = top + 44;
        for (int i = 0; i < stock.size() && i < WCOLS * WROWS; i++) {
            int cx = x + (i % WCOLS) * WCELL, cy = y + 10 + (i / WCOLS) * WCELL;
            if (inside(mx, my, cx, cy, WCELL, WCELL)) {
                CompoundTag t = new CompoundTag();
                t.putString("op", "order");
                t.put("item", stock.getCompound(i).copy());
                t.putInt("count", Screen.hasShiftDown() ? 64 : 1);
                send(t);
                return true;
            }
        }
        return false;
    }

    private static final int CELL = 13;

    private void chunks(GuiGraphics g, int x, int y, int mx, int my) {
        byte[] grid = view.getByteArray("grid");
        int n = (int) Math.round(Math.sqrt(grid.length));
        int gx = x + (W - 20 - n * CELL) / 2;
        for (int i = 0; i < grid.length; i++) {
            int cx = gx + (i % n) * CELL, cy = y + (i / n) * CELL;
            int c = switch (grid[i]) {
                case 1 -> 0xFF3A5A7A;
                case 2 -> 0xFF4E9A5E;
                case 3 -> 0xFF7A5A3A;
                case 4 -> 0xFF8FE0A0;
                default -> 0xFF20262C;
            };
            g.fill(cx, cy, cx + CELL - 1, cy + CELL - 1, inside(mx, my, cx, cy, CELL - 1, CELL - 1) && manage() ? c | 0x00303030 : c);
        }
        int ly = y + n * CELL + 4;
        GuiDraw.text(g, font, Component.translatable("hall.pioneers.chunks_legend"), x, ly, 0.7F, DIM, W - 20);
    }

    private static boolean inside(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    private void send(CompoundTag t) {
        t.putUUID("founder", founder());
        RpNet.toServer(RpActions.HALL_EDIT, t);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int b) {
        int tw = (W - 16) / TABS.length;
        for (int i = 0; i < TABS.length; i++) {
            if (inside(mx, my, left + 8 + i * tw, top + 22, tw - 2, 14)) {
                tab = i;
                scroll = 0;
                return true;
            }
        }
        if (!manage()) {
            return super.mouseClicked(mx, my, b);
        }
        int x = left + 10, y = top + 44, w = W - 20;
        if ("warehouse".equals(TABS[tab]) && view.contains("warehouse") && warehouseClick(mx, my)) {
            return true;
        }
        if ("settings".equals(TABS[tab])) {
            for (int i = 0; i < TOGGLES.length; i++) {
                if (inside(mx, my, x + w - 40, y + i * 14, 40, 12)) {
                    CompoundTag t = new CompoundTag();
                    t.putString("op", "setting");
                    t.putString("key", TOGGLES[i]);
                    send(t);
                    return true;
                }
            }
            for (int i = 0; i < HOURS.length; i++) {
                int yy = y + (TOGGLES.length + i) * 14 + 6, bx = x + w - 64;
                int delta = inside(mx, my, bx, yy, 12, 12) ? -1 : inside(mx, my, bx + 52, yy, 12, 12) ? 1 : 0;
                if (delta != 0) {
                    CompoundTag t = new CompoundTag();
                    t.putString("op", "setting");
                    t.putString("key", HOURS[i]);
                    t.putInt("delta", delta);
                    send(t);
                    return true;
                }
            }
        } else if ("chunks".equals(TABS[tab])) {
            byte[] grid = view.getByteArray("grid");
            int n = (int) Math.round(Math.sqrt(grid.length));
            int gx = x + (W - 20 - n * CELL) / 2;
            int i = (int) Math.floor((mx - gx) / CELL), j = (int) Math.floor((my - y) / CELL);
            if (i >= 0 && j >= 0 && i < n && j < n) {
                CompoundTag t = new CompoundTag();
                t.putString("op", "chunk");
                t.putInt("dx", i - n / 2);
                t.putInt("dz", j - n / 2);
                send(t);
                return true;
            }
        }
        return super.mouseClicked(mx, my, b);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        scroll -= (int) Math.signum(delta);
        return true;
    }
}
