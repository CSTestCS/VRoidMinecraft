package net.vroidmodel.core.item;

import java.util.Arrays;

public final class PaletteMap {
   public static final int SIZE = 32;
   public static volatile PaletteMap.Source source;
   public static volatile boolean recolor;

   private PaletteMap() {
   }

   private static float luma(int c) {
      return (0.299F * (c >> 16 & 0xFF) + 0.587F * (c >> 8 & 0xFF) + 0.114F * (c & 0xFF)) / 255.0F;
   }

   public static int[] build(int[] argb, int tint) {
      int n = 0;
      long[] keyed = new long[argb.length];

      for (int c : argb) {
         if ((c >>> 24 & 0xFF) >= 128) {
            int l = Math.round(luma(c) * 1000000.0F);
            keyed[n++] = (long)l << 24 | c & 16777215L;
         }
      }

      if (n == 0) {
         return null;
      }

      keyed = Arrays.copyOf(keyed, n);
      Arrays.sort(keyed);
      int[] pal = new int[32];

      for (int i = 0; i < 32; i++) {
         int a = (int)((long)i * n / 32L);
         int b = Math.max(a + 1, (int)((long)(i + 1) * n / 32L));
         long r = 0L;
         long g = 0L;
         long bl = 0L;

         for (int k = a; k < b; k++) {
            int c = (int)(keyed[k] & 16777215L);
            r += c >> 16 & 0xFF;
            g += c >> 8 & 0xFF;
            bl += c & 0xFF;
         }

         int cnt = b - a;
         int cr = (int)(r / cnt);
         int cg = (int)(g / cnt);
         int cb = (int)(bl / cnt);
         if (tint != -1) {
            cr = cr * (tint >> 16 & 0xFF) / 255;
            cg = cg * (tint >> 8 & 0xFF) / 255;
            cb = cb * (tint & 0xFF) / 255;
         }

         pal[i] = cr << 16 | cg << 8 | cb;
      }

      return pal;
   }

   public static void apply(int[] argb, int[] palette) {
      double sum = 0.0;
      double sq = 0.0;
      int n = 0;

      for (int c : argb) {
         if ((c >>> 24 & 0xFF) > 16) {
            float l = luma(c);
            sum += l;
            sq += l * l;
            n++;
         }
      }

      if (n != 0) {
         float mean = (float)(sum / n);
         float std = (float)Math.sqrt(Math.max(0.0, sq / n - mean * mean));
         float spread = 4.0F * Math.max(std, 0.08F);

         for (int i = 0; i < argb.length; i++) {
            int c = argb[i];
            float t = Math.max(0.0F, Math.min(1.0F, 0.5F + (luma(c) - mean) / spread)) * (palette.length - 1);
            int a = (int)t;
            int b = Math.min(palette.length - 1, a + 1);
            float f = t - a;
            int pa = palette[a];
            int pb = palette[b];
            int r = Math.round((pa >> 16 & 0xFF) * (1.0F - f) + (pb >> 16 & 0xFF) * f);
            int g = Math.round((pa >> 8 & 0xFF) * (1.0F - f) + (pb >> 8 & 0xFF) * f);
            int bl = Math.round((pa & 0xFF) * (1.0F - f) + (pb & 0xFF) * f);
            argb[i] = c & 0xFF000000 | r << 16 | g << 8 | bl;
         }
      }
   }

   public static int tint(int[] palette) {
      if (palette != null && palette.length != 0) {
         int a = palette.length * 2 / 5;
         int b = Math.max(a + 1, palette.length * 19 / 20);
         float r = 0.0F;
         float g = 0.0F;
         float bl = 0.0F;

         for (int i = a; i < b; i++) {
            r += palette[i] >> 16 & 0xFF;
            g += palette[i] >> 8 & 0xFF;
            bl += palette[i] & 0xFF;
         }

         int n = b - a;
         r /= n * 255.0F;
         g /= n * 255.0F;
         bl /= n * 255.0F;
         float max = Math.max(r, Math.max(g, bl));
         if (max < 0.001F) {
            return 7368816;
         }

         float luma = 0.299F * r + 0.587F * g + 0.114F * bl;
         float nr = r / max;
         float ng = g / max;
         float nb = bl / max;
         float grey = 0.299F * nr + 0.587F * ng + 0.114F * nb;
         nr = grey + (nr - grey) * 0.75F;
         ng = grey + (ng - grey) * 0.75F;
         nb = grey + (nb - grey) * 0.75F;
         float value = 0.92F * Math.max(0.45F, Math.min(1.0F, 0.5F + 0.5F * luma / 0.6F));
         int cr = Math.round(Math.min(1.0F, nr * value) * 255.0F);
         int cg = Math.round(Math.min(1.0F, ng * value) * 255.0F);
         int cb = Math.round(Math.min(1.0F, nb * value) * 255.0F);
         return cr << 16 | cg << 8 | cb;
      } else {
         return -1;
      }
   }

   public interface Source {
      /** Returned while a texture is still being painted. */
      Object PENDING = new Object();

      /**
       * The garment's texture with the armor's and trim's pixels on it, {@link #PENDING}, or null if this material can't be painted.
       *
       * @param multiply colour for the parts that are not painted, or -1
       * @param scheme   palette key to recolour those parts with instead, or null
       */
      Object skinned(Object model, int material, ArmorSkin skin, boolean gray, int multiply, String scheme);

      Object texture(Object var1, int var2, String var3);

      int tint(String var1);

      Object baked(Object var1, int var2, boolean var3, int var4, int var5);
   }
}
