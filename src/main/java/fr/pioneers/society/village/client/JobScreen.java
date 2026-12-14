package fr.pioneers.society.village.client;

import fr.pioneers.client.gui.GuiDraw;
import fr.pioneers.core.profile.RpActions;
import fr.pioneers.core.profile.RpNet;
import fr.pioneers.society.village.job.JobLevels;
import fr.pioneers.society.village.job.JobMenu;
import javax.annotation.Nullable;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import org.jetbrains.annotations.NotNull;

/**
 * 1.1.0 (lot 3) : interface d'un bloc metier : onglets Activite (etat, produits coches et « garder N »), Parcelles (batiment et parcelles
 * de travail, hauteurs), Habitants (affectes, embaucher, liberer), Niveau ; case Outil a droite, inventaire en bas. Les donnees viennent de
 * {@code JOB_VIEW}, chaque reglage part par {@code JOB_EDIT}.
 */
public class JobScreen extends AbstractContainerScreen<JobMenu> {

    private static final int TEXT = 0xFFE8E8E8, DIM = 0xFF8A96A2, ACCENT = 0xFF3FD0A0, BAD = 0xFFE3735F, GOOD = 0xFF6FCF7F;
    private static final String[] TABS = {"activity", "parcels", "workers", "level"};
    private static final int CX = 8, CY = 38, CW = 178, ROW = 12;
    @Nullable
    private static CompoundTag pending;
    private CompoundTag view = new CompoundTag();
    private int tab, scroll;
    /** 1.1.0 (lot 6) : lignes visibles de la liste des recettes d'un artisan. */
    private static final int CRAFT_ROWS = 6, CRAFT_ROW = 15;

    public JobScreen(JobMenu menu, Inventory inv, Component title) {
        super(menu, inv, title);
        imageWidth = 222;
        imageHeight = 222;
        inventoryLabelY = imageHeight - 94;
        inventoryLabelX = JobMenu.INV_X;
        if (pending != null && NbtUtils.readBlockPos(pending.getCompound("pos")).equals(menu.pos)) {
            view = pending;
        }
        pending = null;
    }

    /** Vue recue avant que l'ecran ne soit ouvert (meme paquet que l'ouverture du menu). */
    static void receive(CompoundTag t) {
        if (net.minecraft.client.Minecraft.getInstance().screen instanceof JobScreen s
            && NbtUtils.readBlockPos(t.getCompound("pos")).equals(s.menu.pos)) {
            s.view = t;
        } else {
            pending = t;
        }
    }

    @Override
    protected void renderBg(@NotNull GuiGraphics g, float pt, int mx, int my) {
        GuiDraw.panel(g, leftPos, topPos, imageWidth, imageHeight);
        GuiDraw.slot(g, leftPos + JobMenu.TOOL_X, topPos + JobMenu.TOOL_Y);
        for (int r = 0; r < 3; r++) {
            for (int c = 0; c < 9; c++) {
                GuiDraw.slot(g, leftPos + JobMenu.INV_X + c * 18, topPos + JobMenu.INV_Y + r * 18);
            }
        }
        for (int c = 0; c < 9; c++) {
            GuiDraw.slot(g, leftPos + JobMenu.INV_X + c * 18, topPos + JobMenu.INV_Y + 58);
        }
    }

    @Override
    protected void renderLabels(@NotNull GuiGraphics g, int mx, int my) {
        GuiDraw.text(g, font, title, 8, 6, 1, TEXT, 170);
        GuiDraw.center(g, font, Component.translatable("job.pioneers.ui.tool"), JobMenu.TOOL_X + 8, JobMenu.TOOL_Y - 10, 0.7F, DIM, 40);
        GuiDraw.text(g, font, Component.translatable("job.pioneers.ui.level", view.getInt("level")), 192, 46, 0.7F, ACCENT, 28);
        int tw = CW / TABS.length;
        for (int i = 0; i < TABS.length; i++) {
            int x = CX + i * tw;
            boolean on = i == tab, hover = in(mx - leftPos, my - topPos, x, 20, tw - 2, 13);
            g.fill(x, 20, x + tw - 2, 33, on ? 0xFF2C3E46 : hover ? 0xFF252F36 : 0xFF1A2026);
            GuiDraw.text(g, font, Component.translatable("job.pioneers.tab." + TABS[i]), x + 3, 23, 0.7F, on ? ACCENT : TEXT, tw - 6);
        }
        switch (TABS[tab]) {
            case "activity" -> activity(g, mx - leftPos, my - topPos);
            case "parcels" -> parcels(g, mx - leftPos, my - topPos);
            case "workers" -> workers(g, mx - leftPos, my - topPos);
            default -> level(g);
        }
    }

