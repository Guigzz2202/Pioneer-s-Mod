package fr.pioneers.world.geology;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.util.GsonHelper;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.Nullable;

/**
 * Un type de gisement (fichier {@code data/<ns>/deposits/<id>.json}) : ce que la foreuse en tire, ou il se trouve (biomes ponderes, dimension),
 * le niveau de foreuse requis, sa reserve et son affleurement.
 *
 * <pre>{"result": "pioneers:raw_iron", "material": "iron", "dimension": "minecraft:overworld", "tier": 1, "reserve": [40000, 160000],
 *  "outcrop": "pioneers:magnetite_outcrop", "color": "#3A3A40", "fallback": 0, "anywhere": 2,
 *  "biomes": [{"biomes": "#minecraft:is_mountain", "weight": 10}], "legacy_biomes": [...]}</pre>
 * 1.0.7 (Guillaume, 13/12/2026 : « que les veines de minerais spawnent dans plus de biomes ») : {@code anywhere} = poids du gisement dans
 * TOUS les biomes de sa dimension hors de sa liste ; {@code legacy_biomes} = liste d'avant la 1.0.7, relue seulement pour les gisements
 * deja entames d'un monde existant ({@link Deposits}, {@link DepositData}) : un gisement exploite ne change jamais de minerai.
 */
public record DepositType(ResourceLocation id, Item result, String material, ResourceKey<Level> dimension, int tier, int reserveMin, int reserveMax,
                          @Nullable Block outcrop, int color, int fallback, List<Weighted> biomes, int anywhere, List<Weighted> legacy) {

    /** Un biome (ou un tag de biomes) et le poids du gisement dans ce biome. */
    public record Weighted(@Nullable TagKey<Biome> tag, @Nullable ResourceKey<Biome> biome, int weight) {

        boolean matches(Holder<Biome> holder) {
            return tag != null ? holder.is(tag) : biome != null && holder.is(biome);
        }
    }

    /** Poids de ce gisement dans ce biome (0 = absent) : le meilleur poids de sa liste, au moins {@code anywhere}. */
    public int weight(Holder<Biome> biome) {
        return Math.max(anywhere, weight(biomes, biome));
    }

    /** Poids d'avant la 1.0.7 (liste {@code legacy_biomes}, sans poids partout). */
    public int legacyWeight(Holder<Biome> biome) {
        return weight(legacy, biome);
    }

    private static int weight(List<Weighted> list, Holder<Biome> biome) {
        int best = 0;
        for (Weighted w : list) {
            if (w.matches(biome)) {
                best = Math.max(best, w.weight);
            }
        }
        return best;
    }

    public String translationKey() {
        return "deposit." + id.getNamespace() + "." + id.getPath();
    }

    @Nullable
    public static DepositType parse(ResourceLocation id, JsonObject json) {
        Item result = ForgeRegistries.ITEMS.getValue(ResourceLocation.parse(GsonHelper.getAsString(json, "result")));
        if (result == null || result == Items.AIR) {
            return null;
        }
        String material = GsonHelper.getAsString(json, "material", id.getPath());
        ResourceKey<Level> dimension = ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(GsonHelper.getAsString(json, "dimension", "minecraft:overworld")));
        int tier = GsonHelper.getAsInt(json, "tier", 1);
        JsonArray reserve = GsonHelper.getAsJsonArray(json, "reserve", null);
        //1.0.4-beta (lot 4) : filons x2 (reserve par defaut 40 000..160 000 ; les fichiers des generateurs portent deja la reserve doublee)
        int min = reserve == null ? 40_000 : reserve.get(0).getAsInt(), max = reserve == null ? 160_000 : reserve.get(1).getAsInt();
        Block outcrop = json.has("outcrop") ? ForgeRegistries.BLOCKS.getValue(ResourceLocation.parse(GsonHelper.getAsString(json, "outcrop"))) : null;
        int color = Integer.parseInt(GsonHelper.getAsString(json, "color", "#808080").substring(1), 16);
        int fallback = Math.max(0, GsonHelper.getAsInt(json, "fallback", 0));
        List<Weighted> biomes = weights(GsonHelper.getAsJsonArray(json, "biomes", new JsonArray()));
        List<Weighted> legacy = json.has("legacy_biomes") ? weights(GsonHelper.getAsJsonArray(json, "legacy_biomes")) : biomes;
        int anywhere = Math.max(0, GsonHelper.getAsInt(json, "anywhere", 0));
        return new DepositType(id, result, material, dimension, tier, Math.min(min, max), Math.max(min, max), outcrop, color, fallback, biomes, anywhere,
              legacy);
    }

    private static List<Weighted> weights(JsonArray array) {
        List<Weighted> out = new ArrayList<>();
        for (JsonElement e : array) {
            JsonObject o = e.getAsJsonObject();
            String b = GsonHelper.getAsString(o, "biomes");
            int weight = Math.max(0, GsonHelper.getAsInt(o, "weight", 10));
            if (b.startsWith("#")) {
                out.add(new Weighted(TagKey.create(Registries.BIOME, ResourceLocation.parse(b.substring(1))), null, weight));
            } else {
                out.add(new Weighted(null, ResourceKey.create(Registries.BIOME, ResourceLocation.parse(b)), weight));
            }
        }
        return List.copyOf(out);
    }
}
