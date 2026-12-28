package fr.pioneers.society.village.job;

import fr.pioneers.farm.animal.AnimalData;
import fr.pioneers.farm.animal.AnimalEvents;
import fr.pioneers.farm.animal.AnimalSpecies;
import fr.pioneers.farm.animal.PiAnimals;
import fr.pioneers.farm.device.ApiaryTile;
import fr.pioneers.farm.device.NestBoxTile;
import fr.pioneers.farm.device.PiFarmDevices;
import fr.pioneers.society.village.parcel.Parcel;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.Sheep;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.items.IItemHandler;

/**
 * 1.1.0 (lot 12) : l'ENCLOS et son Eleveur (specification phase 2, Metiers autonomes). Le bloc Enclos se pose dans la parcelle cloturee,
 * avec un coffre ; reglages dans son ecran : ramasser (oeufs, plumes, laine au sol, nichoirs), tondre (cisailles du stockage), traire (seaux
 * vides du stockage), ruches (cadres pleins repris, cadres vides remis), troupeau voulu PAR ESPECE (« herd:<espece> », 6 par defaut ;
 * decochee : l'espece n'est ni reproduite ni abattue), abattre le surplus, epargner les betes nommees, ramener les echappees (marquees a
 * l'Enclos, a 24 blocs au plus). Reproduction : un couple adulte pret (un male et une femelle pour les especes du mod) et la nourriture
 * de chacun au stockage ; les petits ne donnent pas d'experience (comme les robots).
 */
public final class PenActivity implements Activity {

    static final PenActivity INSTANCE = new PenActivity();
    static final int ANIMAL = 60, GATHER = 10, FETCH = 40, ESCAPE = 24;
    public static final String[] FLAGS = {"gather", "shear", "milk", "honey", "cull", "spare_named", "escape"};
    /** Marque posee sur les betes vues dans un Enclos : l'identifiant de sa parcelle. */
    public static final String TAG = "pioneers_pen";

    private PenActivity() {
    }

    /** Espece d'une bete pour le troupeau : l'espece du mod (vache, mouton, cochon, poule, chevre), sinon le type d'entite. */
    public static String species(Animal a) {
        AnimalSpecies sp = AnimalSpecies.of(a);
        return sp != null ? sp.id() : BuiltInRegistries.ENTITY_TYPE.getKey(a.getType()).toString();
    }

    /** Nom d'une espece (vanilla pour celles du mod : « Vache »). */
    public static Component speciesName(Animal a) {
        AnimalSpecies sp = AnimalSpecies.of(a);
        return sp != null ? Component.translatable("entity.minecraft." + sp.id()) : a.getType().getDescription();
    }

    /** Icone d'une espece (son oeuf d'apparition). */
    public static ItemStack speciesIcon(Animal a) {
        AnimalSpecies sp = AnimalSpecies.of(a);
        if (sp != null) {
            return new ItemStack(sp.egg);
        }
        SpawnEggItem egg = SpawnEggItem.byId(a.getType());
        return egg == null ? new ItemStack(Items.LEAD) : new ItemStack(egg);
    }

    /** Betes vivantes de l'Enclos, groupees par espece (ordre d'apparition). */
    public static Map<String, List<Animal>> herds(ServerLevel level, Parcel pen) {
        Map<String, List<Animal>> out = new LinkedHashMap<>();
        for (Animal a : level.getEntitiesOfClass(Animal.class, pen.box(), Animal::isAlive)) {
            out.computeIfAbsent(species(a), k -> new ArrayList<>()).add(a);
        }
        return out;
    }

