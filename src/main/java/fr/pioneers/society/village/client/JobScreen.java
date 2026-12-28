package fr.pioneers.society.village.client;

import fr.pioneers.client.gui.GuiDraw;
import fr.pioneers.core.profile.RpActions;
import fr.pioneers.core.profile.RpNet;
import fr.pioneers.society.village.job.JobKind;
import fr.pioneers.society.village.job.JobLevels;
import fr.pioneers.society.village.job.JobTools;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.IntConsumer;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.NotNull;

/**
 * 1.1.0 (lot 10) : ECRAN D'UN BLOC METIER (specification phase 2, Interfaces claires). En-tete : niveau et sa barre, ETAT en une phrase
 * (pastille coloree), case Outil (clic : la reprendre ; on la remplit par clic droit sur le bloc avec l'outil). A gauche, toujours : « Ce
 * qu'il faut » (lignes cochees ou barrees, avec quoi faire). Onglets : Production (cocher, garder N, recherche, quantite par jour),
 * Parcelles (montrer, regler), Ouvriers (embaucher, renvoyer), Stock et demandes, Journal, Niveau. Vue {@code JOB_VIEW}, reglages
 * {@code JOB_EDIT} ; ouvert au clic droit ou a distance ({@code JOB_OPEN}).
 */
public class JobScreen extends VillageScreen {

    private static final String[] TABS = {"production", "parcels", "workers", "stock", "journal", "level"};
    private static final int W = 344, H = 232, LEFT_W = 116, ROW = 18;
    private CompoundTag view;
    private final BlockPos pos;
    private int tab, scroll;
    private EditBox search;
    /** 1.1.0 (lot 13) : onglet ouvert par le prochain ecran (galerie des ecrans), ou null. */
    @org.jetbrains.annotations.Nullable
    public static String openTab;

    public JobScreen(CompoundTag view) {
        super(titleOf(view), W, H);
        this.view = view;
        this.pos = NbtUtils.readBlockPos(view.getCompound("pos"));
    }

    private static Component titleOf(CompoundTag v) {
        String kind = v.getString("kind");
        return kind.isEmpty() ? Component.empty() : Component.translatable("block.pioneers." + kind);
    }

    /** Vue recue du serveur : ouvre l'ecran ({@code open}) ou met a jour celui qui est ouvert sur ce bloc. */
    static void receive(CompoundTag t) {
        Minecraft mc = Minecraft.getInstance();
        BlockPos p = NbtUtils.readBlockPos(t.getCompound("pos"));
        if (mc.screen instanceof JobScreen s && s.pos.equals(p)) {
            s.view = t;
        } else if (t.getBoolean("open")) {
            JobScreen s = new JobScreen(t);
            s.claimBack();
            if (openTab != null) {
                s.tab = Math.max(0, java.util.Arrays.asList(TABS).indexOf(openTab));
                openTab = null;
            }
            s.picking = openPick;
            openPick = -1;
            mc.setScreen(s);
        }
    }

    @Override
    protected void refresh() {
        CompoundTag t = new CompoundTag();
        t.put("pos", NbtUtils.writeBlockPos(pos));
        RpNet.toServer(RpActions.JOB_OPEN, t);
    }

    @Override
    protected void init() {
        super.init();
        search = new EditBox(font, left + LEFT_W + 16, top + 58, panelWidth - LEFT_W - 24, 12, Component.translatable("job.pioneers.ui.search"));
        search.setHint(Component.translatable("job.pioneers.ui.search").withStyle(ChatFormatting.DARK_GRAY));
        search.setBordered(true);
        search.setResponder(s -> scroll = 0);
        addRenderableWidget(search);
    }

    private void send(String op, CompoundTag t) {
        t.put("pos", NbtUtils.writeBlockPos(pos));
        t.putString("op", op);
        RpNet.toServer(RpActions.JOB_EDIT, t);
    }

    private void send(String op) {
        send(op, new CompoundTag());
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        scroll = Math.max(0, scroll - (int) Math.signum(delta));
        return true;
    }

    @Override
    public void render(@NotNull GuiGraphics g, int mx, int my, float pt) {
        search.visible = "production".equals(TABS[tab]) && view.contains("crafts");
        super.render(g, mx, my, pt);
    }

    @Override
    protected void drawContents(GuiGraphics g, int rx, int ry, float pt) {
        //lot 20 : le choix de l'outil est par-dessus : rien ne reagit dessous
        int mx = picking >= 0 ? -1000 : rx, my = picking >= 0 ? -1000 : ry;
        header(g, mx, my);
        int tw = (panelWidth - 16 - 5 * 3) / TABS.length;
        for (int i = 0; i < TABS.length; i++) {
            int idx = i;
            chip(g, mx, my, left + 8 + i * (tw + 3), top + 40, tw, 13, Component.translatable("job.pioneers.tab." + TABS[i]), i == tab, 0x2E9E78, () -> {
                tab = idx;
                scroll = 0;
            });
        }
        int y0 = top + 58, bottom = top + panelHeight - 8;
        g.fill(left + LEFT_W + 10, y0, left + LEFT_W + 11, bottom, D_LINE);
        checks(g, left + 8, y0, LEFT_W, mx, my);
        int x = left + LEFT_W + 16, w = panelWidth - LEFT_W - 24;
        beginClip(g, x - 2, y0, x + w + 2, bottom);
        switch (TABS[tab]) {
            case "production" -> production(g, x, y0, w, bottom, mx, my);
            case "parcels" -> parcels(g, x, y0, w, mx, my);
            case "workers" -> workers(g, x, y0, w, mx, my);
            case "stock" -> stock(g, x, y0, w, bottom, mx, my);
            case "journal" -> journal(g, x, y0, w, bottom);
            default -> level(g, x, y0, w, mx, my);
        }
        endClip(g);
        picker(g, rx, ry);
    }

    // ------------------------------------------------------------------ en-tete et « Ce qu'il faut »

    private void header(GuiGraphics g, int mx, int my) {
        int lvl = view.getInt("level"), xp = view.getInt("xp"), from = view.getInt("xpFrom"), to = view.getInt("xpTo");
        int y = top + 21;
        GuiDraw.text(g, font, Component.translatable("job.pioneers.ui.level", lvl), left + 8, y, 0.8F, D_TEXT, 40);
        double frac = to < 0 ? 1 : (xp - from) / (double) Math.max(1, to - from);
        GuiDraw.bar(g, left + 46, y + 1, 70, 5, frac, ACCENT);
        GuiDraw.text(g, font, to < 0 ? Component.translatable("job.pioneers.ui.mastery") : Component.literal(xp + " / " + to), left + 120, y,
              0.62F, D_DIM, 50);
        tooltip(mx, my, left + 8, y - 2, 112, 10, Component.translatable("job.pioneers.ui.speed", view.getInt("speed") + " %"));
        pill(g, left + 172, top + 17, panelWidth - 172 - 8, 15, json(view.getString("phrase")), view.getInt("phraseState"));
    }

    /** 1.1.0 (lot 20) : case Outil dont le choix est ouvert (-1 : aucune). */
    private int picking = -1;
    /** Galerie des ecrans : case dont le choix s'ouvre avec l'ecran. */
    public static int openPick = -1;

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (key == org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE && picking >= 0) {
            picking = -1;
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }

