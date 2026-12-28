package fr.pioneers.society.village.client;

import com.mojang.blaze3d.vertex.PoseStack;
import fr.pioneers.Pioneers;
import fr.pioneers.client.gui.GuiDraw;
import fr.pioneers.client.gui.TooltipLayer;
import fr.pioneers.society.rp.client.RpClient;
import fr.pioneers.core.profile.RpActions;
import fr.pioneers.core.profile.RpNet;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.jetbrains.annotations.NotNull;

/**
 * 1.9 (MAJ RP, bloc 3) : fiche du villageois : portrait (l'entite elle-meme), nom, metier, peuple, barre d'affinite et palier, Echanger,
 * Parler, Montrer le Carnet. Tout vient du serveur.
 * <p>
 * 1.9.1 (retours de Guillaume : « les villageois devraient parler dans une interface ») : la fiche reste ouverte quand on clique Parler ; la
 * reponse s'ecrit dans le panneau de dialogue de la fiche (nom du villageois, replique repliee a la vraie largeur de la police, historique de
 * la visite, defilement a la molette). Rien dans le chat, plus de bulle. Echanger et Parler coexistent dans la meme fiche. Un villageois
 * Hostile envers le joueur refuse de parler : court ecran de refus avec son insulte et un seul bouton, Partir.
 * Coordonnees a garder alignees avec la maquette {@code tools/gc/rp/village_ui_preview.py}.
 */
public class VillagerScreen extends Screen {

    static final int W = 300, H = 214, HOSTILE_W = 240, HOSTILE_H = 132;
    static final int DLG_X = 8, DLG_Y = 100, DLG_H = 84, BTN_Y = H - 24, BTN_H = 16;
    static final float TEXT_SCALE = 0.75F;
    static final int LINE = 8, PAD = 4, BAR = 3;
    private static final int GOOD = 0xFF6FCF7F, BAD = 0xFFE3735F, TEXT = 0xFFE8E8E8, DIM = 0xFF8A96A2, ACCENT = 0xFF3FD0A0, WARN = 0xFFE3A23B;
    private int entity, affinity, trust, village;
    private boolean canTrade, canBook, hasVillage, hostile;
    private String profession = "", people = "";
    /** 1.9 (MAJ RP, bloc 4) : icone (peuple modele) et nom d'un peuple de joueurs. */
    private String icon = "";
    @javax.annotation.Nullable
    private Component peopleName;
    private Component name = Component.empty(), refusal = Component.empty();
    private int left, top;
    private VillageClient.Visit visit;
    /** Defilement du dialogue en lignes depuis le bas (0 = la derniere replique visible). */
    private int scroll;
    /** 1.1.0 (lot 1) : volet de l'Habitant (role, age, etat, humeur, besoins, traits, famille), a droite de la fiche. */
    static final int HAB_W = 128, HAB_GAP = 4;
    @javax.annotation.Nullable
    private CompoundTag habitant;
    /** 1.1.0 (lot 15) : ordres et nom d'un habitant d'un village que le joueur gere (rangee sous le dialogue). */
    static final int ORDER_H = 14;
    private static final String[] ORDERS = {"follow", "stay", "", "rename"};
    @javax.annotation.Nullable
    private net.minecraft.client.gui.components.EditBox nameBox;

    public VillagerScreen(CompoundTag t) {
        super(Component.translatable("village.pioneers.screen"));
        read(t);
    }

    public int entity() {
        return entity;
    }

    public void read(CompoundTag t) {
        entity = t.getInt("entity");
        name = Component.Serializer.fromJson(t.getString("name"));
        profession = t.getString("profession");
        people = t.getString("people");
        icon = t.getString("icon");
        peopleName = t.contains("peopleName") ? Component.Serializer.fromJson(t.getString("peopleName")) : null;
        affinity = t.getInt("affinity");
        trust = t.getInt("trust");
        canTrade = t.getBoolean("trade");
        refusal = t.contains("refusal") ? Component.translatable("village.pioneers.refuse.idle".equals(t.getString("refusal")) && t.getCompound("habitant").contains("job")
                                                                 ? "village.pioneers.refuse.village_job" : t.getString("refusal")) : Component.empty();
        canBook = t.getBoolean("book");
        hasVillage = t.contains("village");
        village = t.getInt("village");
        hostile = t.getBoolean("hostile");
        habitant = t.contains("habitant") ? t.getCompound("habitant") : null;
        visit = VillageClient.visit(entity);
        if (t.contains("message")) {
            VillageClient.add(visit, new VillageClient.Line(null, Component.translatable(t.getString("message")), true));
        }
        if (t.contains("reply")) {
            Component reply = Component.Serializer.fromJson(t.getString("reply"));
            if (reply != null && !reply.getString().isEmpty()) {
                VillageClient.add(visit, new VillageClient.Line(name, reply, false));
            }
        }
        scroll = 0;
        if (minecraft != null) {
            init();
        }
    }

