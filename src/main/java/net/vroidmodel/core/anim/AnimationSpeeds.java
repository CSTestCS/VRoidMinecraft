package net.vroidmodel.core.anim;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Map.Entry;

public final class AnimationSpeeds {
   public float global = 1.0F;
   public Map<String, Float> clips = defaults();
   public boolean matchMovementSpeed = true;
   public float minMovementRate = 0.6F;
   public float maxMovementRate = 2.1F;
   public float crossfadeSeconds = 0.15F;

   public static Map<String, Float> defaults() {
      Map<String, Float> m = new LinkedHashMap<>();

      for (String n : new String[]{
         "idle",
         "walk",
         "run",
         "walkBackwards",
         "walkLeft",
         "walkRight",
         "sneakIdle",
         "sneakForward",
         "swim",
         "flying",
         "sit",
         "rideMob",
         "block",
         "jump",
         "emote",
         "climb",
         "fall",
         "sleep",
         "eat",
         "hover",
         "brush"
      }) {
         m.put(n, 1.0F);
      }

      return m;
   }

   public float of(String name) {
      float g = Math.max(0.0F, this.global);
      if (this.clips == null) {
         return g;
      }

      Float v = this.clips.get(name);
      if (v == null) {
         for (Entry<String, Float> e : this.clips.entrySet()) {
            if (e.getKey().equalsIgnoreCase(name)) {
               v = e.getValue();
               break;
            }
         }
      }

      return g * (v == null ? 1.0F : Math.max(0.0F, v));
   }

   public void fillDefaults() {
      if (this.clips == null) {
         this.clips = defaults();
      }

      for (Entry<String, Float> e : defaults().entrySet()) {
         this.clips.putIfAbsent(e.getKey(), e.getValue());
      }

      if (this.crossfadeSeconds <= 0.0F) {
         this.crossfadeSeconds = 0.15F;
      }

      if (this.maxMovementRate < this.minMovementRate) {
         this.maxMovementRate = this.minMovementRate;
      }
   }

   static String clipOf(String timeKey) {
      return switch (timeKey.toLowerCase(Locale.ROOT)) {
         case "fly" -> "flying";
         case "ride" -> "rideMob";
         case "sneakfwd" -> "sneakForward";
         case "sneakidle" -> "sneakIdle";
         default -> timeKey;
      };
   }
}