    /**
     * 1.1.0 (lot 20, Guillaume : « on ne peut pas donner l'outil au villageois ») : les cases Outil, sous leur ligne. Vide : l'outil attendu en
     * fantome ; clic : les outils de l'inventaire qui y vont ; clic droit : reprendre l'outil.
     */
    private int tools(GuiGraphics g, int x, int y, int mx, int my) {
        ListTag ts = view.getList("tools", Tag.TAG_COMPOUND);
        for (int i = 0; i < ts.size(); i++) {
            CompoundTag t = ts.getCompound(i);
            int sx = x + i * 20 + 1, slot = t.getInt("slot");
            ItemStack tool = t.contains("tool") ? ItemStack.of(t.getCompound("tool")) : ItemStack.EMPTY, want = ItemStack.of(t.getCompound("example"));
            darkSlot(g, sx, y);
            g.renderOutline(sx - 1, y - 1, 18, 18, t.getBoolean("missing") ? C_BAD : picking == slot ? 0xFF3FD0A0 : D_LINE);
            List<Component> tip = new ArrayList<>();
            if (tool.isEmpty()) {
                g.renderItem(want, sx, y);
                g.pose().pushPose();
                g.pose().translate(0, 0, 200);
                g.fill(sx, y, sx + 16, y + 16, 0x80141A20);
                g.pose().popPose();
                tip.add(t.getString("family").isEmpty() ? Component.translatable("job.pioneers.ui.tool")
                                                        : Component.translatable("job.pioneers.family." + t.getString("family")));
                tip.add(Component.translatable("job.pioneers.ui.tool_empty", want.getHoverName()).withStyle(ChatFormatting.GRAY));
            } else {
                g.renderItem(tool, sx, y);
                g.renderItemDecorations(font, tool, sx, y);
                tip.addAll(getTooltipFromItem(minecraft, tool));
                tip.add(Component.translatable("job.pioneers.ui.tool_take").withStyle(ChatFormatting.GRAY));
            }
            if (picking < 0 && over(mx, my, sx, y, 16, 16)) {
                tooltip(tip);
            }
            boolean full = !tool.isEmpty();
            clickBoth(sx, y, 16, 16, () -> {
                if (lastButton == 1) {
                    if (full) {
                        CompoundTag o = new CompoundTag();
                        o.putInt("slot", slot);
                        send("tool_take", o);
                    }
                    return;
                }
                List<Integer> from = candidates(slot);
                if (from.size() == 1 && !full) {
                    putTool(slot, from.get(0));
                } else {
                    picking = slot;
                }
            });
        }
        return y + 21;
    }

    /** Cases de l'inventaire du joueur qui tiennent un outil pour cette case (un seul par objet identique). */
    private List<Integer> candidates(int slot) {
        List<Integer> out = new ArrayList<>();
        JobKind k = JobKind.byId(view.getString("kind"));
        if (k != null && minecraft != null && minecraft.player != null) {
            for (int i = 0; i < minecraft.player.getInventory().getContainerSize(); i++) {
                if (JobTools.fits(k, slot, minecraft.player.getInventory().getItem(i))) {
                    out.add(i);
                }
            }
        }
        return out;
    }

    private void putTool(int slot, int from) {
        CompoundTag o = new CompoundTag();
        o.putInt("slot", slot);
        o.putInt("from", from);
        send("tool_put", o);
        picking = -1;
    }

    /** Choix de l'outil, par-dessus l'ecran : les outils de l'inventaire, ou ce qu'il faudrait. */
    private void picker(GuiGraphics g, int mx, int my) {
        if (picking < 0) {
            return;
        }
        List<Integer> from = candidates(picking);
        int cols = 7, rows = Math.max(1, (from.size() + cols - 1) / cols), w = cols * 20 + 14, h = 22 + rows * 20 + (from.isEmpty() ? 14 : 0);
        int x = left + 12, y = top + 74;
        clickBoth(0, 0, width, height, () -> picking = -1);
        g.pose().pushPose();
        g.pose().translate(0, 0, 300);
        darkPanel(g, x, y, w, h);
        clickBoth(x, y, w, h, () -> {
        });
        GuiDraw.text(g, font, Component.translatable("job.pioneers.ui.tool_pick"), x + 7, y + 6, 0.75F, D_TEXT, w - 14);
        if (from.isEmpty()) {
            wrapped(g, Component.translatable("job.pioneers.ui.tool_pick_none"), x + 7, y + 19, 0.65F, D_DIM, w - 14, 3);
        }
        int slot = picking;
        for (int i = 0; i < from.size() && i < 35; i++) {
            int n = from.get(i), sx = x + 8 + i % cols * 20, sy = y + 19 + i / cols * 20;
            ItemStack s = minecraft.player.getInventory().getItem(n);
            boolean on = over(mx, my, sx, sy, 16, 16);
            darkSlot(g, sx, sy);
            g.renderOutline(sx - 1, sy - 1, 18, 18, on ? 0xFF3FD0A0 : D_LINE);
            g.renderItem(s, sx, sy);
            g.renderItemDecorations(font, s, sx, sy);
            if (on) {
                List<Component> tip = new ArrayList<>(getTooltipFromItem(minecraft, s));
                tip.add(Component.translatable("job.pioneers.ui.tool_put").withStyle(ChatFormatting.GRAY));
                tooltip(tip);
            }
            click(sx, sy, 16, 16, () -> putTool(slot, n));
        }
        g.pose().popPose();
    }

    private void checks(GuiGraphics g, int x, int y, int w, int mx, int my) {
        y = section(g, x, y, w, Component.translatable("job.pioneers.ui.needs_title"));
        ListTag cs = view.getList("checks", Tag.TAG_COMPOUND);
        for (int i = 0; i < cs.size(); i++) {
            CompoundTag c = cs.getCompound(i);
            int state = c.getByte("state");
            ItemStack icon = stack(c.getString("icon"));
            int y1 = check(g, x, y, w, state, json(c.getString("label")), c.contains("hint") ? json(c.getString("hint")) : null, mx, my);
            if ("tool".equals(c.getString("id"))) {
                y = tools(g, x + 10, y1 + 1, mx, my);
                continue;
            }
            if (!icon.isEmpty() && state != OK && state != INFO) {
                item(g, icon, x + w - 11, y, 0.6F);
            }
            y = y1;
            //1.1.0 (lot 18) : bouton qui regle la ligne (tracer la parcelle, l'agrandir jusqu'au coffre)
            if (c.contains("fix")) {
                String op = c.getString("fix");
                primary(g, mx, my, x + 10, y - 1, Math.min(w - 12, 120), 12, Component.translatable("job.pioneers.fix." + op), true, () -> {
                    CompoundTag t = new CompoundTag();
                    t.put("pos", view.getCompound("pos"));
                    t.putString("op", op);
                    RpNet.toServer(RpActions.JOB_EDIT, t);
                });
                y += 15;
            }
        }
    }

    // ------------------------------------------------------------------ production

