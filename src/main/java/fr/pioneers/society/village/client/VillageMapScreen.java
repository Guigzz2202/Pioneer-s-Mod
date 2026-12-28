package fr.pioneers.society.village.client;

import fr.pioneers.client.gui.GuiDraw;
import fr.pioneers.client.minimap.TerrainTiles;
import fr.pioneers.core.profile.RpActions;
import fr.pioneers.core.profile.RpNet;
import fr.pioneers.society.village.parcel.ParcelType;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;

/**
 * 1.1.0 (lot 11) : le PLAN DU VILLAGE (specification phase 2, Plan du village) : vue de dessus sur le terrain deja releve par la minimap,
 * chunks du village (contour dore), parcelles a la couleur de leur type (rouge : invalide), blocs metier a la couleur de leur etat, habitants
 * charges a la couleur de ce qu'ils font (cercle rouge : bloque). Survol : la fiche de l'element ; clic : son ecran, a distance (parcelle,
 * bloc metier, bloc de l'habitant), puis retour au plan a la fermeture. Glisser : deplacer ; molette : zoom. Panneau de droite : Alertes
 * (« Ce qui bloque », du plus grave au moins grave, clic = centrer), Bilan (tableau de bord de l'HDV), Habitants, Production (7 jours par
 * bloc). Vue complete demandee toutes les 2 s tant que le plan est ouvert.
 */
public class VillageMapScreen extends VillageScreen {

    private static final int W = 460, H = 270, SIDE = 176;
    private static final String[] SIDES = {"problems", "dash", "people", "stats"};
    private static final int GOLD = 0xFFE8C66A;

    private record P(int id, ParcelType type, Component name, boolean named, int x0, int z0, int x1, int z1, @Nullable String fault, @Nullable String job,
                     @Nullable BlockPos jp, int lvl, int w, int mw, int st, Component phrase, ItemStack crop) {
    }

    private record Hb(Component name, String role, int x, int z, int b, ItemStack need, String state, String js, boolean baby, int mood,
                      @Nullable BlockPos job, @Nullable java.util.UUID id) {
    }

    private record Pb(int sev, Component text, String what, int id, @Nullable BlockPos pos) {
    }

    private record Blk(String kind, BlockPos pos, int[] days, ItemStack top) {
    }

    private record Edge(int x0, int z0, int x1, int z1) {
    }

    @Nullable
    private UUID founder;
    private CompoundTag view = new CompoundTag();
    private final List<P> parcels = new ArrayList<>();
    /** 1.1.0 (lot 16) : chantiers en cours : emprise du plan, avancement, nom, bloc Chantier. */
    private record Site(int x0, int z0, int x1, int z1, int pct, String name, BlockPos jp) {
    }

    private final List<Site> sites = new ArrayList<>();
    private final List<Hb> people = new ArrayList<>();
    private final List<Pb> problems = new ArrayList<>();
    private final List<Blk> blocks = new ArrayList<>();
    private final List<Edge> edges = new ArrayList<>();
    private long[] chunks = new long[0];
    @Nullable
    private BlockPos hall;
    private boolean centered, sideChosen;
    private double cx, cz, bpp = 1;
    private String side = "problems";
    private boolean fTerrain = true, fParcels = true, fJobs = true, fPeople = true;
    private int scroll, contentH;
    private long nextAsk;
    private int mx0, my0, mw, mh;
    //glisser la carte
    private boolean pressed, moved;
    private double pressX, pressY, lastX, lastY;
    //element survole (calcule a chaque image) : action du clic
    @Nullable
    private Runnable hoverAction;
    //repere qui clignote apres un clic dans la liste
    private int flashX0, flashZ0, flashX1, flashZ1;
    private long flashUntil;

    public VillageMapScreen(@Nullable UUID founder) {
        super(Component.translatable("village.pioneers.map.title"), W, H);
        this.founder = founder;
    }

    /** Ouvre le plan du village de ce fondateur (null : le village du joueur). */
    public static void open(@Nullable UUID founder) {
        Minecraft.getInstance().setScreen(new VillageMapScreen(founder));
    }

    @Override
    protected void init() {
        super.init();
        mx0 = left + 8;
        my0 = top + 22;
        mw = panelWidth - 16 - SIDE - 6;
        mh = panelHeight - 22 - 8 - 16;
        CompoundTag last = VillageMapData.view();
        if (!view.contains("dim") && last != null && last.getBoolean("full") && matches(last)) {
            read(last);
        }
        ask();
    }

    @Override
    protected void refresh() {
        ask();
    }

    private boolean matches(CompoundTag t) {
        return founder == null || !t.hasUUID("founder") || founder.equals(t.getUUID("founder"));
    }

    private void ask() {
        nextAsk = Util.getMillis() + 2000;
        VillageMapData.ask(true, founder);
    }

    @Override
    public void tick() {
        super.tick();
        if (Util.getMillis() >= nextAsk) {
            ask();
        }
    }

    void read(CompoundTag t) {
        if (t.getBoolean("none")) {
            view = t;
            return;
        }
        if (!t.getBoolean("full") || !matches(t)) {
            return;
        }
        view = t;
        if (founder == null && t.hasUUID("founder")) {
            founder = t.getUUID("founder");
        }
        hall = t.contains("hall") ? NbtUtils.readBlockPos(t.getCompound("hall")) : null;
        parse();
        if (!centered) {
            centered = true;
            fit();
        }
        if (!sideChosen) {
            sideChosen = true;
            side = problems.isEmpty() ? "dash" : "problems";
        }
    }