    @Override
    public void render(@NotNull GuiGraphics g, int mx, int my, float pt) {
        renderBackground(g);
        super.render(g, mx, my, pt);
        renderTooltip(g, mx, my);
    }

    private void button(GuiGraphics g, int x, int y, int w, Component label, int mx, int my) {
        g.fill(x, y, x + w, y + 10, in(mx, my, x, y, w, 10) ? 0xFF33424A : 0xFF222A30);
        GuiDraw.center(g, font, label, x + w / 2F, y + 2, 0.7F, TEXT, w - 2);
    }

    private void activity(GuiGraphics g, int mx, int my) {
        String st = view.getString("status");
        Component status = st.isEmpty() ? Component.translatable("job.pioneers.status.working")
                                        : Component.translatable("job.pioneers.status." + st);
        GuiDraw.text(g, font, status, CX, CY, 0.75F, st.isEmpty() ? GOOD : BAD, CW);
        ListTag ps = view.getList("products", Tag.TAG_COMPOUND);
        String kind = view.getString("kind");
        for (int i = 0; i < ps.size(); i++) {
            CompoundTag p = ps.getCompound(i);
            int y = CY + 14 + i * ROW;
            boolean on = p.getBoolean("on");
            g.fill(CX, y, CX + 9, y + 9, 0xFF222A30);
            if (on) {
                g.fill(CX + 2, y + 2, CX + 7, y + 7, ACCENT);
            }
            GuiDraw.text(g, font, Component.translatable("job.pioneers.product." + kind + "." + p.getString("id")), CX + 13, y + 1, 0.75F,
                  on ? TEXT : DIM, 70);
            int count = p.getInt("count");
            if (count >= 0) {
                GuiDraw.text(g, font, Component.translatable("job.pioneers.ui.stock", count), CX + 86, y + 1, 0.7F, DIM, 44);
            }
            int keep = p.getInt("keep");
            button(g, CX + 132, y, 10, Component.literal("−"), mx, my);
            GuiDraw.center(g, font, keep <= 0 ? Component.literal("∞") : Component.literal(String.valueOf(keep)), CX + 156, y + 1, 0.75F, ACCENT, 22);
            button(g, CX + 168, y, 10, Component.literal("+"), mx, my);
        }
        if (!ps.isEmpty()) {
            GuiDraw.text(g, font, Component.translatable("job.pioneers.ui.keep_hint"), CX, CY + 16 + ps.size() * ROW, 0.6F, DIM, CW);
        }
        if (view.contains("crafts")) {
            crafts(g, mx, my);
            return;
        }
        if (view.contains("demands")) {
            //1.1.0 (lot 5) : Entrepot : demandes des blocs metier, commandes en cours
            ListTag ds = view.getList("demands", Tag.TAG_COMPOUND);
            GuiDraw.text(g, font, Component.translatable("job.pioneers.ui.demands", ds.size(), view.getInt("orders")), CX, CY + 14, 0.7F, ACCENT, CW);
            for (int i = 0; i < ds.size() && i < 6; i++) {
                CompoundTag d = ds.getCompound(i);
                net.minecraft.world.item.Item it = net.minecraft.core.registries.BuiltInRegistries.ITEM.get(new net.minecraft.resources.ResourceLocation(d.getString("item")));
                g.renderItem(new net.minecraft.world.item.ItemStack(it), CX + (i % 3) * 58, CY + 26 + (i / 3) * 18);
                GuiDraw.text(g, font, Component.literal("× " + d.getInt("n")), CX + 18 + (i % 3) * 58, CY + 31 + (i / 3) * 18, 0.7F, TEXT, 38);
            }
        }
        if (view.contains("depth")) {
            //1.1.0 (lot 4) : fond du puits de la Mine
            int y = CY + 40 + ps.size() * ROW;
            GuiDraw.text(g, font, Component.translatable("job.pioneers.ui.depth", view.getInt("depth"), view.getInt("dug")), CX, y + 1, 0.7F, TEXT, 120);
            button(g, CX + 132, y, 10, Component.literal("−"), mx, my);
            button(g, CX + 168, y, 10, Component.literal("+"), mx, my);
        }
        if (view.contains("building") && !view.getBoolean("storage")) {
            GuiDraw.text(g, font, Component.translatable("job.pioneers.status.no_storage"), CX, CY + 26 + ps.size() * ROW, 0.65F, BAD, CW);
        }
    }