    private void production(GuiGraphics g, int x, int y, int w, int bottom, int mx, int my) {
        if (view.contains("pen")) {
            pen(g, x, y, w, mx, my);
            return;
        }
        if (view.contains("site")) {
            site(g, x, y, w, bottom, mx, my);
            return;
        }
        if (view.contains("guard")) {
            //1.1.0 (lot 15) : Poste de garde : ou il fait sa ronde, garde de nuit
            y = section(g, x, y, w, Component.translatable("job.pioneers.guard.title"));
            String[] modes = {"patrol", "village", "post"};
            int cw = (w - 8) / 3;
            for (int i = 0; i < modes.length; i++) {
                String mode = modes[i];
                chip(g, mx, my, x + i * (cw + 4), y, cw, 14, Component.translatable("job.pioneers.guard." + mode), mode.equals(view.getString("guard")),
                      0x2E9E78, () -> {
                          CompoundTag t = new CompoundTag();
                          t.putString("key", "guard");
                          t.putString("value", mode);
                          send("setting", t);
                      });
                tooltip(mx, my, x + i * (cw + 4), y, cw, 14, Component.translatable("job.pioneers.guard." + mode + ".tip"));
            }
            y += 20;
            toggle(g, mx, my, x, y + 2, w, Component.translatable("job.pioneers.guard.night"), view.getBoolean("night"), () -> setting("night"));
            tooltip(mx, my, x, y, w, 12, Component.translatable("job.pioneers.guard.night.tip"));
            y += 16;
            wrapped(g, Component.translatable("job.pioneers.guard.hint"), x, y, 0.6F, D_DIM, w, 5);
            return;
        }
        if (view.contains("crafts")) {
            crafts(g, x, y + 16, w, bottom, mx, my);
            return;
        }
        ListTag ps = view.getList("products", Tag.TAG_COMPOUND);
        String kind = view.getString("kind");
        if (!ps.isEmpty()) {
            GuiDraw.text(g, font, Component.translatable("job.pioneers.ui.col_product"), x + 22, y, 0.6F, D_FAINT, 80);
            GuiDraw.right(g, font, Component.translatable("job.pioneers.ui.col_stock"), x + w - 92, y, 0.6F, D_FAINT);
            GuiDraw.center(g, font, Component.translatable("job.pioneers.ui.col_keep"), x + w - 56, y, 0.6F, D_FAINT, 46);
            GuiDraw.right(g, font, Component.translatable("job.pioneers.ui.col_day"), x + w, y, 0.6F, D_FAINT);
            y += 10;
        }
        for (int i = 0; i < ps.size(); i++) {
            CompoundTag p = ps.getCompound(i);
            String id = p.getString("id");
            Component name = id.startsWith("crop:") ? stack(p.getString("item")).getHoverName()
                                                    : Component.translatable("job.pioneers.product." + kind + "." + id);
            row(g, x, y, w, mx, my, p.getBoolean("on"), stack(p.getString("item")), name, p.getInt("count"), p.getInt("keep"), p.getInt("perDay"),
                  () -> {
                      CompoundTag t = new CompoundTag();
                      t.putString("id", id);
                      send("product", t);
                  }, v -> {
                      CompoundTag t = new CompoundTag();
                      t.putString("id", id);
                      t.putInt("value", v);
                      send("keep", t);
                  });
            y += ROW;
        }
        if (ps.isEmpty() && "farm".equals(kind)) {
            y += wrapped(g, Component.translatable("job.pioneers.ui.farm_no_field"), x, y, 0.68F, D_DIM, w, 4) + 4;
        }
        if (view.contains("depth")) {
            //1.1.0 (lot 4) : fond du puits de la Mine
            y += 4;
            GuiDraw.text(g, font, Component.translatable("job.pioneers.ui.depth_label"), x, y + 2, 0.7F, D_TEXT, 90);
            stepper(g, mx, my, x + w - 70, y, 70, view.getInt("depth"), view.getInt("depthMin"), view.getInt("depthMax"), 8, v -> {
                CompoundTag t = new CompoundTag();
                t.putInt("value", v);
                send("depth", t);
            });
            y += 16;
            GuiDraw.text(g, font, Component.translatable("job.pioneers.ui.dug", view.getInt("dug")), x, y, 0.62F, D_DIM, w);
            y += 12;
        }
        if (view.contains("ores")) {
            //1.1.0 (lot 13) : minerais du fond, chance par geste ; clic : minerai vise (poids x3), encore : tous
            y = section(g, x, y, w, Component.translatable("job.pioneers.ui.ore_target"));
            ListTag os = view.getList("ores", Tag.TAG_COMPOUND);
            for (int i = 0; i < os.size(); i++) {
                CompoundTag o = os.getCompound(i);
                ItemStack s = stack(o.getString("item"));
                int ox = x + i * 26;
                iconChip(g, mx, my, ox, y, 20, 20, s, o.getBoolean("target"), 0xE8C46A, () -> {
                    CompoundTag t = new CompoundTag();
                    t.putString("item", o.getString("item"));
                    send("ore", t);
                });
                GuiDraw.center(g, font, Component.literal(o.getInt("pct") + " %"), ox + 10, y + 22, 0.55F, o.getBoolean("target") ? 0xFFE8C46A : D_DIM, 26);
                if (over(mx, my, ox, y, 20, 20)) {
                    tooltip(List.of(s.getHoverName(), Component.translatable("job.pioneers.ui.ore_pct", o.getInt("pct") + " %", o.getInt("gesture") + " %")
                          .withStyle(ChatFormatting.GRAY), Component.translatable(o.getBoolean("target") ? "job.pioneers.ui.ore_untarget"
                                                                                                        : "job.pioneers.ui.ore_target_tip")
                          .withStyle(ChatFormatting.GRAY)));
                }
            }
            y += 32;
        }
        if (view.contains("demands")) {
            //1.1.0 (lot 5) : Entrepot : demandes des blocs metier, commandes en cours
            ListTag ds = view.getList("demands", Tag.TAG_COMPOUND);
            y = section(g, x, y, w, Component.translatable("job.pioneers.ui.demands", ds.size(), view.getInt("orders")));
            y = grid(g, ds, x, y, w, mx, my);
            //1.1.0 (lot 13) : ce que portent les Coursiers, et pour qui ; commandes annulables
            ListTag bags = view.getList("bags", Tag.TAG_COMPOUND);
            y = section(g, x, y + 2, w, Component.translatable("job.pioneers.ui.bags", bags.size()));
            if (bags.isEmpty()) {
                GuiDraw.text(g, font, Component.translatable("job.pioneers.ui.bags_none"), x, y, 0.62F, D_DIM, w);
                y += 10;
            }
            for (int i = 0; i < bags.size() && i < 4; i++) {
                CompoundTag b = bags.getCompound(i);
                ItemStack s = stack(b.getString("item"));
                item(g, s, x, y - 1, 0.6F);
                GuiDraw.text(g, font, Component.translatable("job.pioneers.ui.bag_line", json(b.getString("who")), b.getInt("n"), s.getHoverName(),
                      json(b.getString("to"))), x + 12, y, 0.6F, D_TEXT, w - 12);
                y += 10;
            }
            ListTag ol = view.getList("orderList", Tag.TAG_COMPOUND);
            if (!ol.isEmpty()) {
                y = section(g, x, y + 2, w, Component.translatable("job.pioneers.ui.orders_title", ol.size()));
                for (int i = 0; i < ol.size() && i < 3; i++) {
                    CompoundTag o = ol.getCompound(i);
                    ItemStack s = stack(o.getString("item"));
                    item(g, s, x, y - 1, 0.6F);
                    GuiDraw.text(g, font, Component.translatable(o.getBoolean("requested") ? "job.pioneers.ui.order_line_req" : "job.pioneers.ui.order_line",
                          o.getInt("n"), s.getHoverName(), o.getString("who")), x + 12, y, 0.6F, D_TEXT, w - 30);
                    int idx = i;
                    button(g, mx, my, x + w - 14, y - 2, 12, 11, Component.literal("×"), true, () -> {
                        CompoundTag t = new CompoundTag();
                        t.putInt("i", idx);
                        send("order_cancel", t);
                    });
                    tooltip(mx, my, x + w - 14, y - 2, 12, 11, Component.translatable("job.pioneers.ui.order_cancel"));
                    y += 12;
                }
            }
        }
        if (!ps.isEmpty()) {
            wrapped(g, Component.translatable("job.pioneers.ui.keep_hint"), x, Math.max(y + 4, bottom - 18), 0.58F, D_FAINT, w, 3);
        }
    }