    private void parse() {
        parcels.clear();
        sites.clear();
        for (Tag tag : view.getList("parcels", Tag.TAG_COMPOUND)) {
            CompoundTag c = (CompoundTag) tag;
            int[] b = c.getIntArray("b");
            if (b.length < 4) {
                continue;
            }
            ParcelType type = ParcelType.byId(c.getString("type"));
            Component name = c.getString("name").isEmpty() ? Component.translatable("parcel.pioneers.type." + type.id())
                                                           : Component.literal(c.getString("name"));
            int[] sb = c.getIntArray("site");
            if (sb.length == 5 && c.contains("jp")) {
                sites.add(new Site(sb[0], sb[1], sb[2], sb[3], sb[4], c.getString("siteName"), NbtUtils.readBlockPos(c.getCompound("jp"))));
            }
            parcels.add(new P(c.getInt("id"), type, name, !c.getString("name").isEmpty(), b[0], b[1], b[2] + 1, b[3] + 1, c.contains("fault") ? c.getString("fault") : null,
                  c.contains("job") ? c.getString("job") : null, c.contains("jp") ? NbtUtils.readBlockPos(c.getCompound("jp")) : null,
                  c.getInt("lvl"), c.getInt("w"), c.getInt("mw"), c.getByte("st"), json(c.getString("ph")), stack(c.getString("crop"))));
        }
        //les plus petites parcelles par-dessus (Puits dans la Mine)
        parcels.sort((a, b) -> Integer.compare((b.x1 - b.x0) * (b.z1 - b.z0), (a.x1 - a.x0) * (a.z1 - a.z0)));
        people.clear();
        for (Tag tag : view.getList("habitants", Tag.TAG_COMPOUND)) {
            CompoundTag c = (CompoundTag) tag;
            people.add(new Hb(json(c.getString("n")), c.getString("r"), c.getInt("x"), c.getInt("z"), c.getByte("b"), stack(c.getString("need")),
                  c.getString("s"), c.getString("js"), c.getBoolean("baby"), c.getInt("mood"),
                  c.contains("job") ? NbtUtils.readBlockPos(c.getCompound("job")) : null, c.hasUUID("id") ? c.getUUID("id") : null));
        }
        people.sort((a, b) -> a.name().getString().compareToIgnoreCase(b.name().getString()));
        problems.clear();
        for (Tag tag : view.getList("problems", Tag.TAG_COMPOUND)) {
            CompoundTag c = (CompoundTag) tag;
            problems.add(new Pb(c.getByte("sev"), json(c.getString("text")), c.getString("what"), c.getInt("id"),
                  c.contains("pos") ? NbtUtils.readBlockPos(c.getCompound("pos")) : null));
        }
        blocks.clear();
        for (Tag tag : view.getList("blocks", Tag.TAG_COMPOUND)) {
            CompoundTag c = (CompoundTag) tag;
            blocks.add(new Blk(c.getString("kind"), NbtUtils.readBlockPos(c.getCompound("pos")), c.getIntArray("days"), stack(c.getString("top"))));
        }
        blocks.sort((a, b) -> Integer.compare(total(b.days()), total(a.days())));
        long[] cs = view.getLongArray("chunks");
        if (!java.util.Arrays.equals(cs, chunks)) {
            chunks = cs;
            edges.clear();
            LongOpenHashSet set = new LongOpenHashSet(cs);
            for (long c : cs) {
                int cxx = ChunkPos.getX(c), czz = ChunkPos.getZ(c), x0 = cxx << 4, z0 = czz << 4;
                if (!set.contains(ChunkPos.asLong(cxx, czz - 1))) {
                    edges.add(new Edge(x0, z0, x0 + 16, z0));
                }
                if (!set.contains(ChunkPos.asLong(cxx, czz + 1))) {
                    edges.add(new Edge(x0, z0 + 16, x0 + 16, z0 + 16));
                }
                if (!set.contains(ChunkPos.asLong(cxx - 1, czz))) {
                    edges.add(new Edge(x0, z0, x0, z0 + 16));
                }
                if (!set.contains(ChunkPos.asLong(cxx + 1, czz))) {
                    edges.add(new Edge(x0 + 16, z0, x0 + 16, z0 + 16));
                }
            }
        }
    }

    private static int total(int[] days) {
        int n = 0;
        for (int d : days) {
            n += d;
        }
        return n;
    }

    /** Cadre la carte sur les parcelles et l'HDV (marge de 12 blocs), sinon sur les chunks du village. */
    private void fit() {
        if (!parcels.isEmpty()) {
            int x0 = Integer.MAX_VALUE, z0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, z1 = Integer.MIN_VALUE;
            for (P p : parcels) {
                x0 = Math.min(x0, p.x0());
                z0 = Math.min(z0, p.z0());
                x1 = Math.max(x1, p.x1());
                z1 = Math.max(z1, p.z1());
            }
            if (hall != null) {
                x0 = Math.min(x0, hall.getX());
                z0 = Math.min(z0, hall.getZ());
                x1 = Math.max(x1, hall.getX() + 1);
                z1 = Math.max(z1, hall.getZ() + 1);
            }
            x0 -= 12;
            z0 -= 12;
            x1 += 12;
            z1 += 12;
            cx = (x0 + x1) / 2.0;
            cz = (z0 + z1) / 2.0;
            bpp = zoomStep(Math.max((x1 - x0) / (double) Math.max(16, mw - 8), (z1 - z0) / (double) Math.max(16, mh - 8)));
            return;
        }
        if (chunks.length == 0) {
            if (hall != null) {
                cx = hall.getX() + 0.5;
                cz = hall.getZ() + 0.5;
            }
            bpp = 0.5;
            return;
        }
        int x0 = Integer.MAX_VALUE, z0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, z1 = Integer.MIN_VALUE;
        for (long c : chunks) {
            x0 = Math.min(x0, ChunkPos.getX(c) << 4);
            z0 = Math.min(z0, ChunkPos.getZ(c) << 4);
            x1 = Math.max(x1, (ChunkPos.getX(c) << 4) + 16);
            z1 = Math.max(z1, (ChunkPos.getZ(c) << 4) + 16);
        }
        cx = (x0 + x1) / 2.0;
        cz = (z0 + z1) / 2.0;
        bpp = zoomStep(Math.max((x1 - x0) / (double) Math.max(16, mw - 16), (z1 - z0) / (double) Math.max(16, mh - 16)));
    }

