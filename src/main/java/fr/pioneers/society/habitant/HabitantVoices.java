package fr.pioneers.society.habitant;

import fr.pioneers.Pioneers;
import fr.pioneers.core.registries.PiSounds;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.sounds.SoundEvent;
import net.minecraftforge.registries.RegistryObject;

/**
 * 1.1.0 (lot 19, Guillaume : « ameliorer les sons des villageois ») : les VOIX des habitants, a la place du villageois vanilla. Trois voix
 * d'homme, trois de femme, chacune avec ses bruits : fredonnements, marmonnements, soupirs, « mm-hm »
 * (lot 20 : ni parole ni enregistrement, un conduit vocal calcule par {@code T:village/voices_make.py} ; pose et sous-titres :
 * {@code T:village/voices.py}). Un habitant garde la meme voix toute sa vie ({@link HabitantLook#voice}).
 */
public final class HabitantVoices {

    public static final String[] VOICES = {"m1", "m2", "m3", "f1", "f2", "f3"};
    public static final String[] KINDS = {"ambient", "talk", "greet", "yes", "no", "laugh", "hurt", "death", "work"};
    private static final Map<String, RegistryObject<SoundEvent>> SOUNDS = new HashMap<>();

    static {
        for (String v : VOICES) {
            for (String k : KINDS) {
                String name = "habitant." + v + "." + k;
                SOUNDS.put(v + "." + k, PiSounds.SOUNDS.register(name, () -> SoundEvent.createVariableRangeEvent(Pioneers.rl(name))));
            }
        }
    }

    private HabitantVoices() {
    }

    public static void init() {
    }

    public static SoundEvent get(String voice, String kind) {
        return SOUNDS.get(voice + "." + kind).get();
    }
}