    /** 1.1.0 (lot 16) : bouton a confirmer (Demolir, Abandonner) : second clic dans les 3 s. */
    @org.jetbrains.annotations.Nullable
    private String confirm;
    private long confirmAt;

    /**
     * 1.1.0 (lot 16) : le Chantier : le plan confie au Batisseur (nom, etape, avancement, couche), ses boutons (nouveau plan ou modifier au
     * planificateur, montrer, reparer, demolir, abandonner), le devis (reste a poser, cadre vert : de quoi au stockage ou porte, ambre : en
     * partie, rouge : rien) et les reglages (deblais, entretien, parcelle d'une maison finie).
     */
    private void site(GuiGraphics g, int x, int y, int w, int bottom, int mx, int my) {
        CompoundTag st = view.getCompound("site");
        y = section(g, x, y, w, Component.translatable("job.pioneers.site.title"));
        int bw = (w - 9) / 4;
        if (!st.getBoolean("has")) {
            y += wrapped(g, Component.translatable("job.pioneers.site.none"), x, y, 0.64F, D_DIM, w, 6) + 4;
            primary(g, mx, my, x, y, w, 16, Component.translatable("job.pioneers.site.new"), true, () -> planner(false, ""));
            tooltip(mx, my, x, y, w, 16, Component.translatable("job.pioneers.site.new.tip"));
            y += 22;
        } else {
            String phase = st.getString("phase");
            boolean done = "done".equals(phase);
            String name = st.getString("name");
            Component title = st.getBoolean("demolition") ? Component.translatable("job.pioneers.site.demolition_of", name) : Component.literal(name);
            GuiDraw.text(g, font, title, x, y + 1, 0.78F, D_TEXT, w - 64);
            int pc = done ? C_OK : st.getBoolean("waiting") ? C_WARN : 0xFF8FC8FF;
            GuiDraw.right(g, font, Component.translatable("job.pioneers.site.phase." + phase), x + w, y + 1, 0.66F, pc);
            y += 11;
            //avancement
            int pct = st.getInt("pct");
            g.fill(x, y, x + w, y + 7, 0xFF151C21);
            g.fill(x, y, x + Math.round(w * Math.min(100, pct) / 100F), y + 7, 0xFF000000 | (pc & 0xFFFFFF));
            g.renderOutline(x, y, w, 7, 0xFF33414A);
            GuiDraw.center(g, font, Component.literal(pct + " %"), x + w / 2F, y, 0.55F, 0xFFFFFFFF, w);
            y += 10;
            Component counts = "survey".equals(phase) ? Component.translatable("job.pioneers.site.surveying")
                                                      : Component.translatable("job.pioneers.site.counts", st.getInt("placed"), st.getInt("removed"),
                                                            st.getInt("toPlace"), st.getInt("toRemove"));
            y += wrapped(g, counts, x, y, 0.6F, D_DIM, w, 2) + 1;
            int[] layer = st.getIntArray("layer"), size = st.getIntArray("size");
            if (layer.length == 2 || size.length == 3) {
                Component info = size.length == 3 ? Component.translatable("job.pioneers.site.size", size[0], size[1], size[2]) : Component.empty();
                if (layer.length == 2) {
                    info = Component.translatable("job.pioneers.site.layer", layer[0], layer[1]).append(" · ").append(info);
                }
                GuiDraw.text(g, font, info, x, y, 0.58F, D_FAINT, w);
                y += 9;
            }
            if (st.getInt("blocked") > 0) {
                y += wrapped(g, Component.translatable("job.pioneers.site.blocked", st.getInt("blocked")), x, y, 0.58F, C_WARN, w, 2) + 1;
            }
            y += 2;
            //boutons
            button(g, mx, my, x, y, bw, 14, Component.translatable(done ? "job.pioneers.site.new_short" : "job.pioneers.site.edit"), true,
                  () -> planner(!done, name));
            tooltip(mx, my, x, y, bw, 14, Component.translatable(done ? "job.pioneers.site.new.tip" : "job.pioneers.site.edit.tip"));
            button(g, mx, my, x + bw + 3, y, bw, 14, Component.translatable("job.pioneers.site.show"), true, () -> send("site_show"));
            tooltip(mx, my, x + bw + 3, y, bw, 14, Component.translatable("job.pioneers.site.show.tip"));
            if (done) {
                button(g, mx, my, x + 2 * (bw + 3), y, bw, 14, Component.translatable("job.pioneers.site.repair"), true, () -> send("site_repair"));
                tooltip(mx, my, x + 2 * (bw + 3), y, bw, 14, Component.translatable("job.pioneers.site.repair.tip"));
                confirmButton(g, mx, my, x + 3 * (bw + 3), y, bw, "site_demolish", Component.translatable("job.pioneers.site.demolish"),
                      Component.translatable("job.pioneers.site.demolish.tip"));
            } else {
                confirmButton(g, mx, my, x + 2 * (bw + 3), y, 2 * bw + 3, "site_cancel", Component.translatable("job.pioneers.site.cancel"),
                      Component.translatable("job.pioneers.site.cancel.tip"));
            }
            y += 18;
            //devis
            ListTag bill = st.getList("bill", Tag.TAG_COMPOUND);
            if (!bill.isEmpty()) {
                y = section(g, x, y, w, Component.translatable("job.pioneers.site.materials", st.getInt("kinds")));
                y = billGrid(g, bill, x, y, w, Math.max(20, bottom - 44 - y), mx, my);
            } else if (!done) {
                GuiDraw.text(g, font, Component.translatable("job.pioneers.site.no_materials"), x, y, 0.6F, D_DIM, w);
                y += 11;
            }
        }
        //reglages, en bas
        int ty = Math.max(y + 2, bottom - 40);
        toggle(g, mx, my, x, ty, w, Component.translatable("job.pioneers.site.debris"), st.getBoolean("debris"), () -> setting("no_debris"));
        tooltip(mx, my, x, ty - 2, w, 12, Component.translatable("job.pioneers.site.debris.tip"));
        ty += 13;
        toggle(g, mx, my, x, ty, w, Component.translatable("job.pioneers.site.maintain"), st.getBoolean("maintain"), () -> setting("maintain"));
        tooltip(mx, my, x, ty - 2, w, 12, Component.translatable("job.pioneers.site.maintain.tip"));
        ty += 13;
        toggle(g, mx, my, x, ty, w, Component.translatable("job.pioneers.site.parcel"), st.getBoolean("parcel"), () -> setting("no_parcel"));
        tooltip(mx, my, x, ty - 2, w, 12, Component.translatable("job.pioneers.site.parcel.tip"));
    }