    /** Zoom par paliers lisibles (le terrain reste net) : 1/4, 1/3, 1/2, 2/3, 1, 1,5, 2, 3, 4 blocs par pixel. */
    private static final double[] ZOOMS = {0.25, 1 / 3.0, 0.5, 2 / 3.0, 1, 1.5, 2, 3, 4};

    private static double zoomStep(double want) {
        for (double z : ZOOMS) {
            if (z >= want - 1e-6) {
                return z;
            }
        }
        return ZOOMS[ZOOMS.length - 1];
    }

    private void zoom(int dir, double ax, double ay) {
        int i = 0;
        while (i < ZOOMS.length - 1 && ZOOMS[i] < bpp - 1e-6) {
            i++;
        }
        int j = Mth.clamp(i + dir, 0, ZOOMS.length - 1);
        if (j == i) {
            return;
        }
        //le point du monde sous le pointeur reste en place
        double wx = worldX(ax), wz = worldZ(ay);
        bpp = ZOOMS[j];
        cx = wx - (ax - (mx0 + mw / 2.0)) * bpp;
        cz = wz - (ay - (my0 + mh / 2.0)) * bpp;
    }

    private double worldX(double sx) {
        return cx + (sx - (mx0 + mw / 2.0)) * bpp;
    }

    private double worldZ(double sy) {
        return cz + (sy - (my0 + mh / 2.0)) * bpp;
    }

    private float sx(double wx) {
        return (float) (mx0 + mw / 2.0 + (wx - cx) / bpp);
    }

    private float sy(double wz) {
        return (float) (my0 + mh / 2.0 + (wz - cz) / bpp);
    }

    // ------------------------------------------------------------------ dessin

    @Override
    protected void drawContents(GuiGraphics g, int mx, int my, float pt) {
        hoverAction = null;
        if (view.getBoolean("none")) {
            GuiDraw.center(g, font, Component.translatable("village.pioneers.map.none"), left + panelWidth / 2F, top + panelHeight / 2F - 4, 0.85F,
                  D_DIM, panelWidth - 24);
            return;
        }
        if (!view.contains("dim")) {
            GuiDraw.center(g, font, Component.translatable("village.pioneers.map.loading"), left + panelWidth / 2F, top + panelHeight / 2F - 4, 0.85F,
                  D_DIM, panelWidth - 24);
            return;
        }
        int tw = font.width(title);
        GuiDraw.text(g, font, Component.literal("· " + view.getString("name")), left + 12 + tw, top + 7, 1, GOLD, panelWidth / 2F - tw);
        CompoundTag d = view.getCompound("dash");
        int pop = d.getInt("adults") + d.getInt("children"), days = d.getInt("foodDays");
        Component head = d.getInt("kitchens") > 0 && days >= 0
                         ? Component.translatable("village.pioneers.map.header", pop, d.getInt("beds"), d.getInt("mood"), days)
                         : Component.translatable("village.pioneers.map.header_short", pop, d.getInt("beds"), d.getInt("mood"));
        GuiDraw.right(g, font, head, left + panelWidth - 8, top + 8, 0.7F, D_DIM);
        drawMap(g, mx, my);
        drawBar(g, mx, my, mx0, my0 + mh + 4, mw);
        drawSide(g, mx, my, mx0 + mw + 6, my0, SIDE, panelHeight - 22 - 8);
    }

