package fr.pioneers.society.village.client;

import fr.pioneers.society.rp.client.NotebookScreen;
import fr.pioneers.society.rp.client.ParchmentScreen;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * 1.1.0 (lot 11) : onglet VILLAGE du Carnet (specification phase 2, Plan du village) : le tableau de bord du village du joueur ou il soit
 * (cases Habitants, Lits, Humeur, Repas, Alertes ; ce qui bloque ; blocs metier et leur etat ; production du jour) et le bouton du plan du
 * village. Vue complete demandee a l'ouverture puis toutes les 5 s ({@link VillageMapData#full}).
 */
final class VillageTab implements NotebookScreen.Tab {

    static final String ID = "village";
    private static final int X = 12, Y = 26, W = ParchmentScreen.PAGE_W - 24, TILE_H = 26;

    @Override
    public String id() {
        return ID;
    }

    @Override
    public void opened(NotebookScreen s) {
        VillageMapData.full();
    }

    @Override
    public void draw(NotebookScreen s, GuiGraphics g, int mx, int my, float pt) {
        VillageMapData.full();
        CompoundTag v = VillageMapData.view();
        if (v == null || !v.contains("dash")) {
            Component msg = Component.translatable(VillageMapData.none() ? "village.pioneers.notebook.none" : "village.pioneers.map.loading");
            s.wrap(g, msg, X, Y + 10, W, ParchmentScreen.DIM, 1F, 6);
            return;
        }
        s.fit(g, Component.literal(v.getString("name")), X, Y, W - 130, ParchmentScreen.INK, 1.2F);
        s.button(g, mx, my, X + W - 124, Y - 2, 124, 15, Component.translatable("village.pioneers.notebook.plan"), true, () -> {
            VillageMapScreen m = new VillageMapScreen(v.hasUUID("founder") ? v.getUUID("founder") : null);
            m.back = Minecraft.getInstance().screen;
            Minecraft.getInstance().setScreen(m);
        });
        CompoundTag d = v.getCompound("dash");
        int pop = d.getInt("adults") + d.getInt("children"), beds = d.getInt("beds"), mood = d.getInt("mood"), days = d.getInt("foodDays");
        ListTag ps = v.getList("problems", Tag.TAG_COMPOUND);
        int ty = Y + 17, tw = (W - 4 * 4) / 5;
        tile(s, g, mx, my, X, ty, tw, String.valueOf(pop), Component.translatable("village.pioneers.dash.habitants"),
              d.getInt("children") > 0 ? Component.translatable("village.pioneers.dash.children", d.getInt("children")) : null, ParchmentScreen.INK);
        tile(s, g, mx, my, X + (tw + 4), ty, tw, String.valueOf(beds), Component.translatable("village.pioneers.dash.beds"),
              pop > beds ? Component.translatable("village.pioneers.dash.beds_missing", pop - beds) : null, pop > beds ? ParchmentScreen.MINUS : ParchmentScreen.INK);
        tile(s, g, mx, my, X + 2 * (tw + 4), ty, tw, mood + "/10", Component.translatable("village.pioneers.dash.mood"), null,
              mood >= 6 ? ParchmentScreen.PLUS : mood >= 3 ? ParchmentScreen.GOLD : ParchmentScreen.MINUS);
        boolean kitchen = d.getInt("kitchens") > 0;
        tile(s, g, mx, my, X + 3 * (tw + 4), ty, tw, kitchen ? String.valueOf(d.getInt("food")) : "-", Component.translatable("village.pioneers.dash.food"),
              !kitchen ? Component.translatable("village.pioneers.dash.no_kitchen")
                       : days < 0 ? null : Component.translatable("village.pioneers.dash.food_days", days),
              !kitchen || days < 0 ? ParchmentScreen.INK : days >= 2 ? ParchmentScreen.PLUS : days >= 1 ? ParchmentScreen.GOLD : ParchmentScreen.MINUS);
        tile(s, g, mx, my, X + 4 * (tw + 4), ty, tw, String.valueOf(ps.size()), Component.translatable("village.pioneers.notebook.alerts"), null,
              ps.isEmpty() ? ParchmentScreen.PLUS : ParchmentScreen.MINUS);
        int top = ty + TILE_H + 8, colW = (W - 10) / 2;
        // colonne de gauche : ce qui bloque
        int y = top;
        s.fit(g, Component.translatable("village.pioneers.map.blocking"), X, y, colW, ParchmentScreen.INK, 1F);
        s.separator(g, X, y + 10, colW);
        y += 14;
        if (ps.isEmpty()) {
            s.wrap(g, Component.translatable("village.pioneers.map.all_good"), X, y, colW, ParchmentScreen.PLUS, 0.85F, 3);
        }
        int bottom = ParchmentScreen.PAGE_H - 10;
        for (int i = 0; i < ps.size() && y < bottom - 10; i++) {
            CompoundTag p = ps.getCompound(i);
            int sev = p.getByte("sev");
            int c = sev == 2 ? ParchmentScreen.MINUS : sev == 1 ? ParchmentScreen.GOLD : ParchmentScreen.DIM;
            s.fit(g, Component.literal(sev == 2 ? "✗" : sev == 1 ? "!" : "•"), X, y, 8, c);
            Component text = Component.Serializer.fromJson(p.getString("text"));
            int lines = Math.min(3, (bottom - y) / ParchmentScreen.lineStep(0.8F));
            y += Math.max(9, s.wrap(g, text == null ? Component.empty() : text, X + 9, y, colW - 9, ParchmentScreen.TEXT, 0.8F, Math.max(1, lines))) + 3;
        }
        // colonne de droite : blocs metier, puis production du jour
        int x = X + colW + 10;
        y = top;
        s.fit(g, Component.translatable("village.pioneers.notebook.jobs"), x, y, colW, ParchmentScreen.INK, 1F);
        s.separator(g, x, y + 10, colW);
        y += 14;
        ListTag parcels = v.getList("parcels", Tag.TAG_COMPOUND);
        int shown = 0;
        for (int i = 0; i < parcels.size() && shown < 6; i++) {
            CompoundTag p = parcels.getCompound(i);
            if (!p.contains("job")) {
                continue;
            }
            shown++;
            int st = p.getByte("st");
            int c = st == 2 ? ParchmentScreen.MINUS : st == 1 ? ParchmentScreen.GOLD : st == 0 ? ParchmentScreen.PLUS : ParchmentScreen.DIM;
            g.fill(x, y + 2, x + 5, y + 7, c);
            Component name = Component.translatable("block.pioneers." + p.getString("job"));
            int lw = s.fitRight(g, Component.translatable("village.pioneers.map.level_short", p.getInt("lvl")), x + colW, y, 40, ParchmentScreen.DIM, 0.8F);
            s.fit(g, name, x + 9, y, colW - 9 - lw - 4, ParchmentScreen.TEXT, 0.85F);
            Component ph = p.contains("ph") ? Component.Serializer.fromJson(p.getString("ph")) : null;
            BlockPos jp = p.contains("jp") ? NbtUtils.readBlockPos(p.getCompound("jp")) : BlockPos.ZERO;
            s.tooltip(mx, my, x, y, colW, 10, List.of(name, ph == null ? Component.empty() : ph,
                  Component.translatable("village.pioneers.map.workers", p.getInt("w"), p.getInt("mw")),
                  Component.literal(jp.getX() + ", " + jp.getY() + ", " + jp.getZ())));
            y += 11;
        }
        if (shown == 0) {
            y += s.wrap(g, Component.translatable("village.pioneers.notebook.no_jobs"), x, y, colW, ParchmentScreen.DIM, 0.8F, 3) + 2;
        }
        y += 4;
        s.fit(g, Component.translatable("village.pioneers.dash.today"), x, y, colW, ParchmentScreen.INK, 1F);
        s.separator(g, x, y + 10, colW);
        y += 14;
        ListTag today = v.getList("today", Tag.TAG_COMPOUND);
        if (today.isEmpty()) {
            s.wrap(g, Component.translatable("village.pioneers.dash.nothing"), x, y, colW, ParchmentScreen.DIM, 0.8F, 3);
            return;
        }
        int per = Math.max(1, colW / 22);
        for (int i = 0; i < today.size() && y + (i / per) * 22 < bottom - 16; i++) {
            CompoundTag c = today.getCompound(i);
            Item it = BuiltInRegistries.ITEM.get(ResourceLocation.tryParse(c.getString("item")));
            if (it == Items.AIR) {
                continue;
            }
            int ix = x + (i % per) * 22, iy = y + (i / per) * 22;
            ItemStack st = new ItemStack(it);
            g.renderItem(st, ix, iy);
            s.fitRight(g, Component.literal(String.valueOf(c.getInt("n"))), ix + 19, iy + 12, 20, ParchmentScreen.INK, 0.7F);
            s.tooltip(mx, my, ix, iy, 16, 16, List.of(st.getHoverName(), Component.literal("× " + c.getInt("n"))));
        }
    }

    private static void tile(NotebookScreen s, GuiGraphics g, int mx, int my, int x, int y, int w, String value, Component label,
          @javax.annotation.Nullable Component sub, int color) {
        g.fill(x, y, x + w, y + TILE_H, 0x10243660);
        s.frame(g, x, y, w, TILE_H, ParchmentScreen.FAINT);
        g.fill(x, y, x + 2, y + TILE_H, color);
        s.fit(g, Component.literal(value), x + 6, y + 3, w - 8, color, 1.1F);
        s.fit(g, label, x + 6, y + 15, w - 8, ParchmentScreen.DIM, 0.75F);
        if (sub != null) {
            s.tooltip(mx, my, x, y, w, TILE_H, label, sub);
        }
    }
}
