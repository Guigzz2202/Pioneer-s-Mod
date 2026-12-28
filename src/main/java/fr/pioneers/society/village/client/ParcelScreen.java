package fr.pioneers.society.village.client;

import fr.pioneers.client.gui.GuiDraw;
import fr.pioneers.core.profile.RpActions;
import fr.pioneers.core.profile.RpNet;
import fr.pioneers.society.village.parcel.ParcelService;
import fr.pioneers.society.village.parcel.ParcelType;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.CropBlock;
import org.jetbrains.annotations.NotNull;

/**
 * 1.1.0 (lot 10) : ECRAN D'UNE PARCELLE (specification phase 2, Parcelles). En-tete : nom (a renommer), type, taille et hauteurs, etat en
 * une phrase, batiment de rattachement (a changer). Vue de dessus case par case (cultures et maturite, arbres, betes, lits...) et reglages
 * du type : Champ = la culture a semer (toute graine vanilla ou du mod), rangees alternees, engrais, jachere ; Maison = lits et habitants ;
 * batiment = son bloc metier. En bas : Montrer, Redimensionner (Cordeau en main), Supprimer (a confirmer).
 */
public class ParcelScreen extends VillageScreen {

    private static final int W = 344, H = 232;
    private CompoundTag view;
    private final int id;
    private EditBox name;
    private boolean picker, confirmDelete;
    private int pickerSlot;
    @Nullable
    private static List<Item> seeds, saplings;
    /** 1.1.0 (lot 12) : le choix ouvert : culture du Champ, ou pousse du reboisement du Bosquet. */
    private boolean pickSapling;

    public ParcelScreen(CompoundTag view) {
        super(titleOf(view), W, H);
        this.view = view;
        this.id = view.getInt("id");
    }

    private static Component titleOf(CompoundTag v) {
        return Component.translatable("parcel.pioneers.ui.title", Component.translatable("parcel.pioneers.type." + v.getString("type")));
    }

