package fr.pioneers.client.minimap;

import fr.pioneers.world.geology.DepositType;
import fr.pioneers.world.geology.DepositTypes;
import fr.pioneers.world.geology.known.PacketKnownDeposits;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * 1.0.7 : calque des FILONS de la minimap et de la carte plein ecran : les filons connus du joueur dans sa dimension (recus du serveur,
 * {@link PacketKnownDeposits.Sync}), dessines en aplat de la couleur du minerai sur toute leur etendue (3 x 3 ou 5 x 5 chunks), un
 * liseré, et un losange au centre ; un filon epuise en gris. Filtre (carte plein ecran, onglet « Filons ») : minerais masques et filons
 * epuises, gardes dans la config de la minimap ({@link MinimapConfig#D_HIDDEN}, {@link MinimapConfig#D_EXHAUSTED}).
 */
public final class DepositLayer {

    static String dim = "";
    static List<PacketKnownDeposits.Entry> entries = List.of();
    private static int version;
    /** Minerais masques (lus une fois par changement de la config). */
    private static Set<String> hidden = Set.of();
    private static List<? extends String> hiddenSource;

    private DepositLayer() {
    }

    public static void accept(String dimension, List<PacketKnownDeposits.Entry> list) {
        dim = dimension;
        entries = List.copyOf(list);
        version++;
    }

    static int version() {
        return version;
    }

    static void clear() {
        dim = "";
        entries = List.of();
        version++;
    }

    @Nullable
    static DepositType type(ResourceLocation id) {
        for (DepositType t : DepositTypes.all()) {
            if (t.id().equals(id)) {
                return t;
            }
        }
        return null;
    }

    static Component name(ResourceLocation id) {
        DepositType t = type(id);
        return t == null ? Component.literal(id.getPath()) : Component.translatable(t.translationKey());
    }

    static int color(ResourceLocation id) {
        DepositType t = type(id);
        return t == null ? 0xB0B8C0 : t.color() & 0xFFFFFF;
    }

    static Set<String> hidden() {
        List<? extends String> src;
        try {
            src = MinimapConfig.D_HIDDEN == null ? List.of() : MinimapConfig.D_HIDDEN.get();
        } catch (IllegalStateException e) {
            src = List.of();
        }
        if (src != hiddenSource) {
            hiddenSource = src;
            hidden = new HashSet<>(src);
        }
        return hidden;
    }

    static boolean exhaustedShown() {
        return MinimapConfig.on(MinimapConfig.D_EXHAUSTED, true);
    }

    /** Le filon passe-t-il le filtre ? */
    static boolean shown(PacketKnownDeposits.Entry e) {
        return !hidden().contains(e.type().toString()) && (e.left() > 0 || exhaustedShown());
    }

    static void setHidden(ResourceLocation type, boolean hide) {
        List<String> list = new ArrayList<>(hidden());
        list.remove(type.toString());
        if (hide) {
            list.add(type.toString());
        }
        MinimapConfig.set(MinimapConfig.D_HIDDEN, list);
        MinimapConfig.save();
    }

    static void setAllHidden(boolean hide) {
        List<String> list = new ArrayList<>();
        if (hide) {
            for (ResourceLocation t : counts().keySet()) {
                list.add(t.toString());
            }
        }
        MinimapConfig.set(MinimapConfig.D_HIDDEN, list);
        MinimapConfig.save();
    }

    /** Infobulle d'un filon : minerai, reserve (ou epuise), foreuse, position et distance. */
    static List<Component> tooltip(PacketKnownDeposits.Entry e, double px, double pz) {
        List<Component> out = new ArrayList<>();
        out.add(name(e.type()).copy().withStyle(net.minecraft.network.chat.Style.EMPTY.withColor(MapRenderer.bright(color(e.type())))));
        out.add(e.left() > 0 ? Component.translatable("minimap.pioneers.deposits.reserve", fr.pioneers.core.Texts.grouped(e.left()),
              fr.pioneers.core.Texts.grouped(e.reserve())).withStyle(net.minecraft.ChatFormatting.GRAY)
              : Component.translatable("minimap.pioneers.deposits.exhausted_tag").withStyle(net.minecraft.ChatFormatting.RED));
        DepositType t = type(e.type());
        if (t != null) {
            out.add(Component.translatable("geology.pioneers.scanner.tip_tier", t.tier()).withStyle(net.minecraft.ChatFormatting.GRAY));
        }
        out.add(Component.translatable("minimap.pioneers.deposits.where", e.blockX(), e.blockZ(), distance(e, px, pz))
              .withStyle(net.minecraft.ChatFormatting.DARK_GRAY));
        return out;
    }

    /** Distance (blocs) du joueur au centre du filon. */
    static int distance(PacketKnownDeposits.Entry e, double px, double pz) {
        return (int) Math.round(Math.hypot(e.blockX() + 0.5 - px, e.blockZ() + 0.5 - pz));
    }

    /** Minerais des filons connus de la dimension et leur nombre, dans l'ordre des noms. */
    static Map<ResourceLocation, Integer> counts() {
        Map<ResourceLocation, Integer> out = new LinkedHashMap<>();
        List<PacketKnownDeposits.Entry> sorted = new ArrayList<>(entries);
        sorted.sort((a, b) -> name(a.type()).getString().compareToIgnoreCase(name(b.type()).getString()));
        for (PacketKnownDeposits.Entry e : sorted) {
            out.merge(e.type(), 1, Integer::sum);
        }
        return out;
    }
}