    /** Bouton a deux clics : le premier arme (« Confirmer ? »), le second dans les 3 s envoie {@code op}. */
    private void confirmButton(GuiGraphics g, int mx, int my, int x, int y, int w, String op, Component label, Component tip) {
        boolean armed = op.equals(confirm) && net.minecraft.Util.getMillis() - confirmAt < 3000;
        button(g, mx, my, x, y, w, 14, armed ? Component.translatable("job.pioneers.site.confirm").withStyle(ChatFormatting.RED) : label, true, () -> {
            if (op.equals(confirm) && net.minecraft.Util.getMillis() - confirmAt < 3000) {
                confirm = null;
                send(op);
            } else {
                confirm = op;
                confirmAt = net.minecraft.Util.getMillis();
            }
        });
        tooltip(mx, my, x, y, w, 14, tip);
    }

    /** Ouvre le planificateur de travaux en mode chantier (nouveau plan : la Bibliotheque d'abord ; modifier : le plan du serveur). */
    private void planner(boolean edit, String name) {
        minecraft.setScreen(fr.pioneers.logistics.robotics.client.WorksPlannerScreen.site(this, pos, edit, name));
    }

    /**
     * Devis du chantier : icones avec le nombre qui reste a poser, cadre colore selon ce qui est a portee (stockage et porte) ; infobulle :
     * reste, au stockage, porte par le Batisseur. Hauteur bornee a {@code maxH} (le reste : « + n »).
     */
    private int billGrid(GuiGraphics g, ListTag bill, int x, int y, int w, int maxH, int mx, int my) {
        int per = Math.max(1, w / 20), rows = Math.max(1, maxH / 20);
        int shown = Math.min(bill.size(), per * rows);
        for (int i = 0; i < shown; i++) {
            CompoundTag c = bill.getCompound(i);
            ItemStack s = stack(c.getString("item"));
            int cx = x + (i % per) * 20, cy = y + (i / per) * 20;
            int n = c.getInt("n"), have = c.getInt("have") + c.getInt("carried");
            int frame = have >= n ? C_OK : have > 0 ? C_WARN : C_BAD;
            darkSlot(g, cx + 1, cy + 1);
            g.renderOutline(cx, cy, 18, 18, frame);
            g.renderItem(s, cx + 1, cy + 1);
            if (over(mx, my, cx, cy, 18, 18)) {
                tooltip(List.of(s.getHoverName(), Component.translatable("job.pioneers.site.bill_tip", n, c.getInt("have"), c.getInt("carried"))
                      .withStyle(ChatFormatting.GRAY)));
            }
        }
        g.pose().pushPose();
        g.pose().translate(0, 0, 200);
        for (int i = 0; i < shown; i++) {
            int cx = x + (i % per) * 20, cy = y + (i / per) * 20;
            GuiDraw.right(g, font, Component.literal(compact(bill.getCompound(i).getInt("n"))), cx + 18, cy + 12, 0.55F, 0xFFFFFFFF);
        }
        g.pose().popPose();
        int used = (shown + per - 1) / per;
        y += used * 20 + 1;
        if (shown < bill.size()) {
            GuiDraw.text(g, font, Component.translatable("job.pioneers.site.more", bill.size() - shown), x, y, 0.55F, D_FAINT, w);
            y += 9;
        }
        return y;
    }

    /**
     * 1.1.0 (lot 12) : l'Enclos : troupeau par espece (case : l'Eleveur s'en occupe ; nombre voulu : il fait reproduire en dessous et abat
     * au-dessus si « abattre le surplus ») et reglages de l'elevage.
     */
    private void pen(GuiGraphics g, int x, int y, int w, int mx, int my) {
        CompoundTag pen = view.getCompound("pen");
        y = section(g, x, y, w, Component.translatable("job.pioneers.pen.herd"));
        ListTag hs = pen.getList("herds", Tag.TAG_COMPOUND);
        if (hs.isEmpty()) {
            y += wrapped(g, Component.translatable("job.pioneers.pen.empty"), x, y, 0.66F, D_DIM, w, 4) + 4;
        } else {
            //colonnes : espece (case : l'Eleveur s'en occupe), nombre voulu
            GuiDraw.text(g, font, Component.translatable("job.pioneers.pen.col_species"), x + 27, y, 0.6F, D_FAINT, 80);
            GuiDraw.center(g, font, Component.translatable("job.pioneers.pen.want"), x + w - 62, y, 0.6F, D_FAINT, 62);
            y += 10;
        }
        for (int i = 0; i < hs.size(); i++) {
            CompoundTag h = hs.getCompound(i);
            String id = h.getString("id");
            boolean on = h.getBoolean("on");
            boolean hover = over(mx, my, x, y, w - 76, ROW - 2);
            if (hover) {
                g.fill(x - 2, y - 1, x + w + 2, y + ROW - 2, 0x30FFFFFF);
            }
            g.fill(x, y + 4, x + 9, y + 13, 0xFF222A30);
            g.renderOutline(x, y + 4, 9, 9, on ? ACCENT : 0xFF3C4A57);
            if (on) {
                g.fill(x + 2, y + 6, x + 7, y + 11, ACCENT);
            }
            item(g, stack(h.getString("icon")), x + 11, y + 1, 0.85F);
            GuiDraw.text(g, font, json(h.getString("name")), x + 27, y + 1, 0.7F, on ? D_TEXT : D_DIM, w - 27 - 76);
            Component detail = h.getInt("males") >= 0
                               ? Component.translatable("job.pioneers.pen.count_sexed", h.getInt("males"), h.getInt("females"), h.getInt("babies"))
                               : Component.translatable("job.pioneers.pen.count", h.getInt("count") - h.getInt("babies"), h.getInt("babies"));
            GuiDraw.text(g, font, detail, x + 27, y + 9, 0.56F, D_DIM, w - 27 - 68);
            click(x, y, w - 76, ROW - 2, () -> {
                CompoundTag t = new CompoundTag();
                t.putString("id", id);
                send("product", t);
            });
            if (hover) {
                tooltip(List.of(Component.translatable("job.pioneers.pen.herd_tip")));
            }
            stepper(g, mx, my, x + w - 62, y + 2, 62, h.getInt("keep"), 0, 64, 4, v -> {
                CompoundTag t = new CompoundTag();
                t.putString("id", id);
                t.putInt("value", v);
                send("keep", t);
            });
            y += ROW;
        }
        y = section(g, x, y + 2, w, Component.translatable("job.pioneers.pen.settings"));
        ListTag fs = pen.getList("flags", Tag.TAG_COMPOUND);
        int cw = (w - 6) / 2;
        for (int i = 0; i < fs.size(); i++) {
            CompoundTag f = fs.getCompound(i);
            String id = f.getString("id");
            Component label = switch (id) {
                case "shear" -> Component.translatable("job.pioneers.pen.flag.shear", pen.getInt("shears"));
                case "milk" -> Component.translatable("job.pioneers.pen.flag.milk", pen.getInt("buckets"));
                case "honey" -> Component.translatable("job.pioneers.pen.flag.honey", pen.getInt("frames"));
                default -> Component.translatable("job.pioneers.pen.flag." + id);
            };
            int fx = x + (i % 2) * (cw + 6), fy = y + (i / 2) * 13;
            toggle(g, mx, my, fx, fy + 2, cw, label, f.getBoolean("on"), () -> {
                CompoundTag t = new CompoundTag();
                t.putString("id", id);
                send("product", t);
            });
            tooltip(mx, my, fx, fy, cw, 12, Component.translatable("job.pioneers.pen.flag." + id + ".tip"));
        }
    }

