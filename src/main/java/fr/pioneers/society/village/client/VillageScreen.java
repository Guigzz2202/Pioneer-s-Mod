package fr.pioneers.society.village.client;

import fr.pioneers.client.gui.GuiDraw;
import fr.pioneers.logistics.robotics.client.RoboticsScreen;
import javax.annotation.Nullable;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * 1.1.0 (lot 10) : base des ecrans du village (bloc metier, parcelle, plan) : le style sombre et les controles de la robotique
 * ({@link RoboticsScreen}), plus ce qui dit l'etat d'un coup d'oeil : pastille d'etat coloree, ligne cochee ou barree avec son conseil,
 * icones d'objets. Textes un peu plus grands que la robotique (lecture d'un ecran de gestion).
 */
public abstract class VillageScreen extends RoboticsScreen {

    public static final int OK = 0, WARN = 1, BAD = 2, INFO = 3;
    protected static final int C_OK = 0xFF6FCF7F, C_WARN = 0xFFE8C04A, C_BAD = 0xFFE3735F, C_INFO = 0xFF8FA3A0;

    /** 1.1.0 (lot 11) : ecran a rouvrir a la fermeture (le plan, ou le bloc metier, qui a ouvert cet ecran). */
    @Nullable
    protected net.minecraft.client.gui.screens.Screen back;
    @Nullable
    private static net.minecraft.client.gui.screens.Screen pendingBack;
    private static long pendingUntil;

    /** 1.1.0 (lot 13) : bouton de souris du dernier clic (0 gauche, 1 droit) : un controle pose par {@code clickBoth} lit le clic droit. */
    protected int lastButton;

    protected VillageScreen(Component title, int width, int height) {
        super(title, null, width, height);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        lastButton = button;
        return super.mouseClicked(mouseX, mouseY, button);
    }

    /** Le prochain ecran du village ouvert dans les 5 s reviendra a {@code s} en se fermant. */
    public static void returnTo(net.minecraft.client.gui.screens.Screen s) {
        pendingBack = s;
        pendingUntil = net.minecraft.Util.getMillis() + 5000;
    }

    /** A l'ouverture d'un ecran du village : prend l'ecran de retour en attente (s'il est recent). */
    protected void claimBack() {
        if (pendingBack != null && pendingBack != this && net.minecraft.Util.getMillis() < pendingUntil) {
            back = pendingBack;
        }
        pendingBack = null;
    }

    /** Ecran rouvert en revenant d'un autre : redemande sa vue au serveur (rien par defaut). */
    protected void refresh() {
    }

    @Override
    public void onClose() {
        if (back != null) {
            net.minecraft.client.gui.screens.Screen b = back;
            back = null;
            minecraft.setScreen(b);
            if (b instanceof VillageScreen v) {
                v.refresh();
            }
            return;
        }
        super.onClose();
    }

    /** Place du panneau (galerie des ecrans) : gauche, haut, largeur, hauteur. */
    public int[] rect() {
        return new int[]{left, top, panelWidth, panelHeight};
    }

    protected static int stateColor(int state) {
        return switch (state) {
            case OK -> C_OK;
            case WARN -> C_WARN;
            case BAD -> C_BAD;
            default -> C_INFO;
        };
    }

    /** Pastille d'etat : fond teinte, bord de la couleur, phrase centree. */
    protected void pill(GuiGraphics g, int x, int y, int w, int h, Component text, int state) {
        int c = stateColor(state);
        g.fill(x, y, x + w, y + h, 0xFF000000 | GuiDraw.darken(c & 0xFFFFFF, 0.28F));
        g.renderOutline(x, y, w, h, c);
        GuiDraw.center(g, font, text, x + w / 2F, y + (h - 7) / 2F, 0.8F, 0xFFFFFFFF, w - 8);
    }

    /** Signe d'une ligne de controle : coche, croix, point d'exclamation, ou point (information). */
    protected static String mark(int state) {
        return switch (state) {
            case OK -> "✓";
            case WARN -> "!";
            case BAD -> "✗";
            default -> "•";
        };
    }

    /**
     * Ligne de la liste « Ce qu'il faut » : signe colore, libelle, et sous une ligne qui n'est pas bonne, son conseil (plusieurs lignes au
     * besoin). Renvoie le y suivant.
     */
    protected int check(GuiGraphics g, int x, int y, int w, int state, Component label, @Nullable Component hint, int mx, int my) {
        int c = stateColor(state);
        GuiDraw.text(g, font, Component.literal(mark(state)), x, y, 0.85F, c, 8);
        int h = wrapped(g, label, x + 10, y, 0.72F, state == INFO ? D_DIM : D_TEXT, w - 10, 2);
        y += Math.max(9, h) + 1;
        if (hint != null && state != OK) {
            y += wrapped(g, hint, x + 10, y, 0.62F, D_DIM, w - 10, 4) + 2;
        }
        return y + 2;
    }

    protected static ItemStack stack(String id) {
        Item it = BuiltInRegistries.ITEM.get(ResourceLocation.tryParse(id));
        return it == Items.AIR ? ItemStack.EMPTY : new ItemStack(it);
    }

    /** Icone d'objet a l'echelle {@code scale} (coin en x, y). */
    protected void item(GuiGraphics g, ItemStack s, float x, float y, float scale) {
        if (s.isEmpty()) {
            return;
        }
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(scale, scale, 1);
        g.renderItem(s, 0, 0);
        g.pose().popPose();
    }

    /** Nombre compact (1 234 -> 1,2k). */
    protected static String compact(int n) {
        if (n >= 10000) {
            return (n / 1000) + "k";
        }
        if (n >= 1000) {
            return String.format(java.util.Locale.ROOT, "%.1fk", n / 1000F);
        }
        return Integer.toString(n);
    }

    protected static Component json(String s) {
        Component c = s == null || s.isEmpty() ? null : Component.Serializer.fromJson(s);
        return c == null ? Component.empty() : c;
    }
}