    /** 1.1.0 (lot 6) : recettes de l'etabli du metier (cochees en tete), molette pour defiler. */
    private void crafts(GuiGraphics g, int mx, int my) {
        ListTag cs = view.getList("crafts", Tag.TAG_COMPOUND);
        scroll = Math.max(0, Math.min(scroll, cs.size() - CRAFT_ROWS));
        for (int r = 0; r < CRAFT_ROWS && r + scroll < cs.size(); r++) {
            CompoundTag c = cs.getCompound(r + scroll);
            int y = CY + 12 + r * CRAFT_ROW;
            boolean on = c.getBoolean("on");
            g.fill(CX, y + 3, CX + 9, y + 12, 0xFF222A30);
            if (on) {
                g.fill(CX + 2, y + 5, CX + 7, y + 10, ACCENT);
            }
            net.minecraft.world.item.ItemStack it = new net.minecraft.world.item.ItemStack(
                  net.minecraft.core.registries.BuiltInRegistries.ITEM.get(new net.minecraft.resources.ResourceLocation(c.getString("item"))), c.getByte("n"));
            g.renderItem(it, CX + 12, y);
            GuiDraw.text(g, font, it.getHoverName(), CX + 30, y + 4, 0.7F, on ? TEXT : DIM, on ? 66 : 140);
            if (on) {
                GuiDraw.text(g, font, Component.translatable("job.pioneers.ui.stock", c.getInt("count")), CX + 98, y + 4, 0.65F, DIM, 32);
                int keep = c.getInt("keep");
                button(g, CX + 132, y + 3, 10, Component.literal("−"), mx, my);
                GuiDraw.center(g, font, keep <= 0 ? Component.literal("∞") : Component.literal(String.valueOf(keep)), CX + 156, y + 4, 0.75F, ACCENT, 22);
                button(g, CX + 168, y + 3, 10, Component.literal("+"), mx, my);
            }
        }
        GuiDraw.text(g, font, Component.translatable("job.pioneers.ui.crafts", cs.size(), scroll + 1), CX, CY + 14 + CRAFT_ROWS * CRAFT_ROW, 0.6F, DIM, CW);
    }