    static void receive(CompoundTag t) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof ParcelScreen s && s.id == t.getInt("id")) {
            s.view = t;
        } else if (t.getBoolean("open")) {
            ParcelScreen s = new ParcelScreen(t);
            s.claimBack();
            mc.setScreen(s);
        }
    }

    /**
     * Graines que le Fermier sait semer (cultures, tiges de melon et de citrouille, canne a sucre, bambou, baies : lot 12), triees par nom.
     */
    static List<Item> seeds() {
        if (seeds == null) {
            List<Item> out = new ArrayList<>();
            for (Item it : BuiltInRegistries.ITEM) {
                if (fr.pioneers.society.village.job.FarmActivity.isSeed(it)) {
                    out.add(it);
                }
            }
            out.sort((a, b) -> new ItemStack(a).getHoverName().getString().compareToIgnoreCase(new ItemStack(b).getHoverName().getString()));
            seeds = out;
        }
        return seeds;
    }

    /** 1.1.0 (lot 12) : pousses (tag des pousses), triees par nom. */
    static List<Item> saplings() {
        if (saplings == null) {
            List<Item> out = new ArrayList<>();
            for (Item it : BuiltInRegistries.ITEM) {
                if (it.builtInRegistryHolder().is(net.minecraft.tags.ItemTags.SAPLINGS)) {
                    out.add(it);
                }
            }
            out.sort((a, b) -> new ItemStack(a).getHoverName().getString().compareToIgnoreCase(new ItemStack(b).getHoverName().getString()));
            saplings = out;
        }
        return saplings;
    }

    @Override
    protected void init() {
        super.init();
        name = new EditBox(font, left + 8, top + 19, 130, 12, Component.translatable("parcel.pioneers.ui.name"));
        name.setMaxLength(32);
        name.setValue(view.getString("name"));
        name.setHint(Component.translatable("parcel.pioneers.ui.name_hint").withStyle(ChatFormatting.DARK_GRAY));
        addRenderableWidget(name);
    }

    private void send(String op, CompoundTag t) {
        t.putInt("id", id);
        t.putString("op", op);
        RpNet.toServer(RpActions.PARCEL_EDIT, t);
    }

    private void send(String op) {
        send(op, new CompoundTag());
    }

    private void rename() {
        if (!name.getValue().equals(view.getString("name"))) {
            CompoundTag t = new CompoundTag();
            t.putString("name", name.getValue());
            send("rename", t);
        }
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (name != null && name.isFocused() && (key == 257 || key == 335)) {
            rename();
            name.setFocused(false);
            return true;
        }
        if (key == 256 && picker) {
            picker = false;
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }

    @Override
    public void onClose() {
        rename();
        super.onClose();
    }

    @Override
    protected void refresh() {
        CompoundTag t = new CompoundTag();
        t.putInt("id", id);
        RpNet.toServer(RpActions.PARCEL_OPEN, t);
    }

    @Override
    protected void drawContents(GuiGraphics g, int mx, int my, float pt) {
        ParcelType type = ParcelType.byId(view.getString("type"));
        pill(g, left + 146, top + 18, panelWidth - 154, 15, json(view.getString("phrase")), view.contains("fault") ? BAD : OK);
        int y = top + 38;
        g.fill(left + 8, y + 2, left + 14, y + 8, 0xFF000000 | type.color);
        GuiDraw.text(g, font, Component.translatable("parcel.pioneers.type." + type.id()).append(" · " + view.getInt("w") + " × " + view.getInt("d")),
              left + 18, y + 2, 0.72F, D_TEXT, 120);
        if (type != ParcelType.SHAFT) {
            int up = view.getInt("up"), down = view.getInt("down");
            GuiDraw.text(g, font, Component.translatable("parcel.pioneers.ui.up"), left + 150, y + 2, 0.66F, D_DIM, 40);
            stepper(g, mx, my, left + 186, y, 52, up, 0, view.getInt("maxUp"), 4, v -> {
                CompoundTag t = new CompoundTag();
                t.putInt("up", v);
                send("height", t);
            });
            GuiDraw.text(g, font, Component.translatable("parcel.pioneers.ui.down"), left + 246, y + 2, 0.66F, D_DIM, 40);
            stepper(g, mx, my, left + panelWidth - 60, y, 52, down, 0, view.getInt("maxDown"), 4, v -> {
                CompoundTag t = new CompoundTag();
                t.putInt("down", v);
                send("height", t);
            });
        }
        y += 16;
        //1.1.0 (lot 12) : un Enclos porte son bloc : rien a rattacher
        if (type.work() && !view.contains("jobKind")) {
            y = attach(g, left + 8, y, panelWidth - 16, mx, my);
        }
        int y0 = Math.max(y + 2, top + (type.work() ? 72 : 56)), bottom = top + panelHeight - 24;
        int side = Math.min(150, bottom - y0 - 22);
        gridView(g, left + 8, y0, side, type, mx, my);
        int x = left + 8 + side + 12, w = panelWidth - side - 28;
        settings(g, type, x, y0, w, bottom, mx, my);
        buttons(g, mx, my);
        if (picker) {
            picker(g, mx, my);
        }
    }

    private int attach(GuiGraphics g, int x, int y, int w, int mx, int my) {
        Component cur;
        if (view.contains("attached")) {
            CompoundTag a = view.getCompound("attached");
            cur = Component.translatable("block.pioneers." + a.getString("kind")).append(" " + NbtUtils.readBlockPos(a.getCompound("pos")).toShortString());
        } else {
            cur = Component.translatable("parcel.pioneers.ui.no_building");
        }
        GuiDraw.text(g, font, Component.translatable("parcel.pioneers.ui.attached", cur), x, y + 2, 0.66F, view.contains("attached") ? D_TEXT : C_WARN,
              w - 70);
        ListTag bs = view.getList("buildings", Tag.TAG_COMPOUND);
        int cur0 = view.contains("attached") ? view.getCompound("attached").getInt("id") : -1;
        button(g, mx, my, x + w - 64, y, 64, 12, Component.translatable("parcel.pioneers.ui.change"), true, () -> {
            //cycle : batiments possibles puis « aucun »
            int next = -1;
            for (int i = 0; i < bs.size(); i++) {
                if (bs.getCompound(i).getInt("id") == cur0) {
                    next = i + 1 < bs.size() ? bs.getCompound(i + 1).getInt("id") : -1;
                    break;
                }
                if (i == bs.size() - 1) {
                    next = bs.getCompound(0).getInt("id");
                }
            }
            if (cur0 < 0 && !bs.isEmpty()) {
                next = bs.getCompound(0).getInt("id");
            }
            CompoundTag t = new CompoundTag();
            t.putInt("to", next);
            send("attach", t);
        });
        tooltip(mx, my, x + w - 64, y, 64, 12, Component.translatable("parcel.pioneers.ui.change_tip", bs.size()));
        return y + 15;
    }

    // ------------------------------------------------------------------ vue de dessus

    static int color(int code) {
        if (code >= ParcelService.CROP && code < ParcelService.CROP + 8) {
            int stage = code - ParcelService.CROP;
            return stage >= 7 ? 0xFFE8C04A : 0xFF000000 | lerp(0x4E6B2A, 0x9ED85A, stage / 6F);
        }
        return switch (code) {
            case ParcelService.AIR -> 0xFF101418;
            case ParcelService.FARMLAND -> 0xFF6B4A2E;
            case ParcelService.WATER -> 0xFF3B6FD0;
            case ParcelService.BED -> 0xFFC04848;
            case ParcelService.LOG -> 0xFF8A6438;
            case ParcelService.LEAVES -> 0xFF2F7A3A;
            case ParcelService.SAPLING -> 0xFF7FE08F;
            case ParcelService.FENCE -> 0xFFB08A58;
            case ParcelService.SOIL -> 0xFF54442E;
            case ParcelService.STONE -> 0xFF7D7D85;
            case ParcelService.SAND -> 0xFFD8C890;
            case ParcelService.BUILT -> 0xFFA88050;
            case ParcelService.STORAGE -> 0xFFE0A040;
            case ParcelService.MARKER -> 0xFFFFFFFF;
            case ParcelService.ANIMAL -> 0xFFF4E8D0;
            case ParcelService.OTHER -> 0xFF4A5560;
            default -> 0xFF000000;
        };
    }

    private static int lerp(int a, int b, float t) {
        t = Math.max(0, Math.min(1, t));
        int r = Math.round(((a >> 16) & 255) * (1 - t) + ((b >> 16) & 255) * t);
        int gg = Math.round(((a >> 8) & 255) * (1 - t) + ((b >> 8) & 255) * t);
        int bb = Math.round((a & 255) * (1 - t) + (b & 255) * t);
        return (r << 16) | (gg << 8) | bb;
    }

    private void gridView(GuiGraphics g, int x, int y, int side, ParcelType type, int mx, int my) {
        g.fill(x - 1, y - 1, x + side + 1, y + side + 1, D_LINE);
        g.fill(x, y, x + side, y + side, 0xFF0B1016);
        byte[] grid = view.getByteArray("grid");
        int w = view.getInt("w"), d = view.getInt("d");
        if (grid.length != w * d || w == 0 || d == 0) {
            wrapped(g, Component.translatable("parcel.pioneers.ui.no_grid"), x + 4, y + 4, 0.62F, D_DIM, side - 8, 4);
            return;
        }
        float cell = Math.min(side / (float) w, side / (float) d);
        float ox = x + (side - cell * w) / 2F, oy = y + (side - cell * d) / 2F;
        boolean gap = cell >= 4;
        for (int z = 0; z < d; z++) {
            for (int xx = 0; xx < w; xx++) {
                int c = color(grid[z * w + xx] & 255);
                int x0 = Math.round(ox + xx * cell), y0 = Math.round(oy + z * cell);
                int x1 = Math.round(ox + (xx + 1) * cell) - (gap ? 1 : 0), y1 = Math.round(oy + (z + 1) * cell) - (gap ? 1 : 0);
                g.fill(x0, y0, Math.max(x0 + 1, x1), Math.max(y0 + 1, y1), c);
            }
        }
        if (over(mx, my, x, y, side, side) && cell > 0) {
            int cx = (int) ((mx - ox) / cell), cz = (int) ((my - oy) / cell);
            if (cx >= 0 && cx < w && cz >= 0 && cz < d) {
                int[] box = view.getIntArray("box");
                Component what = Component.translatable("parcel.pioneers.code." + codeName(grid[cz * w + cx] & 255));
                tooltip(List.of(what, Component.literal((box.length > 0 ? box[0] + cx : cx) + ", " + (box.length > 2 ? box[2] + cz : cz))
                      .withStyle(ChatFormatting.DARK_GRAY)));
            }
        }
        legend(g, x, y + side + 4, side, type);
    }

    static String codeName(int code) {
        if (code >= ParcelService.CROP && code < ParcelService.CROP + 8) {
            return code - ParcelService.CROP >= 7 ? "ripe" : "growing";
        }
        return switch (code) {
            case ParcelService.AIR -> "air";
            case ParcelService.FARMLAND -> "farmland";
            case ParcelService.WATER -> "water";
            case ParcelService.BED -> "bed";
            case ParcelService.LOG -> "log";
            case ParcelService.LEAVES -> "leaves";
            case ParcelService.SAPLING -> "sapling";
            case ParcelService.FENCE -> "fence";
            case ParcelService.SOIL -> "soil";
            case ParcelService.STONE -> "stone";
            case ParcelService.SAND -> "sand";
            case ParcelService.BUILT -> "built";
            case ParcelService.STORAGE -> "storage";
            case ParcelService.MARKER -> "marker";
            case ParcelService.ANIMAL -> "animal";
            case ParcelService.UNKNOWN -> "unknown";
            default -> "other";
        };
    }

    private void legend(GuiGraphics g, int x, int y, int w, ParcelType type) {
        int[] codes = switch (type) {
            case FIELD -> new int[]{ParcelService.CROP + 7, ParcelService.CROP + 3, ParcelService.FARMLAND, ParcelService.WATER};
            case GROVE -> new int[]{ParcelService.LOG, ParcelService.LEAVES, ParcelService.SAPLING, ParcelService.SOIL};
            case PEN -> new int[]{ParcelService.ANIMAL, ParcelService.FENCE, ParcelService.SOIL, ParcelService.WATER};
            case HOUSE -> new int[]{ParcelService.BED, ParcelService.BUILT, ParcelService.STORAGE, ParcelService.SOIL};
            case QUARRY, SHAFT -> new int[]{ParcelService.STONE, ParcelService.SOIL, ParcelService.SAND, ParcelService.WATER};
            case FISHERY -> new int[]{ParcelService.WATER, ParcelService.SAND, ParcelService.SOIL, ParcelService.STONE};
            default -> new int[]{ParcelService.STORAGE, ParcelService.MARKER, ParcelService.BUILT, ParcelService.SOIL};
        };
        int cw = w / 2;
        for (int i = 0; i < codes.length; i++) {
            int lx = x + (i % 2) * cw, ly = y + (i / 2) * 9;
            g.fill(lx, ly + 1, lx + 6, ly + 7, color(codes[i]));
            GuiDraw.text(g, font, Component.translatable("parcel.pioneers.code." + codeName(codes[i])), lx + 9, ly + 1, 0.58F, D_DIM, cw - 10);
        }
    }

    // ------------------------------------------------------------------ reglages du type

    private void settings(GuiGraphics g, ParcelType type, int x, int y, int w, int bottom, int mx, int my) {
        CompoundTag s = view.getCompound("settings");
        switch (type) {
            case FIELD -> {
                y = section(g, x, y, w, Component.translatable("parcel.pioneers.ui.crop"));
                ItemStack crop = stack(view.getString("crop"));
                ItemStack produce = view.contains("produce") ? stack(view.getString("produce")) : crop;
                iconChip(g, mx, my, x, y, 22, 22, produce, true, 0x4E6B2A, () -> {
                    picker = true;
                    pickSapling = false;
                    pickerSlot = 0;
                });
                GuiDraw.text(g, font, produce.getHoverName(), x + 27, y + 3, 0.8F, D_TEXT, w - 27);
                GuiDraw.text(g, font, Component.translatable("parcel.pioneers.ui.crop_click"), x + 27, y + 13, 0.58F, D_DIM, w - 27);
                y += 28;
                boolean rows = "rows".equals(s.getString("pattern"));
                int cw = (w - 4) / 2;
                chip(g, mx, my, x, y, cw, 13, Component.translatable("parcel.pioneers.ui.one_crop"), !rows, 0x2E9E78, () -> {
                    CompoundTag t = new CompoundTag();
                    t.putString("value", "one");
                    send("pattern", t);
                });
                chip(g, mx, my, x + cw + 4, y, cw, 13, Component.translatable("parcel.pioneers.ui.rows"), rows, 0x2E9E78, () -> {
                    CompoundTag t = new CompoundTag();
                    t.putString("value", "rows");
                    send("pattern", t);
                });
                y += 17;
                if (rows) {
                    ItemStack c2 = s.contains("crop2") ? stack(s.getString("crop2")) : crop;
                    iconChip(g, mx, my, x, y, 18, 18, c2, true, 0x4E6B2A, () -> {
                        picker = true;
                        pickSapling = false;
                        pickerSlot = 1;
                    });
                    GuiDraw.text(g, font, Component.translatable("parcel.pioneers.ui.crop2", c2.getHoverName()), x + 22, y + 5, 0.66F, D_TEXT, w - 22);
                    y += 22;
                }
                toggle(g, mx, my, x, y, w, Component.translatable("parcel.pioneers.ui.fertilize"), s.getBoolean("fertilize"), () -> flag("fertilize"));
                y += 13;
                toggle(g, mx, my, x, y, w, Component.translatable("parcel.pioneers.ui.fallow"), s.getBoolean("fallow"), () -> flag("fallow"));
                y += 13;
                //1.1.0 (lot 12) : composteur, arrosage
                toggle(g, mx, my, x, y, w, Component.translatable("parcel.pioneers.ui.compost"), s.getBoolean("compost"), () -> flag("compost"));
                tooltip(mx, my, x, y - 2, w, 12, Component.translatable("parcel.pioneers.ui.compost_tip"));
                y += 13;
                toggle(g, mx, my, x, y, w, Component.translatable("parcel.pioneers.ui.irrigate"), !s.getBoolean("dry"), () -> flag("dry"));
                tooltip(mx, my, x, y - 2, w, 12, Component.translatable("parcel.pioneers.ui.irrigate_tip"));
                y += 15;
                wrapped(g, Component.translatable("parcel.pioneers.ui.field_hint"), x, y, 0.58F, D_FAINT, w, 5);
            }
            case HOUSE -> {
                y = section(g, x, y, w, Component.translatable("parcel.pioneers.ui.house", view.getInt("beds")));
                ListTag people = view.getList("people", Tag.TAG_COMPOUND);
                if (people.isEmpty()) {
                    y += wrapped(g, Component.translatable("parcel.pioneers.ui.house_empty"), x, y, 0.64F, D_DIM, w, 3) + 4;
                }
                for (int i = 0; i < people.size() && i < 4; i++) {
                    CompoundTag p = people.getCompound(i);
                    GuiDraw.text(g, font, json(p.getString("name")), x, y, 0.72F, D_TEXT, w - 90);
                    GuiDraw.right(g, font, Component.translatable(p.getBoolean("baby") ? "habitant.pioneers.age.child"
                                                                                       : "habitant.pioneers.role." + p.getString("role")), x + w - 34, y, 0.6F, D_DIM);
                    int mood = p.getInt("mood");
                    GuiDraw.right(g, font, Component.translatable("parcel.pioneers.ui.mood", mood), x + w, y, 0.6F, mood <= 2 ? C_BAD : mood <= 4 ? C_WARN : C_OK);
                    y += 11;
                }
                //1.1.0 (lot 14) : confort : score et ce qui compte (gagne ou a ajouter)
                CompoundTag c = view.getCompound("comfort");
                y = section(g, x, y + 3, w, Component.translatable("parcel.pioneers.ui.comfort", c.getInt("score")));
                String[] items = {"beds", "light", "seat", "table", "storage", "roof", "decor", "space"};
                int[] max = {30, 10, 10, 5, 5, 10, 20, 10};
                int cw = (w - 6) / 2;
                for (int i = 0; i < items.length; i++) {
                    int got = c.getInt(items[i]);
                    int cx = x + (i % 2) * (cw + 6), cy = y + (i / 2) * 11;
                    int col = got >= max[i] ? C_OK : got > 0 ? C_WARN : D_DIM;
                    GuiDraw.text(g, font, Component.literal((got > 0 ? "✓ " : "· ")).append(Component.translatable("parcel.pioneers.comfort." + items[i])),
                          cx, cy, 0.62F, col, cw - 26);
                    GuiDraw.right(g, font, Component.literal(got + "/" + max[i]), cx + cw, cy, 0.58F, col);
                    tooltip(mx, my, cx, cy - 1, cw, 10, Component.translatable("parcel.pioneers.comfort." + items[i] + ".tip"));
                }
                y += 4 * 11 + 2;
                wrapped(g, Component.translatable("parcel.pioneers.ui.comfort_hint"), x, y, 0.56F, D_FAINT, w, 3);
            }
            case BUILDING -> {
                String kind = view.getString("jobKind");
                y = section(g, x, y, w, Component.translatable("block.pioneers." + kind));
                if (view.contains("job")) {
                    primary(g, mx, my, x, y, 110, 14, Component.translatable("parcel.pioneers.ui.open_job"), true, () -> {
                        CompoundTag t = new CompoundTag();
                        t.put("pos", view.getCompound("job"));
                        returnTo(this);
                        RpNet.toServer(RpActions.JOB_OPEN, t);
                    });
                    y += 20;
                }
                wrapped(g, Component.translatable("parcel.pioneers.ui.building_hint"), x, y, 0.6F, D_DIM, w, 6);
            }
            case HALL -> {
                y = section(g, x, y, w, Component.translatable("block.pioneers.town_hall"));
                primary(g, mx, my, x, y, 130, 14, Component.translatable("parcel.pioneers.ui.open_hall"), true, () -> {
                    CompoundTag t = new CompoundTag();
                    t.putString("op", "open");
                    t.putUUID("founder", view.getUUID("village"));
                    RpNet.toServer(RpActions.HALL_EDIT, t);
                });
                y += 20;
                wrapped(g, Component.translatable("parcel.pioneers.ui.hall_hint"), x, y, 0.6F, D_DIM, w, 8);
            }
            case GROVE -> grove(g, s, x, y, w, bottom, mx, my);
            case FISHERY -> {
                y = section(g, x, y, w, Component.translatable("parcel.pioneers.ui.fishery"));
                GuiDraw.text(g, font, Component.translatable("parcel.pioneers.ui.traps", view.getInt("pots"), view.getInt("nets"), view.getInt("caught")),
                      x, y, 0.66F, D_TEXT, w);
                y += 10;
                GuiDraw.text(g, font, Component.translatable("parcel.pioneers.ui.bait", view.getInt("bait")), x, y, 0.62F,
                      view.getInt("pots") > 0 && view.getInt("bait") == 0 ? C_WARN : D_DIM, w);
                y += 13;
                toggle(g, mx, my, x, y, w, Component.translatable("parcel.pioneers.ui.rod"), !s.getBoolean("no_rod"), () -> flag("no_rod"));
                y += 13;
                toggle(g, mx, my, x, y, w, Component.translatable("parcel.pioneers.ui.tend_traps"), !s.getBoolean("no_traps"), () -> flag("no_traps"));
                y += 15;
                wrapped(g, Component.translatable("parcel.pioneers.ui.fishery_hint"), x, y, 0.58F, D_FAINT, w, 6);
            }
            case QUARRY -> {
                y = section(g, x, y, w, Component.translatable("parcel.pioneers.ui.quarry"));
                toggle(g, mx, my, x, y, w, Component.translatable("parcel.pioneers.ui.stairs"), !s.getBoolean("no_stairs"), () -> flag("no_stairs"));
                tooltip(mx, my, x, y - 2, w, 12, Component.translatable("parcel.pioneers.ui.stairs_tip"));
                y += 13;
                toggle(g, mx, my, x, y, w, Component.translatable("parcel.pioneers.ui.light", view.getInt("torches")), !s.getBoolean("no_light"),
                      () -> flag("no_light"));
                tooltip(mx, my, x, y - 2, w, 12, Component.translatable("parcel.pioneers.ui.light_tip"));
                y += 15;
                wrapped(g, Component.translatable("parcel.pioneers.ui.quarry_hint"), x, y, 0.58F, D_FAINT, w, 6);
            }
            case SHAFT -> {
                y = section(g, x, y, w, Component.translatable("parcel.pioneers.ui.shaft"));
                if (view.contains("depth")) {
                    GuiDraw.text(g, font, Component.translatable("job.pioneers.ui.depth_label"), x, y + 2, 0.7F, D_TEXT, w - 76);
                    stepper(g, mx, my, x + w - 70, y, 70, view.getInt("depth"), view.getInt("depthMin"), view.getInt("depthMax"), 8, v -> {
                        CompoundTag t = new CompoundTag();
                        t.putInt("value", v);
                        send("depth", t);
                    });
                    y += 16;
                    GuiDraw.text(g, font, Component.translatable("job.pioneers.ui.dug", view.getInt("dug")), x, y, 0.62F, D_DIM, w);
                    y += 12;
                }
                wrapped(g, Component.translatable("parcel.pioneers.ui.work_hint.shaft"), x, y, 0.6F, D_FAINT, w, 8);
            }
            case PEN -> {
                y = section(g, x, y, w, Component.translatable("block.pioneers.animal_pen"));
                ListTag hs = view.getCompound("pen").getList("herds", Tag.TAG_COMPOUND);
                for (int i = 0; i < hs.size() && y < bottom - 40; i++) {
                    CompoundTag h = hs.getCompound(i);
                    item(g, stack(h.getString("icon")), x, y, 0.62F);
                    GuiDraw.text(g, font, json(h.getString("name")), x + 13, y + 1, 0.7F, D_TEXT, w - 60);
                    GuiDraw.right(g, font, Component.translatable("parcel.pioneers.ui.herd", h.getInt("count"), h.getInt("keep")), x + w, y + 1, 0.62F,
                          h.getInt("count") < h.getInt("keep") ? C_WARN : D_DIM);
                    y += 12;
                }
                if (view.contains("job")) {
                    primary(g, mx, my, x, y + 2, 110, 14, Component.translatable("parcel.pioneers.ui.open_pen"), true, () -> {
                        CompoundTag t = new CompoundTag();
                        t.put("pos", view.getCompound("job"));
                        returnTo(this);
                        RpNet.toServer(RpActions.JOB_OPEN, t);
                    });
                    y += 20;
                }
                wrapped(g, Component.translatable("parcel.pioneers.ui.pen_hint"), x, y + 2, 0.58F, D_FAINT, w, 6);
            }
            case UNTYPED -> {
                y = section(g, x, y, w, Component.translatable("parcel.pioneers.type.untyped"));
                wrapped(g, Component.translatable("parcel.pioneers.ui.untyped_hint"), x, y, 0.64F, D_DIM, w, 8);
            }
            default -> {
                y = section(g, x, y, w, Component.translatable("parcel.pioneers.type." + type.id()));
                wrapped(g, Component.translatable("parcel.pioneers.ui.work_hint." + type.id()), x, y, 0.64F, D_DIM, w, 8);
            }
        }
    }

    /** 1.1.0 (lot 12) : Bosquet : essences a abattre, pousse du reboisement, replanter, reboiser, feuillage aux cisailles. */
    private void grove(GuiGraphics g, CompoundTag s, int x, int y, int w, int bottom, int mx, int my) {
        y = section(g, x, y, w, Component.translatable("parcel.pioneers.ui.fell"));
        ListTag fell = s.getList("fell", Tag.TAG_STRING);
        java.util.Set<String> on = new java.util.HashSet<>();
        for (int i = 0; i < fell.size(); i++) {
            on.add(fell.getString(i));
        }
        java.util.Map<String, Integer> trees = new java.util.HashMap<>();
        for (Tag t : view.getList("trees", Tag.TAG_COMPOUND)) {
            trees.put(((CompoundTag) t).getString("item"), ((CompoundTag) t).getInt("n"));
        }
        List<Item> all = saplings();
        int per = Math.max(1, (w + 2) / 20);
        for (int i = 0; i < all.size() && i < per * 2; i++) {
            Item it = all.get(i);
            String id = BuiltInRegistries.ITEM.getKey(it).toString();
            int cx = x + (i % per) * 20, cy = y + (i / per) * 20;
            boolean sel = on.isEmpty() || on.contains(id);
            iconChip(g, mx, my, cx, cy, 18, 18, new ItemStack(it), sel && !on.isEmpty(), 0x3F9050, () -> {
                CompoundTag t = new CompoundTag();
                t.putString("item", id);
                send("species", t);
            });
            if (!sel) {
                g.fill(cx + 1, cy + 1, cx + 17, cy + 17, 0x90101418);
            }
            int n = trees.getOrDefault(id, 0);
            if (n > 0) {
                GuiDraw.right(g, font, Component.literal(String.valueOf(n)), cx + 18, cy + 11, 0.55F, 0xFFFFFFFF);
            }
            tooltip(mx, my, cx, cy, 18, 18, new ItemStack(it).getHoverName(), Component.translatable("parcel.pioneers.ui.trees", n)
                  .withStyle(ChatFormatting.GRAY), Component.translatable(on.contains(id) ? "parcel.pioneers.ui.fell_on" : "parcel.pioneers.ui.fell_off")
                  .withStyle(ChatFormatting.DARK_GRAY));
        }
        y += Math.min(2, (Math.min(all.size(), per * 2) + per - 1) / per) * 20 + 1;
        GuiDraw.text(g, font, Component.translatable(on.isEmpty() ? "parcel.pioneers.ui.fell_all" : "parcel.pioneers.ui.fell_some", on.size()), x, y,
              0.58F, D_DIM, w);
        y += 10;
        String plant = s.getString("plant");
        ItemStack ps = plant.isEmpty() ? new ItemStack(Items.OAK_SAPLING) : stack(plant);
        iconChip(g, mx, my, x, y, 18, 18, ps, !plant.isEmpty(), 0x3F9050, () -> {
            picker = true;
            pickSapling = true;
        });
        GuiDraw.text(g, font, Component.translatable("parcel.pioneers.ui.plant", plant.isEmpty() ? Component.translatable("parcel.pioneers.ui.any_sapling")
                                                                                              : ps.getHoverName()), x + 22, y + 5, 0.64F, D_TEXT, w - 22);
        y += 22;
        toggle(g, mx, my, x, y, w, Component.translatable("parcel.pioneers.ui.replant"), !s.getBoolean("no_replant"), () -> flag("no_replant"));
        y += 13;
        toggle(g, mx, my, x, y, w, Component.translatable("parcel.pioneers.ui.reforest"), !s.getBoolean("no_reforest"), () -> flag("no_reforest"));
        y += 13;
        toggle(g, mx, my, x, y, w, Component.translatable("parcel.pioneers.ui.leaves"), s.getBoolean("leaves"), () -> flag("leaves"));
        tooltip(mx, my, x, y - 2, w, 12, Component.translatable("parcel.pioneers.ui.leaves_tip"));
    }

    private void flag(String n) {
        CompoundTag t = new CompoundTag();
        t.putString("name", n);
        send("flag", t);
    }

    private void buttons(GuiGraphics g, int mx, int my) {
        int y = top + panelHeight - 20, x = left + 8;
        button(g, mx, my, x, y, 70, 14, Component.translatable("parcel.pioneers.ui.show"), true, () -> send("show"));
        button(g, mx, my, x + 74, y, 100, 14, Component.translatable("parcel.pioneers.ui.resize"), true, () -> {
            send("resize");
            //le Cordeau se tend dans le monde : l'ecran se ferme pour de bon (sans revenir au plan)
            back = null;
            onClose();
        });
        tooltip(mx, my, x + 74, y, 100, 14, Component.translatable("parcel.pioneers.ui.resize_tip"));
        if (confirmDelete) {
            primary(g, mx, my, left + panelWidth - 128, y, 120, 14, Component.translatable("parcel.pioneers.ui.delete_confirm"), true, () -> {
                send("delete");
                onClose();
            });
            if (!over(mx, my, left + panelWidth - 128, y - 6, 120, 26)) {
                confirmDelete = false;
            }
        } else {
            button(g, mx, my, left + panelWidth - 88, y, 80, 14, Component.translatable("parcel.pioneers.ui.delete").withStyle(ChatFormatting.RED), true,
                  () -> confirmDelete = true);
        }
    }

    // ------------------------------------------------------------------ choix de la culture

    private void picker(GuiGraphics g, int mx, int my) {
        int pw = 220, ph = 150, px = left + (panelWidth - pw) / 2, py = top + 40;
        g.pose().pushPose();
        g.pose().translate(0, 0, 300);
        darkPanel(g, px, py, pw, ph);
        //le panneau garde les clics (rien dessous ne repond pendant le choix)
        click(px, py, pw, ph, () -> {
        });
        GuiDraw.text(g, font, Component.translatable(pickSapling ? "parcel.pioneers.ui.pick_sapling"
                                                                 : pickerSlot == 1 ? "parcel.pioneers.ui.pick_crop2" : "parcel.pioneers.ui.pick_crop"),
              px + 6, py + 5, 0.75F, D_TEXT, pw - 50);
        button(g, mx, my, px + pw - 44, py + 3, 40, 12, Component.translatable("parcel.pioneers.ui.close"), true, () -> picker = false);
        if (pickSapling) {
            //1.1.0 (lot 12) : n'importe quelle pousse, puis chaque pousse
            button(g, mx, my, px + 6, py + ph - 16, 110, 12, Component.translatable("parcel.pioneers.ui.any_sapling"), true, () -> {
                CompoundTag t = new CompoundTag();
                t.putString("item", "");
                send("plant", t);
                picker = false;
            });
        }
        List<Item> all = pickSapling ? saplings() : seeds();
        int per = (pw - 12) / 20;
        for (int i = 0; i < all.size(); i++) {
            Item it = all.get(i);
            int cx = px + 6 + (i % per) * 20, cy = py + 20 + (i / per) * 20;
            if (cy > py + ph - (pickSapling ? 38 : 20)) {
                break;
            }
            ItemStack s = new ItemStack(it);
            iconChip(g, mx, my, cx, cy, 18, 18, s, false, 0x4E6B2A, () -> {
                CompoundTag t = new CompoundTag();
                t.putString("item", BuiltInRegistries.ITEM.getKey(it).toString());
                if (pickSapling) {
                    send("plant", t);
                } else {
                    t.putInt("slot", pickerSlot);
                    send("crop", t);
                }
                picker = false;
            });
            tooltip(mx, my, cx, cy, 18, 18, s.getHoverName());
        }
        g.pose().popPose();
    }

    @Override
    public @NotNull Component getTitle() {
        return titleOf(view);
    }
}