    @Override
    protected void init() {
        left = (width - (hostile ? HOSTILE_W : W + (habitant != null ? HAB_GAP + HAB_W : 0))) / 2;
        top = (height - (hostile ? HOSTILE_H : H)) / 2;
        //1.1.0 (lot 15) : champ du nom (cache tant qu'on ne renomme pas)
        clearWidgets();
        nameBox = null;
        if (manages()) {
            nameBox = new net.minecraft.client.gui.components.EditBox(font, left + 8, top + DLG_Y + DLG_H - ORDER_H, W - 16, ORDER_H,
                  Component.translatable("habitant.pioneers.rename"));
            nameBox.setMaxLength(24);
            nameBox.setVisible(false);
            addRenderableWidget(nameBox);
        }
    }

    private boolean employed() {
        return habitant != null && habitant.contains("job");
    }

    private boolean manages() {
        return habitant != null && habitant.getBoolean("manage") && !hostile;
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (nameBox != null && nameBox.isVisible()) {
            if (key == 257 || key == 335) {
                CompoundTag t = new CompoundTag();
                t.putInt("entity", entity);
                t.putString("name", nameBox.getValue());
                RpNet.toServer(RpActions.VILLAGER_RENAME, t);
                nameBox.setVisible(false);
                return true;
            }
            if (key == 256) {
                nameBox.setVisible(false);
                return true;
            }
            return nameBox.keyPressed(key, scan, mods) || super.keyPressed(key, scan, mods);
        }
        return super.keyPressed(key, scan, mods);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private String mood() {
        return affinity <= -20 ? "contempt" : affinity >= 40 ? "esteem" : "neutral";
    }

    @Override
    public void render(@NotNull GuiGraphics g, int mx, int my, float pt) {
        renderBackground(g);
        if (hostile) {
            renderRefusal(g, mx, my);
            super.render(g, mx, my, pt);
            return;
        }
        GuiDraw.panel(g, left, top, W, H);
        //portrait
        GuiDraw.screen(g, left + 8, top + 8, 64, 86);
        Entity e = Minecraft.getInstance().level == null ? null : Minecraft.getInstance().level.getEntity(entity);
        if (e instanceof LivingEntity le) {
            InventoryScreen.renderEntityInInventoryFollowsMouse(g, left + 40, top + 88, 34, left + 40 - mx, top + 40 - my, le);
        }
        g.blit(Pioneers.rl("textures/gui/village/mood_" + mood() + ".png"), left + 54, top + 10, 0, 0, 16, 16, 16, 16);
        //identite
        int x = left + 80, iw = W - 88;
        GuiDraw.text(g, font, name, x, top + 10, 1, TEXT, iw);
        String key = profession.replace("minecraft:", "");
        //lot 20 : un habitant qui a un bloc metier : son vrai metier, pas « Desoeuvre »
        GuiDraw.text(g, font, Component.translatable(employed() ? "habitant.pioneers.role." + habitant.getString("role") : "village.pioneers.profession." + key),
              x, top + 22, 0.8F, DIM, iw);
        //1.9 (MAJ RP, bloc 4) : peuple de joueurs : icone du peuple modele et nom saisi a la secession
        g.blit(Pioneers.rl("textures/gui/village/people_" + (icon.isEmpty() ? people : icon) + ".png"), x, top + 32, 0, 0, 12, 12, 12, 12);
        GuiDraw.text(g, font, peopleName != null ? peopleName : Component.translatable("people.pioneers." + people), x + 15, top + 34, 0.8F, DIM, iw - 15);
        //affinite (-100..+100), palier et signe
        int bx = x, by = top + 50, bw = iw;
        g.fill(bx, by, bx + bw, by + 6, 0xFF14181C);
        int mid = bx + bw / 2;
        int end = mid + (int) Math.round(bw / 2.0 * affinity / 100.0);
        g.fill(Math.min(mid, end), by, Math.max(mid, end), by + 6, affinity >= 0 ? GOOD : BAD);
        g.fill(mid, by - 1, mid + 1, by + 7, TEXT);
        String tierKey = trust >= 1 ? "trust_" + trust : trust == 0 ? "reserved" : trust == -1 ? "scornful" : "hostile";
        if (trust >= 1) {
            g.blit(Pioneers.rl("textures/gui/village/trust_" + trust + ".png"), bx, by + 10, 0, 0, 12, 12, 12, 12);
        }
        GuiDraw.text(g, font, Component.translatable("village.pioneers.tier." + tierKey), bx + (trust >= 1 ? 15 : 0), by + 12, 0.8F, TEXT, bw - 40);
        GuiDraw.right(g, font, Component.literal((affinity > 0 ? "+" : affinity < 0 ? "−" : "") + Math.abs(affinity)), bx + bw, by + 12, 0.8F,
              affinity >= 0 ? GOOD : BAD);
        if (hasVillage) {
            GuiDraw.text(g, font, Component.translatable("village.pioneers.village_affinity", (village > 0 ? "+" : village < 0 ? "−" : "") + Math.abs(village)),
                  bx, by + 24, 0.7F, DIM, bw);
        }
        if (!canTrade && !refusal.getString().isEmpty()) {
            GuiDraw.text(g, font, refusal, bx, by + 34, 0.7F, WARN, bw);
        }
        if (habitant != null) {
            habitantPanel(g, left + W + HAB_GAP, top);
        }
        //panneau de dialogue ; 1.1.0 (lot 15) : rangee des ordres en dessous pour un habitant d'un village que le joueur gere
        boolean orders = manages();
        dialogue(g, left + DLG_X, top + DLG_Y, W - 2 * DLG_X, DLG_H - (orders ? ORDER_H + 3 : 0), visit.lines,
              Component.translatable("village.pioneers.dialogue.empty"));
        if (orders && (nameBox == null || !nameBox.isVisible())) {
            int ow = (W - 16 - 9) / 4, oy = top + DLG_Y + DLG_H - ORDER_H;
            String cur = habitant.getString("order");
            for (int i = 0; i < ORDERS.length; i++) {
                int ox = left + 8 + i * (ow + 3);
                boolean on = i < 3 && ORDERS[i].equals(cur) && (i < 2 || cur.isEmpty());
                boolean hover = inside(mx, my, ox, oy, ow, ORDER_H);
                g.fill(ox, oy, ox + ow, oy + ORDER_H, on ? 0xFF2E9E78 : hover ? 0xFF33424A : 0xFF222A30);
                g.renderOutline(ox, oy, ow, ORDER_H, on ? 0xFF7FE6C0 : 0xFF3C4A57);
                String okey = i == 3 ? "habitant.pioneers.rename" : "habitant.pioneers.order." + (ORDERS[i].isEmpty() ? "none" : ORDERS[i]);
                GuiDraw.center(g, font, Component.translatable(okey), ox + ow / 2F, oy + 3.5F, 0.7F, on ? 0xFFFFFFFF : TEXT, ow - 4);
                if (hover) {
                    TooltipLayer.text(font, Component.translatable(okey + ".tip"), mx, my);
                }
            }
        }
        //actions : Echanger et Parler dans la meme fiche
        int bwid = (W - 16 - 8) / 3;
        button(g, mx, my, left + 8, top + BTN_Y, bwid, Component.translatable("village.pioneers.action.trade"), canTrade);
        button(g, mx, my, left + 12 + bwid, top + BTN_Y, bwid, Component.translatable("village.pioneers.action.talk"), true);
        if (canBook) {
            button(g, mx, my, left + 16 + 2 * bwid, top + BTN_Y, bwid, Component.translatable("village.pioneers.action.book"), true);
        }
        if (!canTrade && inside(mx, my, left + 8, top + BTN_Y, bwid, BTN_H) && !refusal.getString().isEmpty()) {
            TooltipLayer.text(font, refusal, mx, my);
        }
        super.render(g, mx, my, pt);
    }

    private static final String[] NEEDS = {"food", "sleep", "safety", "comfort", "work"};

    /** 1.1.0 (lot 1) : volet de l'Habitant ; lot 10 : son metier, ce qu'il fait, l'objet qui lui manque, son besoin le plus bas et quoi faire. */
    private void habitantPanel(GuiGraphics g, int x0, int y0) {
        CompoundTag h = habitant;
        GuiDraw.panel(g, x0, y0, HAB_W, H);
        int x = x0 + 8, w = HAB_W - 16, y = y0 + 9;
        GuiDraw.text(g, font, Component.translatable("habitant.pioneers.role." + h.getString("role")), x, y, 1, TEXT, w);
        y += 11;
        //1.1.0 (lot 17) : le Representant de son village sauvage (son titre, ou son nom sur la fiche des autres)
        if (h.getBoolean("representative")) {
            GuiDraw.text(g, font, Component.translatable("village.pioneers.rep.title"), x, y, 0.75F, 0xFFE8C060, w);
            y += 10;
        } else if (h.contains("repName")) {
            Component rn = Component.Serializer.fromJson(h.getString("repName"));
            GuiDraw.text(g, font, Component.translatable("village.pioneers.rep.of", rn == null ? Component.literal("?") : rn), x, y, 0.62F, DIM, w);
            y += 9;
        }
        Component age = Component.translatable("habitant.pioneers.age." + h.getString("age"));
        if (h.contains("job")) {
            age = age.copy().append(" · ").append(Component.translatable("block.pioneers." + h.getString("job")));
        }
        GuiDraw.text(g, font, age, x, y, 0.7F, DIM, w);
        y += 10;
        GuiDraw.text(g, font, Component.translatable("habitant.pioneers.now", Component.translatable("habitant.pioneers.state." + h.getString("state"))),
              x, y, 0.75F, ACCENT, w);
        y += 11;
        if (h.contains("jobStatus")) {
            //1.1.0 (lot 9) : pourquoi son activite est arretee ; lot 10 : l'objet qui lui manque
            int tx = x;
            if (h.contains("needItem")) {
                net.minecraft.world.item.Item it = net.minecraft.core.registries.BuiltInRegistries.ITEM.get(
                      net.minecraft.resources.ResourceLocation.tryParse(h.getString("needItem")));
                g.pose().pushPose();
                g.pose().translate(x, y - 1, 0);
                g.pose().scale(0.7F, 0.7F, 1);
                g.renderItem(new net.minecraft.world.item.ItemStack(it), 0, 0);
                g.pose().popPose();
                tx += 14;
            }
            int lines = GuiDraw.wrapped(g, font, Component.translatable("job.pioneers.status." + h.getString("jobStatus")), tx, y, 0.62F, BAD, w - (tx - x), 3, 7);
            y += Math.max(12, lines * 7 + 3);
        }
        int mood = Mth.clamp(h.getInt("mood"), 0, 10);
        GuiDraw.text(g, font, Component.translatable("habitant.pioneers.mood", mood), x, y, 0.75F, TEXT, w);
        //1.1.0 (lot 14) : vitesse du travail selon l'humeur
        if (h.contains("speed")) {
            int sp = h.getInt("speed");
            GuiDraw.right(g, font, Component.translatable("habitant.pioneers.speed", sp + " %"), x + w, y, 0.6F, sp < 100 ? WARN : DIM);
        }
        y += 9;
        bar(g, x, y, w, mood * 10);
        y += 8;
        //1.1.0 (lot 14) : deuil, fete, soirs malheureux (il part au troisieme)
        if (h.getBoolean("mourning")) {
            GuiDraw.text(g, font, Component.translatable("habitant.pioneers.mourning"), x, y, 0.6F, WARN, w);
            y += 8;
        }
        if (h.getBoolean("festival")) {
            GuiDraw.text(g, font, Component.translatable("habitant.pioneers.festival"), x, y, 0.6F, DIM, w);
            y += 8;
        }
        if (h.getInt("lowDays") > 0) {
            int lines = GuiDraw.wrapped(g, font, Component.translatable("habitant.pioneers.unhappy", h.getInt("lowDays"),
                  fr.pioneers.society.habitant.HabitantNeeds.LEAVE_DAYS), x, y, 0.6F, BAD, w, 2, 7);
            y += lines * 7 + 2;
        }
        int[] needs = h.getIntArray("needs");
        for (int i = 0; i < NEEDS.length && i < needs.length; i++) {
            GuiDraw.text(g, font, Component.translatable("habitant.pioneers.need." + NEEDS[i]), x, y, 0.65F, DIM, w / 2F);
            bar(g, x + w / 2, y + 1, w / 2, needs[i]);
            y += 8;
        }
        if (h.contains("lowest")) {
            int lines = GuiDraw.wrapped(g, font, Component.translatable("habitant.pioneers.need_hint." + h.getString("lowest")), x, y + 1, 0.6F, WARN, w, 3, 7);
            y += lines * 7 + 3;
        }
        y += 3;
        GuiDraw.text(g, font, Component.translatable(h.getBoolean("home") ? "habitant.pioneers.home_yes" : "habitant.pioneers.home_no"), x, y, 0.65F,
              h.getBoolean("home") ? DIM : WARN, w);
        y += 9;
        var traits = h.getList("traits", net.minecraft.nbt.Tag.TAG_STRING);
        if (!traits.isEmpty()) {
            Component tr = Component.empty();
            for (int i = 0; i < traits.size(); i++) {
                tr = tr.copy().append(i == 0 ? Component.empty() : Component.literal(", "))
                      .append(Component.translatable("habitant.pioneers.trait." + traits.getString(i)));
            }
            int lines = GuiDraw.wrapped(g, font, Component.translatable("habitant.pioneers.traits_line", tr), x, y, 0.62F, DIM, w, 2, 7);
            y += lines * 7 + 2;
        }
        if (h.contains("spouse")) {
            Component sp = Component.Serializer.fromJson(h.getString("spouse"));
            GuiDraw.text(g, font, Component.translatable("habitant.pioneers.spouse", sp == null ? Component.literal("?") : sp), x, y, 0.65F, DIM, w);
            y += 8;
        }
        GuiDraw.text(g, font, Component.translatable("habitant.pioneers.children", h.getInt("children")), x, y, 0.65F, DIM, w);
        //1.1.0 (lot 17) : le Representant parle au nom du village (Tableau des besoins, recrutement) ; un autre habitant qui suivrait le
        //joueur le renvoie vers lui
        if (h.getBoolean("representative")) {
            int bx = x0 + 8, by = y0 + H - 22;
            g.fill(bx, by, bx + HAB_W - 16, by + 14, 0xFF2C3E46);
            GuiDraw.center(g, font, Component.translatable("village.pioneers.rep.affairs"), bx + (HAB_W - 16) / 2F, by + 3, 0.8F, ACCENT, HAB_W - 20);
        } else if (h.getBoolean("follow")) {
            GuiDraw.wrapped(g, font, Component.translatable("village.pioneers.rep.follow_hint"), x0 + 8, y0 + H - 24, 0.6F, ACCENT, HAB_W - 16, 2, 7);
        } else if (h.contains("jobPos")) {
            //1.1.0 (lot 20) : l'ecran de son bloc metier (cases Outil, taches), sans marcher jusqu'a lui
            int bx = x0 + 8, by = y0 + H - 22;
            g.fill(bx, by, bx + HAB_W - 16, by + 14, 0xFF2C3E46);
            GuiDraw.center(g, font, Component.translatable("habitant.pioneers.open_job"), bx + (HAB_W - 16) / 2F, by + 3, 0.8F, ACCENT, HAB_W - 20);
        }
    }

    /** Jauge de 0 a 100 : vert au-dessus de 60, ambre de 30 a 60, rouge en dessous. */
    private static void bar(GuiGraphics g, int x, int y, int w, int v) {
        v = Mth.clamp(v, 0, 100);
        g.fill(x, y, x + w, y + 5, 0xFF14181C);
        g.fill(x, y, x + Math.round(w * v / 100F), y + 5, v >= 60 ? GOOD : v >= 30 ? WARN : BAD);
    }

    /** Court ecran de refus : nom, metier, l'insulte dans le panneau de dialogue, Partir. */
    private void renderRefusal(GuiGraphics g, int mx, int my) {
        int w = HOSTILE_W, h = HOSTILE_H;
        GuiDraw.panel(g, left, top, w, h);
        g.blit(Pioneers.rl("textures/gui/village/mood_contempt.png"), left + 8, top + 8, 0, 0, 16, 16, 16, 16);
        GuiDraw.text(g, font, name, left + 30, top + 8, 1, TEXT, w - 38);
        String key = profession.replace("minecraft:", "");
        GuiDraw.text(g, font, Component.translatable("village.pioneers.profession." + key), left + 30, top + 19, 0.7F, DIM, w - 38);
        GuiDraw.text(g, font, Component.translatable("village.pioneers.refuse_talk", name), left + 8, top + 32, 0.8F, BAD, w - 16);
        dialogue(g, left + 8, top + 44, w - 16, h - 44 - 28, visit.lines, Component.empty());
        button(g, mx, my, left + (w - 80) / 2, top + h - 22, 80, Component.translatable("village.pioneers.action.leave"), true);
    }

    /** Lignes d'affichage du dialogue, repliees a la largeur reelle de la police (echelle comprise). */
    private List<Row> rows(List<VillageClient.Line> lines, int width) {
        List<Row> out = new ArrayList<>();
        int wrap = (int) Math.floor((width - 2 * PAD - BAR - 2) / TEXT_SCALE);
        for (VillageClient.Line l : lines) {
            if (!out.isEmpty()) {
                out.add(new Row(null, 0, true));
            }
            if (l.narration()) {
                for (FormattedCharSequence s : font.split(l.text().copy().withStyle(ChatFormatting.ITALIC), wrap)) {
                    out.add(new Row(s, DIM, false));
                }
                continue;
            }
            if (l.speaker() != null) {
                for (FormattedCharSequence s : font.split(l.speaker(), wrap)) {
                    out.add(new Row(s, ACCENT, false));
                }
            }
            Component quoted = Component.translatable("village.pioneers.dialogue.quote", l.text());
            for (FormattedCharSequence s : font.split(quoted, wrap)) {
                out.add(new Row(s, TEXT, false));
            }
        }
        return out;
    }

    record Row(@javax.annotation.Nullable FormattedCharSequence text, int color, boolean gap) {
    }

    private int visibleRows(int h) {
        return Math.max(1, (h - 2 * PAD) / LINE);
    }

    private void dialogue(GuiGraphics g, int x, int y, int w, int h, List<VillageClient.Line> lines, Component empty) {
        GuiDraw.screen(g, x, y, w, h);
        List<Row> rows = rows(lines, w);
        if (rows.isEmpty()) {
            GuiDraw.text(g, font, empty, x + PAD, y + PAD, TEXT_SCALE, DIM, w - 2 * PAD);
            return;
        }
        int vis = visibleRows(h);
        int max = Math.max(0, rows.size() - vis);
        scroll = Mth.clamp(scroll, 0, max);
        int first = Math.max(0, rows.size() - vis - scroll);
        g.enableScissor(x + 1, y + 1, x + w - 1, y + h - 1);
        PoseStack pose = g.pose();
        for (int i = 0; i < vis && first + i < rows.size(); i++) {
            Row r = rows.get(first + i);
            if (r.text() == null) {
                continue;
            }
            pose.pushPose();
            pose.translate(x + PAD, y + PAD + i * LINE, 0);
            pose.scale(TEXT_SCALE, TEXT_SCALE, 1);
            g.drawString(font, r.text(), 0, 0, r.color(), false);
            pose.popPose();
        }
        g.disableScissor();
        if (max > 0) {
            //barre de defilement
            int track = h - 4;
            int knob = Math.max(8, track * vis / rows.size());
            int pos = (int) Math.round((track - knob) * (1 - scroll / (double) max));
            g.fill(x + w - BAR - 2, y + 2, x + w - 2, y + h - 2, 0xFF1C242C);
            g.fill(x + w - BAR - 2, y + 2 + pos, x + w - 2, y + 2 + pos + knob, 0xFF4E6070);
        }
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        scroll += delta > 0 ? 2 : -2;
        return true;
    }

    private static boolean inside(int mx, int my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    private void button(GuiGraphics g, int mx, int my, int x, int y, int w, Component label, boolean enabled) {
        boolean hover = enabled && inside(mx, my, x, y, w, BTN_H);
        g.fill(x, y, x + w, y + BTN_H, !enabled ? 0xFF182027 : hover ? 0xFF2F4A3E : 0xFF26392F);
        g.fill(x, y + BTN_H - 1, x + w, y + BTN_H, enabled ? ACCENT : 0xFF262E36);
        GuiDraw.center(g, font, label, x + w / 2F, y + 4, 0.85F, enabled ? TEXT : DIM, w - 4);
    }

    @Override
    public boolean mouseClicked(double mxd, double myd, int b) {
        int mx = (int) mxd, my = (int) myd;
        if (hostile) {
            if (inside(mx, my, left + (HOSTILE_W - 80) / 2, top + HOSTILE_H - 22, 80, BTN_H)) {
                onClose();
                return true;
            }
            return super.mouseClicked(mxd, myd, b);
        }
        int bwid = (W - 16 - 8) / 3;
        int action = -1;
        //1.1.0 (lot 15) : ordres et nom
        if (manages() && (nameBox == null || !nameBox.isVisible())) {
            int ow = (W - 16 - 9) / 4, oy = top + DLG_Y + DLG_H - ORDER_H;
            for (int i = 0; i < ORDERS.length; i++) {
                if (inside(mx, my, left + 8 + i * (ow + 3), oy, ow, ORDER_H)) {
                    RpClient.play(net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK.value(), 1.0F);
                    if (i == 3) {
                        if (nameBox != null) {
                            nameBox.setValue(name.getString());
                            nameBox.setVisible(true);
                            setFocused(nameBox);
                            nameBox.setFocused(true);
                        }
                    } else {
                        CompoundTag t = new CompoundTag();
                        t.putInt("entity", entity);
                        t.putString("order", ORDERS[i]);
                        RpNet.toServer(RpActions.VILLAGER_ORDER, t);
                    }
                    return true;
                }
            }
        }
        if (habitant != null && habitant.getBoolean("representative")
            && inside(mx, my, left + W + HAB_GAP + 8, top + H - 22, HAB_W - 16, 14)) {
            //1.1.0 (lot 17) : affaires du village chez son Representant (vue du Tableau des besoins)
            CompoundTag t = new CompoundTag();
            t.putInt("rep", entity);
            RpNet.toServer(RpActions.BOARD_REQUEST, t);
            RpClient.play(net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK.value(), 1.0F);
            return true;
        }
        if (manages() && !habitant.getBoolean("representative") && !habitant.getBoolean("follow") && habitant.contains("jobPos")
            && inside(mx, my, left + W + HAB_GAP + 8, top + H - 22, HAB_W - 16, 14)) {
            CompoundTag t = new CompoundTag();
            t.put("pos", habitant.getCompound("jobPos").copy());
            VillageScreen.returnTo(this);
            RpNet.toServer(RpActions.JOB_OPEN, t);
            RpClient.play(net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK.value(), 1.0F);
            return true;
        }
        if (action >= 0) {
            //rien d'autre a tester
        } else if (inside(mx, my, left + 8, top + BTN_Y, bwid, BTN_H) && canTrade) {
            action = RpActions.VILLAGER_TRADE;
        } else if (inside(mx, my, left + 12 + bwid, top + BTN_Y, bwid, BTN_H)) {
            action = RpActions.VILLAGER_TALK;
        } else if (canBook && inside(mx, my, left + 16 + 2 * bwid, top + BTN_Y, bwid, BTN_H)) {
            action = RpActions.VILLAGER_SHOW_BOOK;
        }
        if (action >= 0) {
            CompoundTag t = new CompoundTag();
            t.putInt("entity", entity);
            RpNet.toServer(action, t);
            RpClient.play(net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK.value(), 1.0F);
            return true;
        }
        return super.mouseClicked(mxd, myd, b);
    }
}