    /** Ligne d'un produit : case, icone, nom, stock, « garder N » (0 = sans limite), quantite par jour. */
    private void row(GuiGraphics g, int x, int y, int w, int mx, int my, boolean on, ItemStack icon, Component name, int count, int keep, int perDay,
          Runnable toggle, IntConsumer setKeep) {
        boolean hover = over(mx, my, x, y, w - 100, ROW - 2);
        if (hover) {
            g.fill(x - 2, y - 1, x + w + 2, y + ROW - 2, 0x30FFFFFF);
        }
        g.fill(x, y + 4, x + 9, y + 13, 0xFF222A30);
        g.renderOutline(x, y + 4, 9, 9, on ? ACCENT : 0xFF3C4A57);
        if (on) {
            g.fill(x + 2, y + 6, x + 7, y + 11, ACCENT);
        }
        item(g, icon, x + 11, y + 1, 0.85F);
        GuiDraw.text(g, font, name, x + 27, y + 5, 0.7F, on ? D_TEXT : D_DIM, w - 27 - 100);
        click(x, y, w - 100, ROW - 2, toggle);
        if (count >= 0) {
            GuiDraw.right(g, font, Component.literal(compact(count)), x + w - 92, y + 5, 0.68F, D_DIM);
        }
        if (on || keep > 0) {
            keepControl(g, mx, my, x + w - 82, y + 2, keep, setKeep);
        }
        if (perDay >= 0) {
            GuiDraw.right(g, font, Component.literal(perDay > 0 ? "≈ " + perDay : "—"), x + w, y + 5, 0.68F, D_DIM);
        }
    }

    /** « garder N » : − valeur + (Maj : pas de 16) ; 0 s'affiche ∞ (jusqu'au stockage plein). */
    private void keepControl(GuiGraphics g, int mx, int my, int x, int y, int value, IntConsumer set) {
        int step = hasShiftDown() ? 16 : 1;
        button(g, mx, my, x, y, 11, 12, Component.literal("-"), value > 0, () -> set.accept(Math.max(0, value - step)));
        g.fill(x + 12, y, x + 40, y + 12, 0xFF0E1419);
        GuiDraw.center(g, font, Component.literal(value <= 0 ? "∞" : String.valueOf(value)), x + 26, y + 3, 0.75F, ACCENT, 26);
        button(g, mx, my, x + 41, y, 11, 12, Component.literal("+"), value < 9999, () -> set.accept(Math.min(9999, value + step)));
    }

    /** Recettes d'un artisan (cochees en tete), filtrees par la recherche, molette pour defiler. */
    private void crafts(GuiGraphics g, int x, int y, int w, int bottom, int mx, int my) {
        ListTag cs = view.getList("crafts", Tag.TAG_COMPOUND);
        String q = search == null ? "" : search.getValue().trim().toLowerCase(Locale.ROOT);
        List<CompoundTag> shown = new ArrayList<>();
        for (int i = 0; i < cs.size(); i++) {
            CompoundTag c = cs.getCompound(i);
            if (q.isEmpty() || stack(c.getString("item")).getHoverName().getString().toLowerCase(Locale.ROOT).contains(q)) {
                shown.add(c);
            }
        }
        int rows = Math.max(1, (bottom - y - 12) / ROW);
        scroll = Math.max(0, Math.min(scroll, shown.size() - rows));
        for (int r = 0; r < rows && r + scroll < shown.size(); r++) {
            CompoundTag c = shown.get(r + scroll);
            int i = c.getInt("i");
            ItemStack it = stack(c.getString("item"));
            it.setCount(Math.max(1, c.getByte("n")));
            boolean on = c.getBoolean("on");
            boolean listed = c.contains("count");
            row(g, x, y, w - 4, mx, my, on, it, it.getHoverName(), listed ? c.getInt("count") : -1, on ? c.getInt("keep") : 0, -1, () -> {
                CompoundTag t = new CompoundTag();
                t.putInt("i", i);
                send("craft", t);
            }, v -> {
                CompoundTag t = new CompoundTag();
                t.putInt("i", i);
                t.putInt("value", v);
                send("craftkeep", t);
            });
            makeControl(g, mx, my, x + w - 24, y + 2, i, c.getInt("make"), listed ? c.getInt("perDay") : -1);
            y += ROW;
        }
        GuiDraw.text(g, font, Component.translatable("job.pioneers.ui.crafts_count", shown.size(), cs.size()), x, bottom - 9, 0.58F, D_FAINT, w / 2 - 4);
        if (view.contains("answer")) {
            //1.1.0 (lot 13) : il fait aussi ce que le village demande (recette de reference d'un objet demande)
            int tx = x + w / 2;
            toggle(g, mx, my, tx, bottom - 10, w / 2, Component.translatable("job.pioneers.ui.answer"), view.getBoolean("answer"), () -> setting("no_answer"));
            tooltip(mx, my, tx, bottom - 12, w / 2, 12, Component.translatable("job.pioneers.ui.answer_tip"));
        }
    }

    /**
     * 1.1.0 (lot 13) : commande « faire N » d'une recette : « + » sans commande, sinon ce qui reste a faire ; clic +1 (Maj : +8), clic droit :
     * annuler. Infobulle : la commande et ce qu'il en fait par jour.
     */
    private void makeControl(GuiGraphics g, int mx, int my, int x, int y, int i, int make, int perDay) {
        boolean hover = over(mx, my, x, y, 24, 12);
        g.fill(x, y, x + 24, y + 12, make > 0 ? 0xFF2E5E4E : hover ? 0xFF3A4C5C : 0xFF2A3540);
        g.renderOutline(x, y, 24, 12, make > 0 ? ACCENT : hover ? 0xFF6F8EA6 : 0xFF3C4A57);
        GuiDraw.center(g, font, Component.literal(make > 0 ? compact(make) : "+"), x + 12, y + 3, 0.72F, make > 0 ? 0xFFFFFFFF : D_TEXT, 22);
        clickBoth(x, y, 24, 12, () -> {
            CompoundTag t = new CompoundTag();
            t.putInt("i", i);
            if (lastButton == 1) {
                t.putBoolean("clear", true);
            } else {
                t.putInt("delta", hasShiftDown() ? 8 : 1);
            }
            send("make", t);
        });
        if (hover) {
            List<Component> tip = new ArrayList<>();
            tip.add(make > 0 ? Component.translatable("job.pioneers.ui.make_left", make) : Component.translatable("job.pioneers.ui.make_none"));
            tip.add(Component.translatable("job.pioneers.ui.make_tip").withStyle(ChatFormatting.GRAY));
            if (perDay > 0) {
                tip.add(Component.translatable("job.pioneers.ui.per_day", perDay).withStyle(ChatFormatting.GRAY));
            }
            tooltip(tip);
        }
    }