    @Override
    public @Nullable Task next(Ctx c) {
        if (c.works.isEmpty()) {
            c.status = "no_work_parcel";
            return null;
        }
        Parcel pen = c.works.get(0);
        if (!c.tile.canStore(c.level, new ItemStack(Items.WHEAT, 8))) {
            c.status = "storage_full";
            return null;
        }
        AABB box = pen.box();
        //ce qui traine au sol, puis les nichoirs et les ruches de l'Enclos
        if (c.tile.on("gather")) {
            List<ItemEntity> items = c.level.getEntitiesOfClass(ItemEntity.class, box, e -> e.isAlive() && !c.tile.skipped(e.blockPosition(), c.now()));
            if (!items.isEmpty()) {
                return new Task(items.get(0).blockPosition(), GATHER, x -> gather(x, box));
            }
        }
        boolean honey = c.tile.on("honey");
        if (c.tile.on("gather") || honey) {
            for (BlockEntity be : devices(c.level, pen)) {
                if (c.tile.skipped(be.getBlockPos(), c.now())) {
                    continue;
                }
                if (be instanceof NestBoxTile && c.tile.on("gather") && has(be, s -> true)) {
                    return new Task(be.getBlockPos(), JobLevels.ticks(GATHER * 2, c.level()), PenActivity::emptyDevice);
                }
                if (be instanceof ApiaryTile && honey && has(be, s -> s.is(PiFarmDevices.HONEY_FRAME.get()))) {
                    return new Task(be.getBlockPos(), JobLevels.ticks(ANIMAL, c.level()), PenActivity::frames);
                }
            }
        }
        Map<String, List<Animal>> herds = herds(c.level, pen);
        List<Animal> all = new ArrayList<>();
        herds.values().forEach(all::addAll);
        for (Animal a : all) {
            if (a.getPersistentData().getInt(TAG) != pen.id + 1) {
                a.getPersistentData().putInt(TAG, pen.id + 1);
            }
        }
        //tonte, traite
        if (c.tile.on("shear") && c.tile.count(c.level, s -> s.is(Items.SHEARS)) > 0) {
            for (Animal a : all) {
                if (a instanceof Sheep sh && sh.readyForShearing()) {
                    return new Task(a.blockPosition(), JobLevels.ticks(ANIMAL, c.level()), x -> shear(x, sh));
                }
            }
        }
        if (c.tile.on("milk") && c.tile.count(c.level, s -> s.is(Items.BUCKET)) > 0) {
            for (Animal a : all) {
                if (AnimalEvents.milkReady(a)) {
                    return new Task(a.blockPosition(), JobLevels.ticks(ANIMAL, c.level()), x -> milk(x, a));
                }
            }
        }
        //betes echappees de cet Enclos
        if (c.tile.on("escape")) {
            for (Animal a : c.level.getEntitiesOfClass(Animal.class, box.inflate(ESCAPE, 4, ESCAPE),
                  e -> e.isAlive() && e.getPersistentData().getInt(TAG) == pen.id + 1 && !box.contains(e.position()) && !e.isLeashed())) {
                return new Task(a.blockPosition(), JobLevels.ticks(FETCH, c.level()), x -> fetch(x, a, pen));
            }
        }
        //troupeau de chaque espece
        boolean any = false, food = false;
        for (Map.Entry<String, List<Animal>> e : herds.entrySet()) {
            String id = "herd:" + e.getKey();
            if (!c.tile.on(id)) {
                continue;
            }
            any = true;
            List<Animal> group = e.getValue();
            int target = c.tile.keep(id);
            if (group.size() < target) {
                Animal[] pair = pair(group);
                if (pair != null) {
                    if (c.tile.count(c.level, pair[0]::isFood) >= (pair[0].getType() == pair[1].getType() ? 2 : 1)
                        && c.tile.count(c.level, pair[1]::isFood) > 0) {
                        Animal a = pair[0], b = pair[1];
                        return new Task(a.blockPosition(), JobLevels.ticks(ANIMAL, c.level()), x -> breed(x, a, b));
                    }
                    food = true;
                }
            } else if (group.size() > target && c.tile.on("cull")) {
                Animal victim = victim(group, c.tile.on("spare_named"));
                if (victim != null) {
                    return new Task(victim.blockPosition(), JobLevels.ticks(ANIMAL, c.level()), x -> slaughter(x, victim, box));
                }
            }
        }
        c.status = all.isEmpty() ? "no_animals" : food ? "no_feed" : "nothing";
        return null;
    }

    /** Nichoirs et ruches poses dans l'Enclos. */
    static List<BlockEntity> devices(ServerLevel level, Parcel pen) {
        List<BlockEntity> out = new ArrayList<>();
        for (int cx = pen.x0 >> 4; cx <= pen.x1 >> 4; cx++) {
            for (int cz = pen.z0 >> 4; cz <= pen.z1 >> 4; cz++) {
                if (!level.hasChunk(cx, cz)) {
                    continue;
                }
                LevelChunk ch = level.getChunk(cx, cz);
                for (Map.Entry<BlockPos, BlockEntity> e : ch.getBlockEntities().entrySet()) {
                    if ((e.getValue() instanceof NestBoxTile || e.getValue() instanceof ApiaryTile) && pen.contains(e.getKey())) {
                        out.add(e.getValue());
                    }
                }
            }
        }
        return out;
    }

