package net.vroidmodel.client.social;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class SpeechBubbles {
   private static final Map<UUID, SpeechBubbles.Bubble> ACTIVE = new ConcurrentHashMap<>();

   private SpeechBubbles() {
   }

   public static void say(UUID speaker, String text, UUID to, float baseSeconds) {
      if (text != null && !text.isBlank()) {
         float secs = baseSeconds + 0.055F * text.length();
         ACTIVE.put(speaker, new SpeechBubbles.Bubble(wrap(text, 32), System.nanoTime() + (long)(secs * 1.0E9), to));
      }
   }

   public static float duration(String text, float baseSeconds) {
      return baseSeconds + 0.055F * (text == null ? 0 : text.length());
   }

   public static SpeechBubbles.Bubble get(UUID id) {
      SpeechBubbles.Bubble b = ACTIVE.get(id);
      if (b == null) {
         return null;
      } else if (System.nanoTime() > b.endNanos) {
         ACTIVE.remove(id);
         return null;
      } else {
         return b;
      }
   }

   public static boolean speaking(UUID id) {
      return get(id) != null;
   }

   public static void clear() {
      ACTIVE.clear();
   }

   static List<String> wrap(String text, int width) {
      List<String> out = new ArrayList<>();
      StringBuilder line = new StringBuilder();

      for (String w : text.split(" ")) {
         if (line.length() > 0 && line.length() + 1 + w.length() > width) {
            out.add(line.toString());
            line.setLength(0);
            if (out.size() == 4) {
               break;
            }
         }

         if (line.length() > 0) {
            line.append(' ');
         }

         line.append(w);
      }

      if (line.length() > 0 && out.size() < 4) {
         out.add(line.toString());
      }

      if (out.size() == 4 && text.length() > String.join(" ", out).length()) {
         out.set(3, out.get(3) + "...");
      }

      return out;
   }

   public record Bubble(List<String> lines, long endNanos, UUID to) {
   }
}