    // ------------------------------------------------------------------ parcelles

    private void parcels(GuiGraphics g, int x, int y, int w, int mx, int my) {
        if (!view.contains("building")) {
            wrapped(g, Component.translatable("job.pioneers.ui.no_building"), x, y, 0.7F, C_BAD, w, 4);
            return;
        }
        y = section(g, x, y, w, Component.translatable("job.pioneers.ui.building"));
        y = parcelRow(g, view.getCompound("building"), x, y, w, mx, my, true);
        ListTag ws = view.getList("works", Tag.TAG_COMPOUND);
        y = section(g, x, y + 4, w, Component.translatable("job.pioneers.ui.works", ws.size()));
        if (ws.isEmpty()) {
            wrapped(g, Component.translatable("job.pioneers.ui.no_works"), x, y, 0.66F, D_DIM, w, 4);
            return;
        }
        for (int i = scroll; i < ws.size(); i++) {
            y = parcelRow(g, ws.getCompound(i), x, y, w, mx, my, false);
        }
    }

    private int parcelRow(GuiGraphics g, CompoundTag p, int x, int y, int w, int mx, int my, boolean building) {
        String type = p.getString("type");
        int color = 0xFF000000 | fr.pioneers.society.village.parcel.ParcelType.byId(type).color;
        g.fill(x, y + 3, x + 6, y + 9, color);
        Component name = p.getString("name").isEmpty() ? Component.translatable("parcel.pioneers.type." + type) : Component.literal(p.getString("name"));
        boolean dim = !building && !p.getBoolean("used");
        GuiDraw.text(g, font, name, x + 9, y + 2, 0.72F, p.contains("fault") ? C_BAD : dim ? D_DIM : D_TEXT, w - 110);
        String size = p.getInt("w") + "×" + p.getInt("d");
        if (p.contains("crop")) {
            item(g, stack(p.getString("crop")), x + w - 104, y, 0.6F);
        }
        GuiDraw.right(g, font, Component.literal(size), x + w - 72, y + 3, 0.62F, D_DIM);
        int id = p.getInt("id");
        button(g, mx, my, x + w - 68, y, 32, 12, Component.translatable("job.pioneers.ui.show"), true, () -> {
            CompoundTag t = new CompoundTag();
            t.putInt("id", id);
            t.putString("op", "show");
            RpNet.toServer(RpActions.PARCEL_EDIT, t);
        });
        button(g, mx, my, x + w - 34, y, 34, 12, Component.translatable("job.pioneers.ui.settings"), true, () -> {
            CompoundTag t = new CompoundTag();
            t.putInt("id", id);
            returnTo(this);
            RpNet.toServer(RpActions.PARCEL_OPEN, t);
        });
        y += 14;
        if (p.contains("fault")) {
            y += wrapped(g, Component.translatable("parcel.pioneers.fault." + p.getString("fault")), x + 9, y, 0.6F, C_BAD, w - 9, 2) + 2;
        } else if (dim) {
            y += wrapped(g, Component.translatable("job.pioneers.ui.unused"), x + 9, y, 0.6F, D_FAINT, w - 9, 2) + 2;
        }
        return y + 2;
    }

    // ------------------------------------------------------------------ ouvriers

    private void workers(GuiGraphics g, int x, int y, int w, int mx, int my) {
        ListTag ws = view.getList("workers", Tag.TAG_COMPOUND);
        int max = view.getInt("maxWorkers");
        y = section(g, x, y, w, Component.translatable("job.pioneers.ui.places", ws.size(), max));
        for (int i = 0; i < ws.size(); i++) {
            CompoundTag c = ws.getCompound(i);
            GuiDraw.text(g, font, json(c.getString("name")), x, y + 1, 0.8F, D_TEXT, w - 70);
            int mood = c.getInt("mood");
            if (mood >= 0) {
                int col = mood >= 7 ? C_OK : mood >= 4 ? C_WARN : C_BAD;
                GuiDraw.text(g, font, Component.translatable("job.pioneers.ui.mood", mood), x, y + 11, 0.6F, col, 60);
                GuiDraw.text(g, font, json(c.getString("doing")), x + 50, y + 11, 0.6F, D_DIM, w - 50);
            } else {
                GuiDraw.text(g, font, Component.translatable("job.pioneers.ui.far"), x, y + 11, 0.6F, D_FAINT, w);
            }
            java.util.UUID id = c.getUUID("id");
            button(g, mx, my, x + w - 58, y, 58, 12, Component.translatable("job.pioneers.ui.free"), true, () -> {
                CompoundTag t = new CompoundTag();
                t.putUUID("id", id);
                send("free", t);
            });
            y += 24;
        }
        int free = view.getInt("unemployed");
        if (ws.size() < max) {
            primary(g, mx, my, x, y + 2, 120, 14, Component.translatable("job.pioneers.ui.hire_n", free), free > 0, () -> send("hire"));
            if (free == 0) {
                wrapped(g, Component.translatable("job.pioneers.hint.workers"), x, y + 20, 0.62F, D_DIM, w, 4);
            }
        } else {
            wrapped(g, Component.translatable("job.pioneers.ui.full", max), x, y + 2, 0.62F, D_DIM, w, 3);
        }
    }

    // ------------------------------------------------------------------ stock et demandes

    /**
     * 1.1.0 (lot 13) : ce qui manque d'abord, avec sa provenance (en route, a l'Entrepot, chez un bloc metier, fait au village, a apporter),
     * le bouton « Deposer » (depuis l'inventaire du joueur) et le reglage « va chercher lui-meme » ; puis le stock (les rangees qui tiennent).
     */
    private void stock(GuiGraphics g, int x, int y, int w, int bottom, int mx, int my) {
        ListTag ns = view.getList("needs", Tag.TAG_COMPOUND);
        if (view.contains("needs")) {
            y = section(g, x, y, w, Component.translatable("job.pioneers.ui.needs_list", ns.size()));
            if (ns.isEmpty()) {
                GuiDraw.text(g, font, Component.translatable("job.pioneers.ui.needs_none"), x, y, 0.66F, D_DIM, w);
                y += 11;
            }
            for (int i = 0; i < ns.size() && i < 6; i++) {
                CompoundTag c = ns.getCompound(i);
                ItemStack s = stack(c.getString("item"));
                String where = c.getString("where");
                item(g, s, x, y + 1, 0.75F);
                GuiDraw.text(g, font, Component.literal(c.getInt("n") + " × ").append(s.getHoverName()), x + 15, y, 0.64F, D_TEXT, w - 15);
                Component from = c.contains("from") ? json(c.getString("from")) : Component.empty();
                GuiDraw.text(g, font, Component.translatable("job.pioneers.where." + where, from), x + 15, y + 7, 0.56F, whereColor(where), w - 15);
                tooltip(mx, my, x, y, w, 14, Component.translatable("job.pioneers.where." + where + ".tip"));
                y += 15;
            }
            int can = view.getInt("canDeposit");
            if (!ns.isEmpty()) {
                primary(g, mx, my, x, y + 1, 96, 13, Component.translatable("job.pioneers.ui.deposit", can), can > 0, () -> send("deposit"));
                tooltip(mx, my, x, y + 1, 96, 13, Component.translatable("job.pioneers.ui.deposit_tip"));
            }
            if (view.contains("fetch")) {
                int tx = ns.isEmpty() ? x : x + 102;
                toggle(g, mx, my, tx, y + 3, x + w - tx, Component.translatable("job.pioneers.ui.fetch"), view.getBoolean("fetch"), () -> setting("no_fetch"));
                tooltip(mx, my, tx, y + 1, x + w - tx, 12, Component.translatable("job.pioneers.ui.fetch_tip"));
            }
            y += 18;
        }
        ListTag st = view.getList("stock", Tag.TAG_COMPOUND);
        y = section(g, x, y, w, Component.translatable("job.pioneers.ui.stock_title"));
        if (!view.getBoolean("storage")) {
            wrapped(g, Component.translatable("job.pioneers.hint.storage"), x, y, 0.66F, C_BAD, w, 3);
        } else if (st.isEmpty()) {
            GuiDraw.text(g, font, Component.translatable("job.pioneers.ui.stock_empty"), x, y, 0.66F, D_DIM, w);
        } else {
            //les rangees qui tiennent ; le reste : « + N »
            int per = Math.max(1, w / 20), rows = Math.max(1, (bottom - y) / 20);
            ListTag shown = new ListTag();
            for (int i = 0; i < st.size() && i < per * rows; i++) {
                shown.add(st.get(i));
            }
            grid(g, shown, x, y, w, mx, my);
            if (st.size() > shown.size()) {
                GuiDraw.right(g, font, Component.literal("+ " + (st.size() - shown.size())), x + w, bottom - 7, 0.58F, D_FAINT);
            }
        }
    }

