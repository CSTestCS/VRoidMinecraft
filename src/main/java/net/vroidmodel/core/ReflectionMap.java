package net.vroidmodel.core;

/**
 * The surroundings that shiny surfaces mirror, as small textures looked up with the reflected view direction: across is a fixed compass
 * direction, down goes from straight up to straight down. The lookup is linear in the direction, so it has no seams anywhere on a model, and
 * the reflections slide over the surface when it or the camera turns.
 */
public final class ReflectionMap {
   public static final int SIZE = 256;
   private static final float AX = 0.819F;
   private static final float AZ = 0.574F;

   private ReflectionMap() {
   }

   public static float u(float rx, float rz) {
      return 0.5F + 0.485F * (rx * AX + rz * AZ);
   }

   public static float v(float ry) {
      return 0.5F - 0.485F * ry;
   }

   /**
    * Polished metal: an open sky with tall bright and dark bands, and dark ground below. Unlike a highlight it also
    * darkens what mirrors the ground, which is what makes a surface look like metal instead of plastic.
    */
   public static int[] metal() {
      int[] px = new int[SIZE * SIZE];

      for (int y = 0; y < SIZE; y++) {
         float up = (0.5F - (y + 0.5F) / SIZE) / 0.485F;

         for (int x = 0; x < SIZE; x++) {
            float side = ((x + 0.5F) / SIZE - 0.5F) / 0.485F;
            // Below eye level, so upright surfaces mirror the bright part of the scene; soft, so folds don't turn into hard-edged blots.
            float ground = smooth(-0.12F, -0.5F, up + 0.06F * (float)Math.sin(side * 5.1F + 0.6F));
            float sky = 0.67F - 0.22F * smooth(0.25F, 0.75F, up) + 0.3F * smooth(0.7F, 1.0F, up);
            // Bright and dark uprights: around an arm or leg they become the long streaks of polished plate.
            sky += 0.52F * window(side, 0.34F, 0.13F) + 0.40F * window(side, -0.44F, 0.09F) + 0.25F * window(side, 0.86F, 0.1F);
            sky -= 0.30F * window(side, 0.04F, 0.1F) + 0.34F * window(side, -0.72F, 0.12F) + 0.28F * window(side, 0.63F, 0.07F);
            float earth = 0.12F + 0.30F * smooth(-0.6F, -1.0F, up);
            float l = Math.max(0.05F, Math.min(1.0F, sky + (earth - sky) * ground));
            // Mid tones let the armor's own pixels through, bright and dark reflections cover more of them.
            float a = 0.20F + 1.35F * Math.max(0.0F, l - 0.55F) + 0.95F * Math.max(0.0F, 0.50F - l);
            px[y * SIZE + x] = argb(Math.min(0.78F, a), l);
         }
      }

      return px;
   }

   /** Water on cloth or skin: only the bright sky shows, the surface below keeps its colour. */
   public static int[] wet() {
      int[] px = new int[SIZE * SIZE];

      for (int y = 0; y < SIZE; y++) {
         float up = (0.5F - (y + 0.5F) / SIZE) / 0.485F;

         for (int x = 0; x < SIZE; x++) {
            float side = ((x + 0.5F) / SIZE - 0.5F) / 0.485F;
            float a = 0.75F * window(side, 0.38F, 0.13F) * smooth(0.3F, 0.5F, up) * smooth(0.95F, 0.8F, up)
               + 0.5F * window(side, -0.5F, 0.08F) * smooth(0.25F, 0.4F, up)
               + 0.16F * smooth(0.0F, 0.6F, up);
            px[y * SIZE + x] = argb(Math.min(0.85F, a), 1.0F);
         }
      }

      return px;
   }

   private static float window(float x, float at, float half) {
      return 1.0F - smooth(half * 0.35F, half * 1.6F, Math.abs(x - at));
   }

   private static float smooth(float a, float b, float x) {
      float t = Math.max(0.0F, Math.min(1.0F, (x - a) / (b - a)));
      return t * t * (3.0F - 2.0F * t);
   }

   private static int argb(float a, float l) {
      int v = Math.round(Math.max(0.0F, Math.min(1.0F, l)) * 255.0F);
      return Math.round(a * 255.0F) << 24 | v << 16 | v << 8 | v;
   }

   /**
    * Colour of the reflection for one vertex, to be multiplied with the map.
    *
    * @param facing how directly the surface faces the viewer, 0 at the silhouette
    * @param light  0..1 brightness of the surroundings
    */
   public static int tint(int metal, boolean wet, float strength, float facing, float light, float opacity) {
      float edge = 1.0F - Math.max(0.0F, Math.min(1.0F, facing));
      float rim = edge * edge * edge;
      float k = Math.max(0.0F, Math.min(5.0F, strength));
      float a = wet ? (0.55F + 0.45F * rim) * Math.min(1.6F, k) : (0.86F + 0.14F * rim) * (float)Math.sqrt(Math.min(1.35F, k));
      // Grazing angles mirror white light whatever the metal; extra strength goes the same way.
      float white = Math.min(0.8F, 0.22F + 0.5F * rim + 0.12F * Math.max(0.0F, k - 1.0F));
      float r = metal >> 16 & 0xFF;
      float g = metal >> 8 & 0xFF;
      float b = metal & 0xFF;
      float max = Math.max(1.0F, Math.max(r, Math.max(g, b)));
      float lift = 255.0F / max;
      return channel(Math.min(1.0F, a) * opacity * 255.0F) << 24
         | channel((r * lift + (255.0F - r * lift) * white) * light) << 16
         | channel((g * lift + (255.0F - g * lift) * white) * light) << 8
         | channel((b * lift + (255.0F - b * lift) * white) * light);
   }

   private static int channel(float v) {
      return Math.max(0, Math.min(255, Math.round(v)));
   }
}