    private void drawMap(GuiGraphics g, int mx, int my) {
        int x = mx0, y = my0, w = mw, h = mh;
        g.fill(x - 1, y - 1, x + w + 1, y + h + 1, D_LINE);
        g.fill(x, y, x + w, y + h, 0xFF0B1016);
        boolean here = view.getBoolean("here");
        if (!here) {
            GuiDraw.center(g, font, Component.translatable("village.pioneers.map.other_dim"), x + w / 2F, y + h / 2F - 4, 0.8F, D_DIM, w - 16);
            return;
        }
        beginClip(g, x, y, x + w, y + h);
        if (fTerrain) {
            TerrainTiles.draw(g, view.getString("dim"), worldX(x), worldZ(y), bpp, x, y, w, h, 1F);
            g.fill(x, y, x + w, y + h, 0x38000000);
        }
        boolean overMap = mx >= x && mx < x + w && my >= y && my < y + h;
        //chunks du village : voile dore et contour
        for (long c : chunks) {
            int x0 = ChunkPos.getX(c) << 4, z0 = ChunkPos.getZ(c) << 4;
            rect(g, x0, z0, x0 + 16, z0 + 16, 0x14E8C66A);
        }
        for (Edge e : edges) {
            line(g, e.x0(), e.z0(), e.x1(), e.z1(), 0xFF000000 | GOLD);
        }
        List<Component> tip = null;
        Runnable action = null;
        double mwx = worldX(mx), mwz = worldZ(my);
        //parcelles (les plus grandes d'abord) ; la plus petite sous le pointeur gagne
        if (fParcels) {
            for (P p : parcels) {
                int rgb = p.fault() != null ? 0xE04040 : p.type().color;
                boolean hov = overMap && mwx >= p.x0() && mwx < p.x1() && mwz >= p.z0() && mwz < p.z1();
                rect(g, p.x0(), p.z0(), p.x1(), p.z1(), (hov ? 0x70000000 : 0x40000000) | rgb);
                outline(g, p.x0(), p.z0(), p.x1(), p.z1(), 0xFF000000 | rgb);
                if (hov) {
                    tip = parcelTip(p);
                    int id = p.id();
                    action = () -> openParcel(id);
                }
                //nom donne par le joueur seulement (le type est dans l'infobulle)
                if (bpp <= 0.5 && p.named()) {
                    float lx = (sx(p.x0()) + sx(p.x1())) / 2F, ly = sy(p.z0()) + 2;
                    GuiDraw.center(g, font, p.name(), lx, ly, 0.55F, 0xFFFFFFFF, Math.max(20, sx(p.x1()) - sx(p.x0()) - 4));
                }
            }
        }
        //1.1.0 (lot 16) : chantiers en cours (contour orange en tirets, avancement) ; clic : le Chantier
        if (fJobs) {
            for (Site st : sites) {
                dashed(g, st.x0(), st.z0(), st.x1(), st.z1(), 0xFFE8A040);
                if (overMap && mwx >= st.x0() && mwx < st.x1() && mwz >= st.z0() && mwz < st.z1()) {
                    tip = List.of(Component.translatable("village.pioneers.map.site", st.name(), st.pct() + " %"),
                          Component.translatable("village.pioneers.map.click_job").withStyle(net.minecraft.ChatFormatting.GRAY));
                    BlockPos jp = st.jp();
                    action = () -> openJob(jp);
                }
                if (bpp <= 1) {
                    float lx = (sx(st.x0()) + sx(st.x1())) / 2F, ly = sy(st.z1()) - 7;
                    GuiDraw.center(g, font, Component.literal(st.pct() + " %"), lx, ly, 0.55F, 0xFFE8A040, Math.max(16, sx(st.x1()) - sx(st.x0())));
                }
            }
        }
        //repere qui clignote
        if (Util.getMillis() < flashUntil && (Util.getMillis() / 250) % 2 == 0) {
            outline(g, flashX0, flashZ0, flashX1, flashZ1, 0xFFFFFFFF);
            outline(g, flashX0 - bpp, flashZ0 - bpp, flashX1 + bpp, flashZ1 + bpp, 0xFFFFFFFF);
        }
        //hotel de ville
        if (hall != null) {
            float hx = sx(hall.getX() + 0.5), hy = sy(hall.getZ() + 0.5);
            item(g, new ItemStack(Items.BELL), hx - 5, hy - 5, 0.625F);
            if (overMap && Math.abs(mx - hx) <= 5 && Math.abs(my - hy) <= 5) {
                tip = List.of(Component.translatable("village.pioneers.map.hall"));
                action = null;
            }
        }
        //blocs metier
        if (fJobs) {
            for (P p : parcels) {
                if (p.jp() == null || p.job() == null) {
                    continue;
                }
                float bx = sx(p.jp().getX() + 0.5), by = sy(p.jp().getZ() + 0.5);
                int c = stateColor(p.st());
                if (bpp <= 0.5) {
                    item(g, stack("pioneers:" + p.job()), bx - 5, by - 5, 0.625F);
                    g.fill((int) bx + 3, (int) by + 3, (int) bx + 7, (int) by + 7, 0xFF0B1016);
                    g.fill((int) bx + 4, (int) by + 4, (int) bx + 6, (int) by + 6, c);
                } else {
                    g.fill((int) bx - 3, (int) by - 3, (int) bx + 4, (int) by + 4, 0xFF0B1016);
                    g.fill((int) bx - 2, (int) by - 2, (int) bx + 3, (int) by + 3, c);
                }
                if (overMap && Math.abs(mx - bx) <= 5 && Math.abs(my - by) <= 5) {
                    tip = jobTip(p);
                    BlockPos jp = p.jp();
                    action = () -> openJob(jp);
                }
            }
        }
        //habitants charges
        if (fPeople) {
            for (Hb hb : people) {
                float hx = sx(hb.x() + 0.5), hy = sy(hb.z() + 0.5);
                int c = peopleColor(hb.state());
                int r = hb.baby() ? 1 : 2;
                if (hb.b() == 1) {
                    g.fill((int) hx - r - 2, (int) hy - r - 2, (int) hx + r + 3, (int) hy + r + 3, C_BAD);
                }
                g.fill((int) hx - r - 1, (int) hy - r - 1, (int) hx + r + 2, (int) hy + r + 2, 0xFF0B1016);
                g.fill((int) hx - r, (int) hy - r, (int) hx + r + 1, (int) hy + r + 1, c);
                if (overMap && Math.abs(mx - hx) <= 4 && Math.abs(my - hy) <= 4) {
                    tip = peopleTip(hb);
                    //1.1.0 (lot 15) : clic : sa fiche (ordres, nom) ; Maj + clic : son bloc metier
                    BlockPos job = hb.job();
                    java.util.UUID id = hb.id();
                    action = hasShiftDown() && job != null ? () -> openJob(job) : id == null ? null : () -> openHabitant(id);
                }
            }
        }
        //le joueur
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && mc.level != null && mc.level.dimension().location().toString().equals(view.getString("dim"))) {
            float px = sx(mc.player.getX()), py = sy(mc.player.getZ());
            g.fill((int) px - 3, (int) py - 3, (int) px + 4, (int) py + 4, 0xFF0B1016);
            g.fill((int) px - 2, (int) py - 2, (int) px + 3, (int) py + 3, 0xFFFFFFFF);
            if (overMap && Math.abs(mx - px) <= 4 && Math.abs(my - py) <= 4) {
                tip = List.of(Component.translatable("village.pioneers.map.you"));
                action = null;
            }
        }
        endClip(g);
        if (tip != null && !pressed) {
            tooltip(tip);
        }
        hoverAction = action;
    }

    private void rect(GuiGraphics g, double x0, double z0, double x1, double z1, int argb) {
        int a = Math.round(sx(x0)), b = Math.round(sy(z0)), c = Math.round(sx(x1)), d = Math.round(sy(z1));
        if (c > a && d > b) {
            g.fill(a, b, c, d, argb);
        }
    }

    private void outline(GuiGraphics g, double x0, double z0, double x1, double z1, int argb) {
        int a = Math.round(sx(x0)), b = Math.round(sy(z0)), c = Math.round(sx(x1)), d = Math.round(sy(z1));
        if (c - a >= 2 && d - b >= 2) {
            g.renderOutline(a, b, c - a, d - b, argb);
        }
    }

    /** Contour en tirets (chantier en cours). */
    private void dashed(GuiGraphics g, double x0, double z0, double x1, double z1, int argb) {
        int a = Math.round(sx(x0)), b = Math.round(sy(z0)), c = Math.round(sx(x1)), d = Math.round(sy(z1));
        for (int x = a; x < c; x += 4) {
            g.fill(x, b, Math.min(c, x + 2), b + 1, argb);
            g.fill(x, d - 1, Math.min(c, x + 2), d, argb);
        }
        for (int y = b; y < d; y += 4) {
            g.fill(a, y, a + 1, Math.min(d, y + 2), argb);
            g.fill(c - 1, y, c, Math.min(d, y + 2), argb);
        }
    }

    private void line(GuiGraphics g, double x0, double z0, double x1, double z1, int argb) {
        int a = Math.round(sx(x0)), b = Math.round(sy(z0)), c = Math.round(sx(x1)), d = Math.round(sy(z1));
        g.fill(Math.min(a, c), Math.min(b, d), Math.max(a, c) + 1, Math.max(b, d) + 1, argb);
    }

    private static int peopleColor(String state) {
        return switch (state) {
            case "working", "going_to_work" -> 0xFF6FCF7F;
            case "looking_for_work" -> 0xFFE8C04A;
            case "going_home", "sleeping" -> 0xFF8A8FE0;
            case "fleeing", "hiding" -> 0xFFE3735F;
            default -> 0xFFB8CCD8;
        };
    }

    private List<Component> parcelTip(P p) {
        List<Component> l = new ArrayList<>();
        l.add(p.name().copy().withStyle(ChatFormatting.WHITE));
        l.add(Component.translatable("parcel.pioneers.type." + p.type().id()).append(" · ")
              .append(Component.translatable("village.pioneers.map.size", p.x1() - p.x0(), p.z1() - p.z0())).withStyle(ChatFormatting.GRAY));
        if (p.fault() != null) {
            l.add(Component.translatable("parcel.pioneers.fault." + p.fault()).withStyle(ChatFormatting.RED));
        }
        if (!p.crop().isEmpty()) {
            l.add(Component.translatable("village.pioneers.map.crop", p.crop().getHoverName()).withStyle(ChatFormatting.GREEN));
        }
        l.add(Component.translatable("village.pioneers.map.click_parcel").withStyle(ChatFormatting.DARK_GRAY));
        return l;
    }

    private List<Component> jobTip(P p) {
        List<Component> l = new ArrayList<>();
        l.add(Component.translatable("block.pioneers." + p.job()).append(" · ").append(Component.translatable("village.pioneers.map.level_short", p.lvl()))
              .withStyle(ChatFormatting.WHITE));
        l.add(p.phrase().copy().withStyle(p.st() == BAD ? ChatFormatting.RED : p.st() == WARN ? ChatFormatting.GOLD : ChatFormatting.GREEN));
        l.add(Component.translatable("village.pioneers.map.workers", p.w(), p.mw()).withStyle(ChatFormatting.GRAY));
        l.add(Component.translatable("village.pioneers.map.click_job").withStyle(ChatFormatting.DARK_GRAY));
        return l;
    }

    private List<Component> peopleTip(Hb hb) {
        List<Component> l = new ArrayList<>();
        l.add(hb.name().copy().withStyle(ChatFormatting.WHITE));
        l.add(Component.translatable("habitant.pioneers.role." + hb.role()).withStyle(ChatFormatting.GRAY));
        l.add(doing(hb).copy().withStyle(hb.js().isEmpty() ? ChatFormatting.AQUA : ChatFormatting.RED));
        l.add(Component.translatable("village.pioneers.map.mood", hb.mood()).withStyle(hb.mood() >= 6 ? ChatFormatting.GREEN
                                                                                       : hb.mood() >= 3 ? ChatFormatting.YELLOW : ChatFormatting.RED));
        if (!hb.need().isEmpty()) {
            l.add(Component.translatable("village.pioneers.map.need", hb.need().getHoverName()).withStyle(ChatFormatting.GOLD));
        }
        l.add(Component.translatable(hb.job() != null ? "village.pioneers.map.click_habitant_job" : "village.pioneers.map.click_habitant_card")
              .withStyle(ChatFormatting.DARK_GRAY));
        return l;
    }

    private static Component doing(Hb hb) {
        return hb.js().isEmpty() ? Component.translatable("habitant.pioneers.state." + hb.state()) : Component.translatable("job.pioneers.status." + hb.js());
    }

    private void drawBar(GuiGraphics g, int mx, int my, int x, int y, int w) {
        //quatre filtres a gauche, Cadrer et le zoom a droite (70 px)
        int cw = Math.min(52, (w - 72) / 4 - 2);
        chip(g, mx, my, x, y, cw, 12, Component.translatable("village.pioneers.map.filter.terrain"), fTerrain, 0x2E9E78, () -> fTerrain = !fTerrain);
        chip(g, mx, my, x + cw + 2, y, cw, 12, Component.translatable("village.pioneers.map.filter.parcels"), fParcels, 0x2E9E78,
              () -> fParcels = !fParcels);
        chip(g, mx, my, x + 2 * (cw + 2), y, cw, 12, Component.translatable("village.pioneers.map.filter.jobs"), fJobs, 0x2E9E78, () -> fJobs = !fJobs);
        chip(g, mx, my, x + 3 * (cw + 2), y, cw, 12, Component.translatable("village.pioneers.map.filter.people"), fPeople, 0x2E9E78,
              () -> fPeople = !fPeople);
        int bx = x + w - 12;
        button(g, mx, my, bx, y, 12, 12, Component.literal("+"), bpp > ZOOMS[0] + 1e-6, () -> zoom(-1, mx0 + mw / 2.0, my0 + mh / 2.0));
        button(g, mx, my, bx - 13, y, 12, 12, Component.literal("-"), bpp < ZOOMS[ZOOMS.length - 1] - 1e-6,
              () -> zoom(1, mx0 + mw / 2.0, my0 + mh / 2.0));
        button(g, mx, my, bx - 13 - 40, y, 39, 12, Component.translatable("village.pioneers.map.fit"), true, this::fit);
    }

    // ------------------------------------------------------------------ panneau de droite

    private void drawSide(GuiGraphics g, int mx, int my, int x, int y, int w, int h) {
        int tw = (w - 6) / 4;
        for (int i = 0; i < SIDES.length; i++) {
            String s = SIDES[i];
            Component label = i == 0 ? Component.translatable("village.pioneers.map.side.problems", problems.size())
                                     : Component.translatable("village.pioneers.map.side." + s);
            int color = i == 0 && problems.stream().anyMatch(p -> p.sev() == BAD) ? 0xB04A3A : 0x2E6E8E;
            chip(g, mx, my, x + i * (tw + 2), y, tw, 13, label, side.equals(s), color, () -> {
                side = s;
                scroll = 0;
                sideChosen = true;
            });
        }
        y += 17;
        h -= 17;
        g.fill(x, y, x + w, y + h, 0xFF10161C);
        g.renderOutline(x, y, w, h, D_LINE);
        scroll = Mth.clamp(scroll, 0, Math.max(0, contentH - h + 6));
        beginClip(g, x + 1, y + 1, x + w - 1, y + h - 1);
        int top0 = y + 4 - scroll;
        int end = switch (side) {
            case "dash" -> dash(g, mx, my, x + 5, top0, w - 10);
            case "people" -> peopleList(g, mx, my, x + 5, top0, w - 10);
            case "stats" -> stats(g, mx, my, x + 5, top0, w - 10);
            default -> problemList(g, mx, my, x + 5, top0, w - 10);
        };
        contentH = end - top0;
        endClip(g);
        if (contentH > h - 6) {
            int bar = Math.max(10, h * h / Math.max(1, contentH));
            int by = y + (int) ((h - bar) * (scroll / (float) Math.max(1, contentH - h + 6)));
            g.fill(x + w - 3, by, x + w - 1, by + bar, 0xFF4A5A68);
        }
    }

    private int problemList(GuiGraphics g, int mx, int my, int x, int y, int w) {
        y = section(g, x, y, w, Component.translatable("village.pioneers.map.blocking"));
        if (problems.isEmpty()) {
            y += wrapped(g, Component.translatable("village.pioneers.map.all_good"), x, y, 0.7F, C_OK, w, 3) + 4;
            return y;
        }
        for (Pb p : problems) {
            int y0 = y;
            boolean openable = "parcel".equals(p.what()) || "job".equals(p.what()) && p.pos() != null;
            int tw = openable ? w - 38 : w;
            int th = wrappedHeight(p.text(), 0.66F, tw - 10, 4);
            boolean hov = over(mx, my, x - 2, y0 - 2, w + 4, th + 4);
            if (hov) {
                g.fill(x - 2, y0 - 2, x + w + 2, y0 + th + 2, 0xFF1C2630);
            }
            GuiDraw.text(g, font, Component.literal(mark(p.sev())), x, y0, 0.8F, stateColor(p.sev()), 8);
            wrapped(g, p.text(), x + 10, y0, 0.66F, D_TEXT, tw - 10, 4);
            click(x - 2, y0 - 2, tw + 2, th + 4, () -> focus(p));
            if (openable) {
                button(g, mx, my, x + w - 34, y0 - 1, 34, 11, Component.translatable("village.pioneers.map.open"), true, () -> {
                    if ("parcel".equals(p.what())) {
                        openParcel(p.id());
                    } else {
                        openJob(p.pos());
                    }
                });
            }
            y += Math.max(10, th) + 6;
        }
        return y;
    }

    /** Centre la carte sur l'objet d'une alerte et le fait clignoter. */
    private void focus(Pb p) {
        if ("parcel".equals(p.what())) {
            for (P q : parcels) {
                if (q.id() == p.id()) {
                    focus(q.x0(), q.z0(), q.x1(), q.z1());
                    return;
                }
            }
        } else if (p.pos() != null) {
            focus(p.pos().getX(), p.pos().getZ(), p.pos().getX() + 1, p.pos().getZ() + 1);
        }
    }

    private void focus(int x0, int z0, int x1, int z1) {
        cx = (x0 + x1) / 2.0;
        cz = (z0 + z1) / 2.0;
        flashX0 = x0;
        flashZ0 = z0;
        flashX1 = x1;
        flashZ1 = z1;
        flashUntil = Util.getMillis() + 2500;
    }

    private int dash(GuiGraphics g, int mx, int my, int x, int y, int w) {
        CompoundTag d = view.getCompound("dash");
        int pop = d.getInt("adults") + d.getInt("children"), beds = d.getInt("beds"), mood = d.getInt("mood"), days = d.getInt("foodDays");
        int tw = (w - 4) / 2;
        tile(g, x, y, tw, Component.translatable("village.pioneers.dash.habitants"), Component.literal(String.valueOf(pop)),
              d.getInt("children") > 0 ? Component.translatable("village.pioneers.dash.children", d.getInt("children")) : null, OK);
        tile(g, x + tw + 4, y, tw, Component.translatable("village.pioneers.dash.beds"), Component.literal(String.valueOf(beds)),
              pop > beds ? Component.translatable("village.pioneers.dash.beds_missing", pop - beds) : null, pop > beds ? WARN : OK);
        y += 34;
        tile(g, x, y, tw, Component.translatable("village.pioneers.dash.mood"), Component.literal(mood + "/10"), null,
              mood >= 6 ? OK : mood >= 3 ? WARN : BAD);
        boolean kitchen = d.getInt("kitchens") > 0;
        tile(g, x + tw + 4, y, tw, Component.translatable("village.pioneers.dash.food"), Component.literal(kitchen ? String.valueOf(d.getInt("food")) : "-"),
              !kitchen ? Component.translatable("village.pioneers.dash.no_kitchen")
                       : days < 0 ? null : Component.translatable("village.pioneers.dash.food_days", days),
              !kitchen || days < 0 ? INFO : days >= 2 ? OK : days >= 1 ? WARN : BAD);
        y += 36;
        int unemployed = d.getInt("unemployed"), homeless = d.getInt("homeless");
        y = check(g, x, y, w, unemployed > 0 ? WARN : OK, Component.translatable("village.pioneers.dash.unemployed", unemployed), null, mx, my);
        y = check(g, x, y, w, homeless > 0 ? WARN : OK, Component.translatable("village.pioneers.dash.homeless", homeless), null, mx, my);
        y = section(g, x, y + 2, w, Component.translatable("village.pioneers.dash.today"));
        var today = view.getList("today", Tag.TAG_COMPOUND);
        if (today.isEmpty()) {
            return y + wrapped(g, Component.translatable("village.pioneers.dash.nothing"), x, y, 0.66F, D_DIM, w, 3) + 4;
        }
        int per = Math.max(1, w / 26);
        for (int i = 0; i < today.size(); i++) {
            CompoundTag c = today.getCompound(i);
            int ix = x + (i % per) * 26, iy = y + (i / per) * 24;
            ItemStack s = stack(c.getString("item"));
            item(g, s, ix + 4, iy, 1F);
            GuiDraw.center(g, font, Component.literal(compact(c.getInt("n"))), ix + 12, iy + 16, 0.6F, D_TEXT, 26);
            if (over(mx, my, ix + 4, iy, 16, 16)) {
                tooltip(List.of(s.getHoverName(), Component.literal("× " + c.getInt("n")).withStyle(ChatFormatting.GRAY)));
            }
        }
        return y + (today.size() + per - 1) / per * 24 + 4;
    }

    /** Case du tableau de bord : titre, grand nombre, sous-titre ; bord de la couleur de l'etat. */
    private void tile(GuiGraphics g, int x, int y, int w, Component title, Component value, @Nullable Component sub, int state) {
        int c = stateColor(state);
        g.fill(x, y, x + w, y + 30, 0xFF172029);
        g.fill(x, y, x + 2, y + 30, c);
        GuiDraw.text(g, font, title, x + 6, y + 3, 0.62F, D_DIM, w - 8);
        GuiDraw.text(g, font, value, x + 6, y + 11, 1.1F, 0xFFFFFFFF, w - 8);
        if (sub != null) {
            GuiDraw.text(g, font, sub, x + 6, y + 22, 0.58F, c, w - 8);
        }
    }

    private int peopleList(GuiGraphics g, int mx, int my, int x, int y, int w) {
        if (people.isEmpty()) {
            return y + wrapped(g, Component.translatable("village.pioneers.people.empty"), x, y, 0.66F, D_DIM, w, 4) + 4;
        }
        for (Hb hb : people) {
            boolean hov = over(mx, my, x - 2, y - 1, w + 4, 21);
            if (hov) {
                g.fill(x - 2, y - 1, x + w + 2, y + 20, 0xFF1C2630);
            }
            g.fill(x, y + 3, x + 4, y + 7, peopleColor(hb.state()));
            GuiDraw.text(g, font, hb.name(), x + 7, y + 1, 0.72F, D_TEXT, w * 0.55F);
            GuiDraw.text(g, font, Component.translatable("habitant.pioneers.role." + hb.role()), x + 9 + w * 0.55F, y + 1, 0.62F, D_DIM, w * 0.35F);
            GuiDraw.text(g, font, doing(hb), x + 7, y + 10, 0.6F, hb.js().isEmpty() ? D_DIM : C_BAD, w - 30);
            GuiDraw.right(g, font, Component.literal(hb.mood() + "/10"), x + w, y + 10, 0.6F, stateColor(hb.mood() >= 6 ? OK : hb.mood() >= 3 ? WARN : BAD));
            if (!hb.need().isEmpty()) {
                item(g, hb.need(), x + w - 10, y, 0.5F);
            }
            Hb h = hb;
            click(x - 2, y - 1, w + 4, 21, () -> focus(h.x(), h.z(), h.x() + 1, h.z() + 1));
            if (hov) {
                tooltip(peopleTip(hb));
            }
            y += 22;
        }
        return y;
    }

    private int stats(GuiGraphics g, int mx, int my, int x, int y, int w) {
        if (blocks.isEmpty()) {
            return y + wrapped(g, Component.translatable("village.pioneers.stats.empty"), x, y, 0.66F, D_DIM, w, 4) + 4;
        }
        for (Blk b : blocks) {
            int[] days = b.days();
            boolean hov = over(mx, my, x - 2, y - 1, w + 4, 27);
            if (hov) {
                g.fill(x - 2, y - 1, x + w + 2, y + 26, 0xFF1C2630);
            }
            item(g, stack("pioneers:" + b.kind()), x, y, 0.75F);
            GuiDraw.text(g, font, Component.translatable("block.pioneers." + b.kind()), x + 15, y + 1, 0.68F, D_TEXT, w * 0.6F);
            GuiDraw.text(g, font, Component.translatable("village.pioneers.stats.today", days.length > 0 ? days[0] : 0), x + 15, y + 8, 0.58F, D_DIM,
                  w * 0.5F);
            if (!b.top().isEmpty()) {
                item(g, b.top(), x + w * 0.5F - 2, y + 4, 0.5F);
            }
            //barres : du plus ancien (gauche) a aujourd'hui (droite)
            int n = days.length, max = 1;
            for (int v : days) {
                max = Math.max(max, v);
            }
            int bw = 5, gx = x + w - n * (bw + 1);
            for (int i = 0; i < n; i++) {
                int v = days[n - 1 - i], bh = Math.max(v > 0 ? 1 : 0, Math.round(16F * v / max));
                int c = i == n - 1 ? ACCENT : 0xFF5F8FA8;
                g.fill(gx + i * (bw + 1), y + 18 - bh, gx + i * (bw + 1) + bw, y + 18, c);
                g.fill(gx + i * (bw + 1), y + 18, gx + i * (bw + 1) + bw, y + 19, D_LINE);
            }
            GuiDraw.text(g, font, Component.translatable("village.pioneers.stats.days", total(days)), x + 15, y + 15, 0.58F, D_DIM, w * 0.5F);
            BlockPos pos = b.pos();
            click(x - 2, y - 1, w + 4, 27, () -> focus(pos.getX(), pos.getZ(), pos.getX() + 1, pos.getZ() + 1));
            if (hov) {
                tooltip(List.of(Component.translatable("block.pioneers." + b.kind()),
                      Component.translatable("village.pioneers.stats.days", total(days)).withStyle(ChatFormatting.GRAY),
                      Component.translatable("village.pioneers.stats.click").withStyle(ChatFormatting.DARK_GRAY)));
            }
            y += 28;
        }
        return y;
    }

    // ------------------------------------------------------------------ actions

    private void openParcel(int id) {
        CompoundTag t = new CompoundTag();
        t.putInt("id", id);
        returnTo(this);
        RpNet.toServer(RpActions.PARCEL_OPEN, t);
    }

    private void openJob(@Nullable BlockPos pos) {
        if (pos == null) {
            return;
        }
        CompoundTag t = new CompoundTag();
        t.put("pos", NbtUtils.writeBlockPos(pos));
        returnTo(this);
        RpNet.toServer(RpActions.JOB_OPEN, t);
    }

    /** 1.1.0 (lot 15) : fiche de l'habitant, envoyee par le serveur (charge, droit de gerer le village). */
    private void openHabitant(java.util.UUID id) {
        CompoundTag t = new CompoundTag();
        t.putUUID("id", id);
        RpNet.toServer(RpActions.VILLAGER_REMOTE, t);
    }

    private boolean overMap(double x, double y) {
        return x >= mx0 && x < mx0 + mw && y >= my0 && y < my0 + mh;
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (super.mouseClicked(x, y, button)) {
            return true;
        }
        if (button == 0 && overMap(x, y) && view.getBoolean("here")) {
            pressed = true;
            moved = false;
            pressX = lastX = x;
            pressY = lastY = y;
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        if (pressed) {
            if (Math.abs(x - pressX) + Math.abs(y - pressY) > 3) {
                moved = true;
            }
            if (moved) {
                cx -= (x - lastX) * bpp;
                cz -= (y - lastY) * bpp;
            }
            lastX = x;
            lastY = y;
            return true;
        }
        return super.mouseDragged(x, y, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        if (pressed) {
            pressed = false;
            if (!moved && hoverAction != null) {
                Minecraft.getInstance().getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
                      net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK, 1.0F));
                hoverAction.run();
            }
            return true;
        }
        return super.mouseReleased(x, y, button);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double delta) {
        if (overMap(x, y)) {
            zoom(delta > 0 ? -1 : 1, x, y);
            return true;
        }
        if (x >= mx0 + mw + 6) {
            scroll -= (int) Math.signum(delta) * 14;
            return true;
        }
        return super.mouseScrolled(x, y, delta);
    }
}