    /** Couleur d'une provenance : en route / Entrepot (bon), bloc metier (bleu), fait au village (attente), a apporter (mauvais). */
    private static int whereColor(String where) {
        return switch (where) {
            case "carried", "warehouse" -> 0xFF7FD69A;
            case "stocked" -> 0xFF8EC5E8;
            case "made" -> 0xFFE8C46A;
            default -> 0xFFE88A7A;
        };
    }

    /** Bascule d'un reglage du bloc (cote serveur : seulement ceux que le metier connait). */
    private void setting(String key) {
        CompoundTag t = new CompoundTag();
        t.putString("key", key);
        send("setting", t);
    }

    /** Grille d'objets avec leur nombre (infobulle : le nom). Renvoie le y suivant. */
    private int grid(GuiGraphics g, ListTag items, int x, int y, int w, int mx, int my) {
        int per = Math.max(1, w / 20);
        for (int i = 0; i < items.size(); i++) {
            CompoundTag c = items.getCompound(i);
            ItemStack s = stack(c.getString("item"));
            int cx = x + (i % per) * 20, cy = y + (i / per) * 20;
            darkSlot(g, cx + 1, cy + 1);
            g.renderItem(s, cx + 1, cy + 1);
            if (over(mx, my, cx, cy, 18, 18)) {
                tooltip(List.of(s.getHoverName(), Component.literal("× " + c.getInt("n")).withStyle(ChatFormatting.GRAY)));
            }
        }
        //1.1.0 (lot 13) : les nombres par-dessus toutes les icones (une icone voisine ne les couvre plus)
        g.pose().pushPose();
        g.pose().translate(0, 0, 200);
        for (int i = 0; i < items.size(); i++) {
            int cx = x + (i % per) * 20, cy = y + (i / per) * 20;
            GuiDraw.right(g, font, Component.literal(compact(items.getCompound(i).getInt("n"))), cx + 18, cy + 12, 0.55F, 0xFFFFFFFF);
        }
        g.pose().popPose();
        return y + ((items.size() + per - 1) / per) * 20 + 2;
    }

    // ------------------------------------------------------------------ journal et niveau

    private void journal(GuiGraphics g, int x, int y, int w, int bottom) {
        ListTag js = view.getList("journal", Tag.TAG_COMPOUND);
        y = section(g, x, y, w, Component.translatable("job.pioneers.ui.journal_title"));
        if (js.isEmpty()) {
            GuiDraw.text(g, font, Component.translatable("job.pioneers.ui.journal_empty"), x, y, 0.66F, D_DIM, w);
            return;
        }
        long today = view.getLong("today");
        scroll = Math.min(scroll, Math.max(0, js.size() - 1));
        for (int i = scroll; i < js.size() && y < bottom - 8; i++) {
            CompoundTag c = js.getCompound(i);
            long d = c.getLong("d");
            Component when = d == today ? Component.translatable("job.pioneers.ui.today_at", c.getByte("h"))
                                        : Component.translatable("job.pioneers.ui.day_at", d + 1, c.getByte("h"));
            GuiDraw.text(g, font, when, x, y, 0.58F, D_FAINT, w);
            y += 7;
            y += wrapped(g, json(c.getString("text")), x, y, 0.66F, D_TEXT, w, 3) + 3;
        }
    }

    private void level(GuiGraphics g, int x, int y, int w, int mx, int my) {
        int lvl = view.getInt("level"), xp = view.getInt("xp"), from = view.getInt("xpFrom"), to = view.getInt("xpTo");
        y = section(g, x, y, w, Component.translatable("job.pioneers.ui.level_long", lvl, JobLevels.MAX));
        double frac = to < 0 ? 1 : (xp - from) / (double) Math.max(1, to - from);
        GuiDraw.bar(g, x, y, w, 6, frac, ACCENT);
        y += 9;
        GuiDraw.text(g, font, to < 0 ? Component.translatable("job.pioneers.ui.xp_max", xp) : Component.translatable("job.pioneers.ui.xp", xp, to),
              x, y, 0.66F, D_DIM, w);
        y += 12;
        GuiDraw.text(g, font, Component.translatable("job.pioneers.ui.speed", view.getInt("speed") + " %"), x, y, 0.72F, D_TEXT, w);
        y += 11;
        GuiDraw.text(g, font, Component.translatable("job.pioneers.ui.workers_max", view.getInt("maxWorkers")), x, y, 0.72F, D_TEXT, w);
        y += 14;
        if (lvl < JobLevels.MAX) {
            y = section(g, x, y, w, Component.translatable("job.pioneers.ui.next_title"));
            for (int n = lvl + 1; n <= Math.min(JobLevels.MAX, lvl + 3); n++) {
                y += wrapped(g, Component.translatable("job.pioneers.ui.next." + n), x, y, 0.64F, n == lvl + 1 ? D_TEXT : D_DIM, w, 3) + 3;
            }
        }
        y += wrapped(g, Component.translatable("job.pioneers.ui.xp_hint"), x, y + 4, 0.58F, D_FAINT, w, 3) + 8;
        //1.1.0 (lot 15) : copier les reglages de ce bloc, les coller sur un autre bloc du meme metier
        y = section(g, x, y, w, Component.translatable("job.pioneers.ui.clipboard"));
        button(g, mx, my, x, y, 96, 13, Component.translatable("job.pioneers.ui.copy"), true, () -> send("copy"));
        button(g, mx, my, x + 102, y, 96, 13, Component.translatable("job.pioneers.ui.paste"), true, () -> send("paste"));
        tooltip(mx, my, x, y, 198, 13, Component.translatable("job.pioneers.ui.clipboard_tip"));
    }
}
