package net.vroidmodel.core.anim;

import java.util.List;
import java.util.Locale;

public final class ExpressionPicker {
   private ExpressionPicker() {
   }

   public static String pick(ExpressionPicker.Input in, List<String> priority, float smilingSaturation) {
      for (String rule : priority) {
         switch (rule.toLowerCase(Locale.ROOT)) {
            case "sad":
               boolean lowHealth = in.maxHealth > 0.0F && in.health < in.maxHealth / 2.0F;
               boolean lowFood = in.food >= 0 && in.food < 10;
               if (lowHealth || lowFood) {
                  return "sad";
               }
               break;
            case "closed":
            case "sleep":
            case "sleeping":
            case "blink":
               if (in.sleeping) {
                  return "blink";
               }
               break;
            case "angry":
            case "weapon":
               if (in.holdingWeapon) {
                  return "angry";
               }
               break;
            case "happy":
            case "smile":
            case "smiling":
               boolean fed = in.saturation >= 0.0F && in.saturation >= smilingSaturation;
               if (fed || in.beneficialEffect) {
                  return "smiling";
               }
         }
      }

      return "neutral";
   }

   public static final class Input {
      public float health;
      public float maxHealth = 20.0F;
      public int food = -1;
      public float saturation = -1.0F;
      public boolean beneficialEffect;
      public boolean holdingWeapon;
      public boolean sleeping;
   }
}
