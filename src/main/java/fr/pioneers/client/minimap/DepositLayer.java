package fr.pioneers.client.minimap;

import fr.pioneers.core.Texts;
import fr.pioneers.world.geology.DepositInfo;
import fr.pioneers.world.geology.known.PacketKnownDeposits;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.common.ForgeConfigSpec;

/**
 * 1.0.7 : calques des GISEMENTS CONNUS de la minimap et de la carte plein ecran, recus du serveur ({@link PacketKnownDeposits.Sync}) :
 * {@link Kind#ORES} (« Filons » : minerais, trouves au marteau de prospecteur ou au scanner) et {@link Kind#FLUIDS} (« Fluides » : petrole,
 * gaz, saumure, eau, lave, trouves au scanner ; calque separe, demande de Guillaume du 13/12/2026). Chacun est dessine en aplat de sa
 * couleur sur toute son etendue, un liseré et une marque au centre (losange : minerai ; rond : fluide) ; epuise en gris. Filtre (carte
 * plein ecran, onglets « Filons » et « Fluides ») : types masques et gisements epuises, gardes dans la config de la minimap.
 */
public final class DepositLayer {

    /** Une sorte de gisements : ses reglages de calque, de filtre et sa marque. */
    public enum Kind {
        ORES(false, 0),
        FLUIDS(true, 6);

        final boolean fluid;
        /** Icone de la marque au centre (indice des icones de waypoint : losange, rond). */
        final int mark;
        List<PacketKnownDeposits.Entry> entries = List.of();
        private Set<String> hidden = Set.of();
        private List<? extends String> hiddenSource;

        Kind(boolean fluid, int mark) {
            this.fluid = fluid;
            this.mark = mark;
        }

        ForgeConfigSpec.BooleanValue layer() {
            return fluid ? MinimapConfig.L_FLUIDS : MinimapConfig.L_DEPOSITS;
        }

        ForgeConfigSpec.BooleanValue exhaustedValue() {
            return fluid ? MinimapConfig.F_EXHAUSTED : MinimapConfig.D_EXHAUSTED;
        }

        ForgeConfigSpec.ConfigValue<List<? extends String>> hiddenValue() {
            return fluid ? MinimapConfig.F_HIDDEN : MinimapConfig.D_HIDDEN;
        }

        Set<String> hidden() {
            List<? extends String> src;
            try {
                src = hiddenValue() == null ? List.of() : hiddenValue().get();
            } catch (IllegalStateException e) {
                src = List.of();
            }
            if (src != hiddenSource) {
                hiddenSource = src;
                hidden = new HashSet<>(src);
            }
            return hidden;
        }

        boolean exhaustedShown() {
            return MinimapConfig.on(exhaustedValue(), true);
        }

        /** Le gisement passe-t-il le filtre ? */
        boolean shown(PacketKnownDeposits.Entry e) {
            return !hidden().contains(e.type().toString()) && (e.left() > 0 || exhaustedShown());
        }

        void setHidden(ResourceLocation type, boolean hide) {
            List<String> list = new ArrayList<>(hidden());
            list.remove(type.toString());
            if (hide) {
                list.add(type.toString());
            }
            MinimapConfig.set(hiddenValue(), list);
            MinimapConfig.save();
        }

        void setAllHidden(boolean hide) {
            List<String> list = new ArrayList<>();
            if (hide) {
                for (ResourceLocation t : counts().keySet()) {
                    list.add(t.toString());
                }
            }
            MinimapConfig.set(hiddenValue(), list);
            MinimapConfig.save();
        }

        /** Types des gisements connus de la dimension et leur nombre, dans l'ordre des noms. */
        Map<ResourceLocation, Integer> counts() {
            Map<ResourceLocation, Integer> out = new LinkedHashMap<>();
            List<PacketKnownDeposits.Entry> sorted = new ArrayList<>(entries);
            sorted.sort((a, b) -> name(a.type()).getString().compareToIgnoreCase(name(b.type()).getString()));
            for (PacketKnownDeposits.Entry e : sorted) {
                out.merge(e.type(), 1, Integer::sum);
            }
            return out;
        }

        /** Nom court (filtre, liste, etiquettes de la carte). */
        Component name(ResourceLocation type) {
            return DepositInfo.shortName(type, fluid);
        }

        int color(ResourceLocation type) {
            return DepositInfo.color(type, fluid);
        }
    }

    static String dim = "";
    private static int version;

    private DepositLayer() {
    }

    public static void accept(String dimension, List<PacketKnownDeposits.Entry> list) {
        dim = dimension;
        List<PacketKnownDeposits.Entry> ores = new ArrayList<>(), fluids = new ArrayList<>();
        for (PacketKnownDeposits.Entry e : list) {
            (e.fluid() ? fluids : ores).add(e);
        }
        Kind.ORES.entries = List.copyOf(ores);
        Kind.FLUIDS.entries = List.copyOf(fluids);
        version++;
    }

    static int version() {
        return version;
    }

    static void clear() {
        dim = "";
        Kind.ORES.entries = List.of();
        Kind.FLUIDS.entries = List.of();
        version++;
    }

    static Component name(PacketKnownDeposits.Entry e) {
        return DepositInfo.name(e.type(), e.fluid());
    }

    static int color(PacketKnownDeposits.Entry e) {
        return DepositInfo.color(e.type(), e.fluid());
    }

    /** Infobulle : nom, reserve (ou epuise ; fluide : en seaux et sa pression), ce qui l'exploite, position et distance. */
    static List<Component> tooltip(PacketKnownDeposits.Entry e, double px, double pz) {
        List<Component> out = new ArrayList<>();
        out.add(name(e).copy().withStyle(Style.EMPTY.withColor(MapRenderer.bright(color(e)))));
        if (e.left() <= 0) {
            out.add(Component.translatable("minimap.pioneers.deposits.exhausted_tag").withStyle(ChatFormatting.RED));
        } else if (e.fluid()) {
            boolean fr = net.minecraft.client.Minecraft.getInstance().getLanguageManager().getSelected().startsWith("fr");
            String pct = e.pressure() + (fr ? "\u202f%" : "%");
            out.add(Component.translatable("minimap.pioneers.fluids.reserve", Texts.grouped(e.left() / 1000), Texts.grouped(e.reserve() / 1000), pct)
                  .withStyle(ChatFormatting.GRAY));
        } else {
            out.add(Component.translatable("minimap.pioneers.deposits.reserve", Texts.grouped(e.left()), Texts.grouped(e.reserve()))
                  .withStyle(ChatFormatting.GRAY));
        }
        out.add(DepositInfo.extractor(e.type(), e.fluid()).copy().withStyle(ChatFormatting.GRAY));
        out.add(Component.translatable("minimap.pioneers.deposits.where", e.blockX(), e.blockZ(), distance(e, px, pz))
              .withStyle(ChatFormatting.DARK_GRAY));
        return out;
    }

    /** Distance (blocs) du joueur au centre du gisement. */
    static int distance(PacketKnownDeposits.Entry e, double px, double pz) {
        return (int) Math.round(Math.hypot(e.blockX() + 0.5 - px, e.blockZ() + 0.5 - pz));
    }
}