    private boolean craftClick(double mx, double my) {
        ListTag cs = view.getList("crafts", Tag.TAG_COMPOUND);
        for (int r = 0; r < CRAFT_ROWS && r + scroll < cs.size(); r++) {
            CompoundTag c = cs.getCompound(r + scroll);
            int y = CY + 12 + r * CRAFT_ROW;
            CompoundTag t = new CompoundTag();
            t.putInt("i", c.getInt("i"));
            if (in(mx, my, CX, y, 128, CRAFT_ROW) && !(c.getBoolean("on") && in(mx, my, CX + 130, y, 50, CRAFT_ROW))) {
                send("craft", t);
                return true;
            }
            if (c.getBoolean("on") && (in(mx, my, CX + 132, y + 3, 10, 10) || in(mx, my, CX + 168, y + 3, 10, 10))) {
                t.putInt("delta", (in(mx, my, CX + 132, y + 3, 10, 10) ? -1 : 1) * (Screen.hasShiftDown() ? 16 : 1));
                send("craftkeep", t);
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        if ("activity".equals(TABS[tab]) && view.contains("crafts")) {
            scroll -= (int) Math.signum(delta);
            return true;
        }
        return super.mouseScrolled(mx, my, delta);
    }

    private void parcelRow(GuiGraphics g, CompoundTag p, int y, int mx, int my, boolean building) {
        int col = p.contains("fault") ? BAD : building || p.getBoolean("used") ? TEXT : DIM;
        GuiDraw.text(g, font, Component.translatable("parcel.pioneers.type." + p.getString("type")).append(" " + p.getInt("w") + "×" + p.getInt("d")),
              CX, y + 1, 0.7F, col, 70);
        GuiDraw.text(g, font, Component.literal("↑" + p.getInt("up")), CX + 76, y + 1, 0.7F, TEXT, 20);
        button(g, CX + 96, y, 9, Component.literal("−"), mx, my);
        button(g, CX + 106, y, 9, Component.literal("+"), mx, my);
        GuiDraw.text(g, font, Component.literal("↓" + p.getInt("down")), CX + 120, y + 1, 0.7F, TEXT, 20);
        button(g, CX + 140, y, 9, Component.literal("−"), mx, my);
        button(g, CX + 150, y, 9, Component.literal("+"), mx, my);
        if (p.contains("fault")) {
            GuiDraw.text(g, font, Component.literal("!"), CX + 166, y + 1, 0.8F, BAD, 8);
        }
    }

    private void parcels(GuiGraphics g, int mx, int my) {
        if (!view.contains("building")) {
            GuiDraw.text(g, font, Component.translatable("job.pioneers.status.invalid_parcel"), CX, CY, 0.75F, BAD, CW);
            return;
        }
        parcelRow(g, view.getCompound("building"), CY, mx, my, true);
        ListTag ws = view.getList("works", Tag.TAG_COMPOUND);
        GuiDraw.text(g, font, Component.translatable("job.pioneers.ui.works", ws.size()), CX, CY + 16, 0.7F, ACCENT, CW);
        for (int i = 0; i < ws.size() && i < 6; i++) {
            parcelRow(g, ws.getCompound(i), CY + 28 + i * ROW, mx, my, false);
        }
        if (ws.isEmpty()) {
            GuiDraw.text(g, font, Component.translatable("job.pioneers.ui.no_works"), CX, CY + 28, 0.65F, DIM, CW);
        }
    }

    private void workers(GuiGraphics g, int mx, int my) {
        ListTag ws = view.getList("workers", Tag.TAG_COMPOUND);
        int max = view.getInt("maxWorkers");
        GuiDraw.text(g, font, Component.translatable("job.pioneers.ui.places", ws.size(), max), CX, CY, 0.75F, TEXT, CW);
        for (int i = 0; i < ws.size(); i++) {
            CompoundTag w = ws.getCompound(i);
            Component name = Component.Serializer.fromJson(w.getString("name"));
            GuiDraw.text(g, font, name == null ? Component.literal("?") : name, CX, CY + 15 + i * ROW, 0.75F, TEXT, 120);
            button(g, CX + 130, CY + 14 + i * ROW, 48, Component.translatable("job.pioneers.ui.free"), mx, my);
        }
        if (ws.size() < max) {
            button(g, CX, CY + 18 + ws.size() * ROW, 80, Component.translatable("job.pioneers.ui.hire"), mx, my);
        }
    }

    private void level(GuiGraphics g) {
        int lvl = view.getInt("level"), xp = view.getInt("xp"), from = view.getInt("xpFrom"), to = view.getInt("xpTo");
        GuiDraw.text(g, font, Component.translatable("job.pioneers.ui.level_long", lvl, JobLevels.MAX), CX, CY, 0.85F, ACCENT, CW);
        double frac = to < 0 ? 1 : (xp - from) / (double) Math.max(1, to - from);
        GuiDraw.bar(g, CX, CY + 12, CW, 6, frac, ACCENT);
        GuiDraw.text(g, font, to < 0 ? Component.translatable("job.pioneers.ui.xp_max", xp) : Component.translatable("job.pioneers.ui.xp", xp, to),
              CX, CY + 21, 0.7F, DIM, CW);
        GuiDraw.text(g, font, Component.translatable("job.pioneers.ui.speed", view.getInt("speed") + " %"), CX, CY + 34, 0.75F, TEXT, CW);
        GuiDraw.text(g, font, Component.translatable("job.pioneers.ui.workers_max", view.getInt("maxWorkers")), CX, CY + 46, 0.75F, TEXT, CW);
        if (lvl < JobLevels.MAX) {
            GuiDraw.wrapped(g, font, Component.translatable("job.pioneers.ui.next." + (lvl + 1)), CX, CY + 60, 0.7F, DIM, CW, 3, 8);
        }
    }

    private static boolean in(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    private void send(String op, CompoundTag t) {
        t.put("pos", NbtUtils.writeBlockPos(menu.pos));
        t.putString("op", op);
        RpNet.toServer(RpActions.JOB_EDIT, t);
    }

    @Override
    public boolean mouseClicked(double mxs, double mys, int b) {
        double mx = mxs - leftPos, my = mys - topPos;
        int tw = CW / TABS.length;
        for (int i = 0; i < TABS.length; i++) {
            if (in(mx, my, CX + i * tw, 20, tw - 2, 13)) {
                tab = i;
                return true;
            }
        }
        int step = Screen.hasShiftDown() ? 16 : 1;
        switch (TABS[tab]) {
            case "activity" -> {
                if (view.contains("crafts") && craftClick(mx, my)) {
                    return true;
                }
                ListTag ps = view.getList("products", Tag.TAG_COMPOUND);
                if (view.contains("depth")) {
                    int y = CY + 40 + ps.size() * ROW;
                    if (in(mx, my, CX + 132, y, 10, 10) || in(mx, my, CX + 168, y, 10, 10)) {
                        CompoundTag t = new CompoundTag();
                        t.putInt("delta", (in(mx, my, CX + 132, y, 10, 10) ? -1 : 1) * (Screen.hasShiftDown() ? 8 : 1));
                        send("depth", t);
                        return true;
                    }
                }
                for (int i = 0; i < ps.size(); i++) {
                    int y = CY + 14 + i * ROW;
                    String id = ps.getCompound(i).getString("id");
                    CompoundTag t = new CompoundTag();
                    t.putString("id", id);
                    if (in(mx, my, CX, y, 80, 10)) {
                        send("product", t);
                        return true;
                    }
                    if (in(mx, my, CX + 132, y, 10, 10) || in(mx, my, CX + 168, y, 10, 10)) {
                        t.putInt("delta", in(mx, my, CX + 132, y, 10, 10) ? -step : step);
                        send("keep", t);
                        return true;
                    }
                }
            }
            case "parcels" -> {
                if (view.contains("building")) {
                    if (height(view.getCompound("building"), CY, mx, my, step)) {
                        return true;
                    }
                    ListTag ws = view.getList("works", Tag.TAG_COMPOUND);
                    for (int i = 0; i < ws.size() && i < 6; i++) {
                        if (height(ws.getCompound(i), CY + 28 + i * ROW, mx, my, step)) {
                            return true;
                        }
                    }
                }
            }
            case "workers" -> {
                ListTag ws = view.getList("workers", Tag.TAG_COMPOUND);
                for (int i = 0; i < ws.size(); i++) {
                    if (in(mx, my, CX + 130, CY + 14 + i * ROW, 48, 10)) {
                        CompoundTag t = new CompoundTag();
                        t.putUUID("id", ws.getCompound(i).getUUID("id"));
                        send("free", t);
                        return true;
                    }
                }
                if (ws.size() < view.getInt("maxWorkers") && in(mx, my, CX, CY + 18 + ws.size() * ROW, 80, 10)) {
                    send("hire", new CompoundTag());
                    return true;
                }
            }
            default -> {
            }
        }
        return super.mouseClicked(mxs, mys, b);
    }

    private boolean height(CompoundTag p, int y, double mx, double my, int step) {
        int[][] btn = {{CX + 96, 0, -1}, {CX + 106, 0, 1}, {CX + 140, 1, -1}, {CX + 150, 1, 1}};
        for (int[] bt : btn) {
            if (in(mx, my, bt[0], y, 9, 10)) {
                CompoundTag t = new CompoundTag();
                t.putInt("parcel", p.getInt("id"));
                t.putInt(bt[1] == 0 ? "up" : "down", bt[2] * step);
                send("height", t);
                return true;
            }
        }
        return false;
    }
}