    private static boolean has(BlockEntity be, java.util.function.Predicate<ItemStack> m) {
        IItemHandler h = be.getCapability(ForgeCapabilities.ITEM_HANDLER, null).orElse(null);
        if (h == null) {
            return false;
        }
        for (int i = 0; i < h.getSlots(); i++) {
            ItemStack s = h.getStackInSlot(i);
            if (!s.isEmpty() && m.test(s) && !h.extractItem(i, 1, true).isEmpty()) {
                return true;
            }
        }
        return false;
    }

    /** Un couple pret a se reproduire : adultes, sans attente, aptes ; un male et une femelle en forme pour les especes du mod. */
    @Nullable
    static Animal[] pair(List<Animal> group) {
        List<Animal> ready = new ArrayList<>();
        for (Animal a : group) {
            if (!a.isBaby() && a.getAge() == 0 && a.canFallInLove()) {
                ready.add(a);
            }
        }
        for (int i = 0; i < ready.size(); i++) {
            for (int j = i + 1; j < ready.size(); j++) {
                Animal a = ready.get(i), b = ready.get(j);
                AnimalData da = PiAnimals.get(a), db = PiAnimals.get(b);
                if (da != null && db != null && AnimalSpecies.of(a) != null) {
                    if (da.male != db.male && !da.weak() && !db.weak()) {
                        return new Animal[]{a, b};
                    }
                } else if (a.getType() == b.getType()) {
                    return new Animal[]{a, b};
                }
            }
        }
        return null;
    }

    /** Bete a abattre : un adulte (pas une bete nommee si on les epargne), un male d'abord s'il en reste un autre. */
    @Nullable
    static Animal victim(List<Animal> group, boolean spareNamed) {
        int males = 0;
        for (Animal a : group) {
            AnimalData d = PiAnimals.get(a);
            if (d != null && d.male && !a.isBaby()) {
                males++;
            }
        }
        Animal any = null;
        for (Animal a : group) {
            if (a.isBaby() || spareNamed && a.hasCustomName()) {
                continue;
            }
            AnimalData d = PiAnimals.get(a);
            if (d != null && d.male && males > 1) {
                return a;
            }
            if (any == null && (d == null || !d.male || males > 1)) {
                any = a;
            }
        }
        return any;
    }

    static void gather(Ctx c, AABB box) {
        for (ItemEntity e : c.level.getEntitiesOfClass(ItemEntity.class, box.intersect(new AABB(c.target).inflate(3)), ItemEntity::isAlive)) {
            ItemStack s = e.getItem();
            ItemStack rest = c.tile.store(c.level, s.copy());
            if (rest.getCount() < s.getCount()) {
                c.tile.records.produce(c.level, s.copyWithCount(s.getCount() - rest.getCount()));
            }
            if (rest.isEmpty()) {
                e.discard();
            } else {
                e.setItem(rest);
                c.tile.skip.put(e.blockPosition(), c.now() + 1200);
            }
        }
        c.tile.addXp(1);
    }

    /** Vide un nichoir (oeufs) au stockage. */
    static void emptyDevice(Ctx c) {
        BlockEntity be = c.level.getBlockEntity(c.target);
        IItemHandler h = be == null ? null : be.getCapability(ForgeCapabilities.ITEM_HANDLER, null).orElse(null);
        if (h == null) {
            return;
        }
        for (int i = 0; i < h.getSlots(); i++) {
            ItemStack s = h.extractItem(i, 64, false);
            if (!s.isEmpty()) {
                c.produce(s);
            }
        }
        c.tile.skip.put(c.target, c.now() + 600);
        c.tile.addXp(1);
    }

