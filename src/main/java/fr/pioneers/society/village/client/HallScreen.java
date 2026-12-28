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
 * Parcelles (type, taille, etat en rouge avec sa raison), Reglages (interrupteurs et horaires) et Chunks (carte centree sur le village : clic = prendre ou
 * rendre un chunk, raison d'un refus au survol). Tout reglage part au serveur ({@code HALL_EDIT}) qui renvoie la vue a jour. Lot 11 : l'onglet
 * Village devient le TABLEAU DE BORD (cases Habitants, Lits, Humeur, Repas ; ce qui bloque ; production du jour ; journal), bouton « Plan
 * du village » en tete, et les Reglages gagnent les Annonces (sortes de messages envoyes aux gestionnaires).
 */
public class HallScreen extends Screen {

    static final int W = 300, H = 232;
    private static final int TEXT = 0xFFE8E8E8, DIM = 0xFF8A96A2, ACCENT = 0xFF3FD0A0, BAD = 0xFFE3735F, GOOD = 0xFF6FCF7F;
    private static final String[] TABS = {"village", "habitants", "parcels", "warehouse", "settings", "chunks"};
    private static final String[] TOGGLES = {"job", "home", "curfew", "births", "travelers", "bell", "rest", "fest"};
    private static final String[] HOURS = {"wake", "work_start", "work_end", "sleep"};
    /** 1.1.0 (lot 11) : sortes d'annonces, dans l'ordre des bits de {@code VillageNotices.Kind}. */
    private static final String[] NOTICES = {"birth", "arrival", "departure", "death", "level", "shortage", "festival"};
    private static final int WARN = 0xFFE8C04A;
    private CompoundTag view;
    private int tab, left, top, scroll;
    private long nextMap;

    /** Onglet a ouvrir au prochain ecran (galerie des captures), ou null. */
    @org.jetbrains.annotations.Nullable
    public static String openTab;

    public HallScreen(CompoundTag t) {
        super(Component.translatable("hall.pioneers.screen"));
        view = t;
        if (openTab != null) {
            tab = Math.max(0, java.util.Arrays.asList(TABS).indexOf(openTab));
            openTab = null;
        }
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

    /** 1.1.0 (lot 11) : tableau de bord : la vue complete du plan pour ce village, demandee toutes les 5 s. */
    @Override
    public void tick() {
        long now = net.minecraft.Util.getMillis();
        if (now >= nextMap && view.hasUUID("founder")) {
            nextMap = now + 5000;
            VillageMapData.ask(true, founder());
        }
    }

    @org.jetbrains.annotations.Nullable
    private CompoundTag mapView() {
        CompoundTag m = VillageMapData.view();
        return m != null && m.getBoolean("full") && m.hasUUID("founder") && view.hasUUID("founder") && m.getUUID("founder").equals(founder()) ? m
                                                                                                                                             : null;
    }

    private void openPlan() {
        UUID f = view.hasUUID("founder") ? founder() : null;
        VillageMapScreen s = new VillageMapScreen(f);
        s.back = this;
        minecraft.setScreen(s);
    }

    @Override
    public void render(@NotNull GuiGraphics g, int mx, int my, float pt) {
        renderBackground(g);
        GuiDraw.panel(g, left, top, W, H);
        GuiDraw.text(g, font, Component.literal(view.getString("name")), left + 8, top + 8, 1, TEXT, W - 104);
        //1.1.0 (lot 11) : bouton du plan du village
        boolean hp = inside(mx, my, left + W - 92, top + 5, 84, 14);
        g.fill(left + W - 92, top + 5, left + W - 8, top + 19, hp ? 0xFF3CC596 : 0xFF2E9E78);
        g.renderOutline(left + W - 92, top + 5, 84, 14, 0xFF7FE6C0);
        GuiDraw.center(g, font, Component.translatable("hall.pioneers.plan"), left + W - 50, top + 8.5F, 0.8F, 0xFFFFFFFF, 80);
        int tw = (W - 16) / TABS.length;
        for (int i = 0; i < TABS.length; i++) {
            int x = left + 8 + i * tw;
            boolean on = i == tab, hover = inside(mx, my, x, top + 22, tw - 2, 14);
            g.fill(x, top + 22, x + tw - 2, top + 36, on ? 0xFF2C3E46 : hover ? 0xFF252F36 : 0xFF1A2026);
            GuiDraw.text(g, font, Component.translatable("hall.pioneers.tab." + TABS[i]), x + 4, top + 26, 0.75F, on ? ACCENT : TEXT, tw - 8);
        }
        int x = left + 10, y = top + 44, w = W - 20;
        switch (TABS[tab]) {
            case "village" -> village(g, x, y, w, mx, my);
            case "habitants" -> habitants(g, x, y, w);
            case "parcels" -> parcels(g, x, y, w, mx, my);
            case "settings" -> settings(g, x, y, w, mx, my);
            case "warehouse" -> warehouse(g, x, y, w, mx, my);
            default -> chunks(g, x, y, mx, my);
        }
        super.render(g, mx, my, pt);
    }

    private void village(GuiGraphics g, int x, int y, int w, int mx, int my) {
        GuiDraw.text(g, font, Component.translatable("hall.pioneers.founder", view.getString("founderName")), x, y, 0.7F, DIM, w / 2F);
        if (manage()) {
            //1.1.0 (lot 15) : rassembler a l'hotel de ville ; alerte (tout le monde a l'abri)
            hallButton(g, mx, my, x + w - 124, y - 2, 60, Component.translatable("hall.pioneers.gather"), view.getBoolean("gather"), GOOD);
            hallButton(g, mx, my, x + w - 60, y - 2, 60, Component.translatable(view.getBoolean("alert") ? "hall.pioneers.alert_end" : "hall.pioneers.alert"),
                  view.getBoolean("alert"), BAD);
        } else {
            GuiDraw.right(g, font, Component.translatable("hall.pioneers.chunks", view.getInt("chunks")), x + w, y, 0.7F, DIM);
        }
        y += 11;
        CompoundTag map = mapView();
        if (map == null) {
            GuiDraw.text(g, font, Component.translatable("hall.pioneers.population", view.getList("habitants", Tag.TAG_COMPOUND).size()), x, y, 0.8F,
                  TEXT, w);
            GuiDraw.text(g, font, Component.translatable("hall.pioneers.mood", view.getInt("mood")), x, y + 12, 0.8F, TEXT, w);
            y += 30;
        } else {
            //1.1.0 (lot 11) : tableau de bord
            CompoundTag d = map.getCompound("dash");
            int pop = d.getInt("adults") + d.getInt("children"), beds = d.getInt("beds"), mood = d.getInt("mood"), days = d.getInt("foodDays");
            int tw = (w - 12) / 4;
            tile(g, x, y, tw, Component.translatable("village.pioneers.dash.habitants"), String.valueOf(pop),
                  d.getInt("children") > 0 ? Component.translatable("village.pioneers.dash.children", d.getInt("children")) : null, GOOD);
            tile(g, x + tw + 4, y, tw, Component.translatable("village.pioneers.dash.beds"), String.valueOf(beds),
                  pop > beds ? Component.translatable("village.pioneers.dash.beds_missing", pop - beds) : null, pop > beds ? WARN : GOOD);
            tile(g, x + 2 * (tw + 4), y, tw, Component.translatable("village.pioneers.dash.mood"), mood + "/10", null,
                  mood >= 6 ? GOOD : mood >= 3 ? WARN : BAD);
            boolean kitchen = d.getInt("kitchens") > 0;
            tile(g, x + 3 * (tw + 4), y, tw, Component.translatable("village.pioneers.dash.food"), kitchen ? String.valueOf(d.getInt("food")) : "-",
                  !kitchen ? Component.translatable("village.pioneers.dash.no_kitchen")
                           : days < 0 ? null : Component.translatable("village.pioneers.dash.food_days", days),
                  !kitchen || days < 0 ? DIM : days >= 2 ? GOOD : days >= 1 ? WARN : BAD);
            y += 36;
            ListTag ps = map.getList("problems", Tag.TAG_COMPOUND);
            GuiDraw.text(g, font, Component.translatable("village.pioneers.map.blocking"), x, y, 0.75F, ACCENT, w);
            y += 10;
            if (ps.isEmpty()) {
                GuiDraw.text(g, font, Component.translatable("village.pioneers.map.all_good"), x, y, 0.7F, GOOD, w);
                y += 10;
            }
            for (int i = 0; i < ps.size() && i < 3; i++) {
                CompoundTag p = ps.getCompound(i);
                int sev = p.getByte("sev");
                int c = sev == 2 ? BAD : sev == 1 ? WARN : DIM;
                GuiDraw.text(g, font, Component.literal(sev == 2 ? "✗" : sev == 1 ? "!" : "•"), x, y, 0.75F, c, 8);
                Component text = Component.Serializer.fromJson(p.getString("text"));
                GuiDraw.text(g, font, text == null ? Component.empty() : text, x + 9, y, 0.68F, TEXT, w - 9);
                y += 10;
            }
            if (ps.size() > 3) {
                GuiDraw.text(g, font, Component.translatable("hall.pioneers.more_problems", ps.size() - 3), x + 9, y, 0.65F, DIM, w - 9);
                y += 10;
            }
            y += 3;
            ListTag today = map.getList("today", Tag.TAG_COMPOUND);
            GuiDraw.text(g, font, Component.translatable("village.pioneers.dash.today"), x, y, 0.75F, ACCENT, w);
            y += 10;
            if (today.isEmpty()) {
                GuiDraw.text(g, font, Component.translatable("village.pioneers.dash.nothing"), x, y, 0.68F, DIM, w);
                y += 12;
            } else {
                for (int i = 0; i < today.size() && i < 14; i++) {
                    CompoundTag c = today.getCompound(i);
                    net.minecraft.world.item.Item it = net.minecraft.core.registries.BuiltInRegistries.ITEM.get(
                          net.minecraft.resources.ResourceLocation.tryParse(c.getString("item")));
                    int ix = x + i * 20;
                    g.renderItem(new net.minecraft.world.item.ItemStack(it), ix, y);
                    GuiDraw.right(g, font, Component.literal(String.valueOf(c.getInt("n"))), ix + 18, y + 11, 0.55F, TEXT);
                    if (inside(mx, my, ix, y, 16, 16)) {
                        g.renderTooltip(font, new net.minecraft.world.item.ItemStack(it), mx, my);
                    }
                }
                y += 20;
            }
        }
        GuiDraw.text(g, font, Component.translatable("hall.pioneers.journal"), x, y, 0.75F, ACCENT, w);
        ListTag j = view.getList("journal", Tag.TAG_COMPOUND);
        int line = 0, max = Math.max(1, (top + H - 8 - (y + 10)) / 10);
        for (int i = j.size() - 1; i >= 0 && line < max; i--, line++) {
            CompoundTag e = j.getCompound(i);
            GuiDraw.text(g, font, Component.translatable("hall.pioneers.log.line", e.getLong("day") + 1,
                  Component.translatable(e.getString("key"), e.getString("arg"))), x, y + 10 + line * 10, 0.7F, DIM, w);
        }
    }

    /** 1.1.0 (lot 15) : petit bouton de l'onglet Village (allume quand son action est en cours). */
    private void hallButton(GuiGraphics g, int mx, int my, int x, int y, int w, Component label, boolean on, int color) {
        boolean hover = inside(mx, my, x, y, w, 11);
        g.fill(x, y, x + w, y + 11, on ? 0xFF000000 | (color & 0x00FFFFFF) : hover ? 0xFF33424A : 0xFF222A30);
        g.renderOutline(x, y, w, 11, on ? 0xFFFFFFFF : 0xFF3C4A57);
        GuiDraw.center(g, font, label, x + w / 2F, y + 2.5F, 0.65F, on ? 0xFF10161A : TEXT, w - 4);
    }

    /** 1.1.0 (lot 11) : case du tableau de bord (titre, nombre, sous-titre ; liseré de la couleur de l'etat). */
    private void tile(GuiGraphics g, int x, int y, int w, Component title, String value, @org.jetbrains.annotations.Nullable Component sub, int c) {
        g.fill(x, y, x + w, y + 32, 0xFF1A2228);
        g.fill(x, y, x + 2, y + 32, c);
        GuiDraw.text(g, font, title, x + 6, y + 3, 0.62F, DIM, w - 8);
        GuiDraw.text(g, font, Component.literal(value), x + 6, y + 12, 1.1F, 0xFFFFFFFF, w - 8);
        if (sub != null) {
            GuiDraw.text(g, font, sub, x + 6, y + 23, 0.56F, c, w - 8);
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

    private void parcels(GuiGraphics g, int x, int y, int w, int mx, int my) {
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
            if (parcelAt(mx, my) == i + scroll) {
                g.fill(x - 2, yy - 2, x + w + 2, yy + 8, 0xFF252F36);
            }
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

    /** 1.1.0 (lot 11) : Reglages sur deux colonnes : comportements et horaires a gauche, Annonces a droite. */
    private void settings(GuiGraphics g, int x, int y, int w, int mx, int my) {
        CompoundTag s = view.getCompound("settings");
        int cw = (w - 10) / 2;
        for (int i = 0; i < TOGGLES.length; i++) {
            onOff(g, mx, my, x, y + i * 14, cw, Component.translatable("hall.pioneers.setting." + TOGGLES[i]), s.getBoolean(TOGGLES[i]));
        }
        int[] hours = s.getIntArray("hours");
        for (int i = 0; i < HOURS.length && i < hours.length; i++) {
            int yy = y + (TOGGLES.length + i) * 14 + 6;
            GuiDraw.text(g, font, Component.translatable("hall.pioneers.setting." + HOURS[i]), x, yy + 2, 0.75F, TEXT, cw - 68);
            int bx = x + cw - 64;
            g.fill(bx, yy, bx + 12, yy + 12, manage() && inside(mx, my, bx, yy, 12, 12) ? 0xFF33424A : 0xFF222A30);
            g.fill(bx + 52, yy, bx + 64, yy + 12, manage() && inside(mx, my, bx + 52, yy, 12, 12) ? 0xFF33424A : 0xFF222A30);
            GuiDraw.text(g, font, Component.literal("−"), bx + 3, yy + 2, 0.8F, TEXT, 10);
            GuiDraw.text(g, font, Component.literal("+"), bx + 55, yy + 2, 0.8F, TEXT, 10);
            GuiDraw.text(g, font, Component.literal(hours[i] + " h"), bx + 18, yy + 2, 0.8F, ACCENT, 30);
        }
        int rx = x + cw + 10, bits = s.contains("notices") ? s.getInt("notices") : (1 << NOTICES.length) - 1;
        g.fill(rx - 6, y, rx - 5, y + 172, 0xFF2C3640);
        GuiDraw.text(g, font, Component.translatable("hall.pioneers.notices"), rx, y + 2, 0.8F, ACCENT, cw);
        GuiDraw.wrapped(g, font, Component.translatable("hall.pioneers.notices_hint"), rx, y + 12, 0.6F, DIM, cw, 3, 7);
        for (int i = 0; i < NOTICES.length; i++) {
            onOff(g, mx, my, rx, noticeY(y, i), cw, Component.translatable("hall.pioneers.notice." + NOTICES[i]), (bits & (1 << i)) != 0);
        }
    }

    private static int noticeY(int y, int i) {
        return y + 34 + i * 14;
    }

    /** Ligne Oui / Non : libelle a gauche, bouton a droite de la colonne. */
    private void onOff(GuiGraphics g, int mx, int my, int x, int y, int w, Component label, boolean on) {
        GuiDraw.text(g, font, label, x, y + 2, 0.75F, TEXT, w - 46);
        int bx = x + w - 40;
        g.fill(bx, y, bx + 40, y + 12, manage() && inside(mx, my, bx, y, 40, 12) ? 0xFF33424A : 0xFF222A30);
        GuiDraw.text(g, font, Component.translatable(on ? "hall.pioneers.on" : "hall.pioneers.off"), bx + 6, y + 2, 0.8F, on ? GOOD : DIM, 30);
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

    private static final int CELL = 11;

    /** 1.1.0 (lot 18) : couleurs de la carte des chunks : bloque, a prendre, village, autre village, Hotel de ville, trop loin, village occupe. */
    private static final int[] CHUNK_COLORS = {0xFF5A3434, 0xFF3F78B0, 0xFF4E9A5E, 0xFF8A6238, 0xFFF0D060, 0xFF20262C, 0xFF3A7A4A};
    private static final String[] CHUNK_KEYS = {"blocked", "free", "village", "other", "hall", "far", "used"};

    /** Carte a gauche, a droite : combien, ce que fait un clic sur le chunk survole (ou pourquoi il est refuse), et la legende. */
    private void chunks(GuiGraphics g, int x, int y, int mx, int my) {
        byte[] grid = view.getByteArray("grid");
        int n = (int) Math.round(Math.sqrt(grid.length)), over = -1;
        for (int i = 0; i < grid.length; i++) {
            int cx = x + (i % n) * CELL, cy = y + (i / n) * CELL;
            int s = Math.max(0, Math.min(CHUNK_COLORS.length - 1, grid[i]));
            boolean h = inside(mx, my, cx, cy, CELL, CELL);
            g.fill(cx, cy, cx + CELL - 1, cy + CELL - 1, CHUNK_COLORS[s]);
            if (s == 1) {
                GuiDraw.center(g, font, Component.literal("+"), cx + (CELL - 1) / 2F, cy + 1.5F, 0.8F, 0xFFCFE6FF, CELL);
            }
            if (h) {
                over = i;
                g.renderOutline(cx - 1, cy - 1, CELL + 1, CELL + 1, 0xFFFFFFFF);
            }
        }
        int px = view.getInt("px") - view.getInt("cx") + n / 2, pz = view.getInt("pz") - view.getInt("cz") + n / 2;
        if (px >= 0 && pz >= 0 && px < n && pz < n) {
            g.fill(x + px * CELL + 3, y + pz * CELL + 3, x + px * CELL + 7, y + pz * CELL + 7, 0xFFFFFFFF);
        }
        int rx = x + n * CELL + 8, rw = left + W - 10 - rx;
        GuiDraw.text(g, font, Component.translatable("hall.pioneers.chunks_count", view.getInt("chunks"), view.getInt("maxChunks")), rx, y, 0.8F, ACCENT, rw);
        int ry = y + 12;
        if (over >= 0) {
            int s = Math.max(0, Math.min(CHUNK_KEYS.length - 1, grid[over]));
            GuiDraw.text(g, font, Component.translatable("hall.pioneers.chunk_at", (view.getInt("cx") + over % n - n / 2) * 16 + 8,
                  (view.getInt("cz") + over / n - n / 2) * 16 + 8), rx, ry, 0.62F, DIM, rw);
            String why = view.getCompound("why").getString(String.valueOf(over));
            Component c = why.isEmpty() ? Component.translatable("hall.pioneers.chunk." + CHUNK_KEYS[s]) : Component.translatable("parcel.pioneers.fault." + why);
            GuiDraw.wrapped(g, font, c, rx, ry + 9, 0.68F, s == 1 ? 0xFF9CC8F0 : s == 0 || s == 3 ? BAD : TEXT, rw, 7, 8);
        } else {
            GuiDraw.wrapped(g, font, Component.translatable("hall.pioneers.chunks_help"), rx, ry, 0.64F, DIM, rw, 9, 8);
        }
        int ly = y + n * CELL - 7 * 9;
        for (int i = 0; i < CHUNK_KEYS.length; i++) {
            int[] order = {4, 6, 2, 1, 5, 0, 3};
            int k = order[i];
            g.fill(rx, ly + i * 9, rx + 6, ly + i * 9 + 6, CHUNK_COLORS[k]);
            GuiDraw.text(g, font, Component.translatable("hall.pioneers.legend." + CHUNK_KEYS[k]), rx + 9, ly + i * 9, 0.6F, DIM, rw - 9);
        }
    }

    /** Rang de la parcelle sous le pointeur dans l'onglet Parcelles, ou -1. */
    private int parcelAt(double mx, double my) {
        int row = (int) Math.floor((my - (top + 44)) / 10);
        int i = row + scroll;
        return mx >= left + 10 && mx < left + W - 10 && row >= 0 && row < 15 && i < view.getList("parcels", Tag.TAG_COMPOUND).size() ? i : -1;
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
        if (b == 0 && inside(mx, my, left + W - 92, top + 5, 84, 14)) {
            net.minecraft.client.Minecraft.getInstance().getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
                  net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK, 1.0F));
            openPlan();
            return true;
        }
        int tw = (W - 16) / TABS.length;
        for (int i = 0; i < TABS.length; i++) {
            if (inside(mx, my, left + 8 + i * tw, top + 22, tw - 2, 14)) {
                tab = i;
                scroll = 0;
                return true;
            }
        }
        //1.1.0 (lot 18) : clic sur une parcelle de la liste = son ecran
        if ("parcels".equals(TABS[tab]) && parcelAt(mx, my) >= 0) {
            CompoundTag t = new CompoundTag();
            t.putInt("id", view.getList("parcels", Tag.TAG_COMPOUND).getCompound(parcelAt(mx, my)).getInt("id"));
            VillageScreen.returnTo(this);
            RpNet.toServer(RpActions.PARCEL_OPEN, t);
            return true;
        }
        if (!manage()) {
            return super.mouseClicked(mx, my, b);
        }
        int x = left + 10, y = top + 44, w = W - 20;
        if ("village".equals(TABS[tab])) {
            //1.1.0 (lot 15) : rassembler, alerte
            String op = inside(mx, my, x + w - 124, y - 2, 60, 11) ? "gather" : inside(mx, my, x + w - 60, y - 2, 60, 11) ? "alert" : null;
            if (op != null) {
                CompoundTag t = new CompoundTag();
                t.putString("op", op);
                send(t);
                return true;
            }
        }
        if ("warehouse".equals(TABS[tab]) && view.contains("warehouse") && warehouseClick(mx, my)) {
            return true;
        }
        if ("settings".equals(TABS[tab])) {
            int cw = (w - 10) / 2;
            for (int i = 0; i < TOGGLES.length; i++) {
                if (inside(mx, my, x + cw - 40, y + i * 14, 40, 12)) {
                    CompoundTag t = new CompoundTag();
                    t.putString("op", "setting");
                    t.putString("key", TOGGLES[i]);
                    send(t);
                    return true;
                }
            }
            //1.1.0 (lot 11) : annonces
            for (int i = 0; i < NOTICES.length; i++) {
                if (inside(mx, my, x + cw + 10 + cw - 40, noticeY(y, i), 40, 12)) {
                    CompoundTag t = new CompoundTag();
                    t.putString("op", "setting");
                    t.putString("key", "notice_" + NOTICES[i]);
                    send(t);
                    return true;
                }
            }
            for (int i = 0; i < HOURS.length; i++) {
                int yy = y + (TOGGLES.length + i) * 14 + 6, bx = x + cw - 64;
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
            int i = (int) Math.floor((mx - x) / CELL), j = (int) Math.floor((my - y) / CELL);
            if (i >= 0 && j >= 0 && i < n && j < n) {
                CompoundTag t = new CompoundTag();
                t.putString("op", "chunk");
                t.putInt("cx", view.getInt("cx") + i - n / 2);
                t.putInt("cz", view.getInt("cz") + j - n / 2);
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