    /** Ruche : reprend les cadres pleins, remet un cadre vide du stockage a chaque place libre. */
    static void frames(Ctx c) {
        BlockEntity be = c.level.getBlockEntity(c.target);
        IItemHandler h = be == null ? null : be.getCapability(ForgeCapabilities.ITEM_HANDLER, null).orElse(null);
        if (h == null) {
            return;
        }
        Item full = PiFarmDevices.HONEY_FRAME.get(), empty = PiFarmDevices.HIVE_FRAME.get();
        for (int i = 0; i < h.getSlots(); i++) {
            if (h.getStackInSlot(i).is(full)) {
                ItemStack s = h.extractItem(i, 64, false);
                if (!s.isEmpty()) {
                    c.produce(s);
                }
            }
        }
        for (int i = 0; i < h.getSlots(); i++) {
            if (h.getStackInSlot(i).isEmpty()) {
                ItemStack frame = c.tile.take(c.level, s -> s.is(empty), 1);
                if (frame.isEmpty()) {
                    break;
                }
                ItemStack rest = h.insertItem(i, frame, false);
                c.store(rest);
            }
        }
        c.level.playSound(null, c.target, SoundEvents.BEEHIVE_SHEAR, SoundSource.BLOCKS, 0.8F, 1F);
        c.tile.skip.put(c.target, c.now() + 600);
        c.tile.addXp(1);
    }

    static void shear(Ctx c, Sheep sh) {
        if (!sh.isAlive() || !sh.readyForShearing()) {
            return;
        }
        ItemStack shears = c.tile.take(c.level, s -> s.is(Items.SHEARS), 1);
        if (shears.isEmpty()) {
            return;
        }
        AABB around = sh.getBoundingBox().inflate(2);
        sh.shear(SoundSource.NEUTRAL);
        if (shears.hurt(1, c.level.random, null)) {
            shears = ItemStack.EMPTY;
        }
        c.store(shears);
        for (ItemEntity e : c.level.getEntitiesOfClass(ItemEntity.class, around, ItemEntity::isAlive)) {
            if (e.getItem().is(net.minecraft.tags.ItemTags.WOOL)) {
                c.produce(e.getItem().copy());
                e.discard();
            }
        }
        c.tile.addXp(1);
    }

    static void milk(Ctx c, Animal a) {
        if (!a.isAlive() || !AnimalEvents.milkReady(a)) {
            return;
        }
        ItemStack bucket = c.tile.take(c.level, s -> s.is(Items.BUCKET), 1);
        if (bucket.isEmpty()) {
            return;
        }
        if (AnimalEvents.milkBy(a)) {
            c.level.playSound(null, a, SoundEvents.COW_MILK, SoundSource.NEUTRAL, 1F, 1F);
            c.produce(new ItemStack(Items.MILK_BUCKET));
            c.tile.addXp(1);
        } else {
            c.store(bucket);
        }
    }

    /** Ramene une bete echappee au milieu de l'Enclos. */
    static void fetch(Ctx c, Animal a, Parcel pen) {
        if (!a.isAlive() || pen.box().contains(a.position()) || a.isLeashed()) {
            return;
        }
        BlockPos mid = pen.center();
        int y = c.level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, mid.getX(), mid.getZ());
        a.teleportTo(mid.getX() + 0.5, y, mid.getZ() + 0.5);
        a.getNavigation().stop();
        c.level.playSound(null, a, SoundEvents.LEASH_KNOT_PLACE, SoundSource.NEUTRAL, 0.8F, 1F);
        c.tile.addXp(1);
    }

    static void breed(Ctx c, Animal a, Animal b) {
        if (!a.isAlive() || !b.isAlive() || !a.canFallInLove() || !b.canFallInLove() || a.isBaby() || b.isBaby()) {
            return;
        }
        ItemStack fa = c.tile.take(c.level, a::isFood, 1), fb = c.tile.take(c.level, b::isFood, 1);
        if (fa.isEmpty() || fb.isEmpty()) {
            c.store(fa);
            c.store(fb);
            return;
        }
        long now = c.now();
        a.getPersistentData().putLong(fr.pioneers.logistics.robotics.RobotBreeding.TAG, now);
        b.getPersistentData().putLong(fr.pioneers.logistics.robotics.RobotBreeding.TAG, now);
        a.setInLove(null);
        b.setInLove(null);
        c.tile.addXp(1);
    }

    static void slaughter(Ctx c, Animal a, AABB box) {
        if (!a.isAlive() || !box.contains(a.position())) {
            return;
        }
        AABB around = a.getBoundingBox().inflate(2);
        a.hurt(c.level.damageSources().mobAttack(c.h), Float.MAX_VALUE);
        for (ItemEntity e : c.level.getEntitiesOfClass(ItemEntity.class, around, ItemEntity::isAlive)) {
            ItemStack s = e.getItem().copy();
            s.setCount(c.bonus(s.getCount()));
            c.produce(s);
            e.discard();
        }
        c.tile.addXp(1);
    }
}
