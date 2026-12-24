package net.vroidmodel.core.item;

import java.util.Arrays;

public final class TrimMask {
   private TrimMask() {
   }

   private static float luma(int c) {
      return (0.299F * (c >> 16 & 0xFF) + 0.587F * (c >> 8 & 0xFF) + 0.114F * (c & 0xFF)) / 255.0F;
   }

   private static float smooth(float e0, float e1, float x) {
      float t = Math.max(0.0F, Math.min(1.0F, (x - e0) / (e1 - e0)));
      return t * t * (3.0F - 2.0F * t);
   }

   public static float[] mask(int[] argb) {
      int n = argb.length;
      float[] hue = new float[n];
      float[] chroma = new float[n];
      float[] mask = new float[n];
      float[] bins = new float[24];
      boolean any = false;

      for (int i = 0; i < n; i++) {
         int c = argb[i];
         if ((c >>> 24 & 0xFF) < 32) {
            chroma[i] = -1.0F;
         } else {
            float r = (c >> 16 & 0xFF) / 255.0F;
            float g = (c >> 8 & 0xFF) / 255.0F;
            float b = (c & 0xFF) / 255.0F;
            float max = Math.max(r, Math.max(g, b));
            float min = Math.min(r, Math.min(g, b));
            float ch = max - min;
            chroma[i] = ch;
            if (!(ch < 1.0E-4F)) {
               float h;
               if (max == r) {
                  h = (g - b) / ch % 6.0F;
               } else if (max == g) {
                  h = (b - r) / ch + 2.0F;
               } else {
                  h = (r - g) / ch + 4.0F;
               }

               h *= 60.0F;
               if (h < 0.0F) {
                  h += 360.0F;
               }

               hue[i] = h;
               if (ch > 0.12F) {
                  bins[(int)(h / 15.0F) % 24] = bins[(int)(h / 15.0F) % 24] + ch * ch;
                  any = true;
               }
            }
         }
      }

      if (!any) {
         float[] ls = new float[n];
         int m = 0;

         for (int i = 0; i < n; i++) {
            if (chroma[i] >= 0.0F) {
               ls[m++] = luma(argb[i]);
            }
         }

         if (m == 0) {
            return mask;
         }

         float[] sorted = Arrays.copyOf(ls, m);
         Arrays.sort(sorted);
         float t = sorted[(int)(m * 0.88F)];
         float top = sorted[m - 1];
         if (top - t >= 0.02F) {
            for (int i = 0; i < n; i++) {
               if (chroma[i] >= 0.0F) {
                  mask[i] = smooth(t, t + (top - t) * 0.5F + 0.001F, luma(argb[i]));
               }
            }

            return mask;
         } else {
            float lo = sorted[Math.min(m - 1, (int)(m * 0.3F))];
            float bottom = sorted[0];
            if (lo - bottom < 0.02F) {
               return mask;
            }

            for (int i = 0; i < n; i++) {
               if (chroma[i] >= 0.0F) {
                  mask[i] = 1.0F - smooth(bottom + (lo - bottom) * 0.5F, lo, luma(argb[i]));
               }
            }

            return mask;
         }
      } else {
         int best = 0;
         float bestW = -1.0F;

         for (int k = 0; k < 24; k++) {
            float w = bins[k] + 0.5F * (bins[(k + 23) % 24] + bins[(k + 1) % 24]);
            if (w > bestW) {
               bestW = w;
               best = k;
            }
         }

         float center = best * 15.0F + 7.5F;
         float[] inWin = new float[n];
         int m = 0;

         for (int i = 0; i < n; i++) {
            if (chroma[i] > 0.12F && hueDist(hue[i], center) <= 30.0F) {
               inWin[m++] = chroma[i];
            }
         }

         Arrays.sort(inWin, 0, m);
         float ref = m > 0 ? inWin[Math.min(m - 1, (int)(m * 0.85F))] : 0.3F;

         for (int i = 0; i < n; i++) {
            if (!(chroma[i] <= 0.0F)) {
               float hw = 1.0F - smooth(20.0F, 35.0F, hueDist(hue[i], center));
               float cw = smooth(0.45F * ref, 0.75F * ref, chroma[i]);
               mask[i] = hw * cw;
            }
         }

         return mask;
      }
   }

   private static float hueDist(float a, float b) {
      float d = Math.abs(a - b) % 360.0F;
      return d > 180.0F ? 360.0F - d : d;
   }

   public static void apply(int[] dst, int[] original, float[] mask, int trimRgb) {
      double sum = 0.0;
      double wsum = 0.0;

      for (int i = 0; i < mask.length; i++) {
         if (!(mask[i] <= 0.0F)) {
            sum += luma(original[i]) * mask[i];
            wsum += mask[i];
         }
      }

      if (!(wsum <= 0.0)) {
         float mean = (float)Math.max(0.05, sum / wsum);
         float tr = trimRgb >> 16 & 0xFF;
         float tg = trimRgb >> 8 & 0xFF;
         float tb = trimRgb & 0xFF;

         for (int i = 0; i < dst.length; i++) {
            float w = mask[i];
            if (!(w <= 0.0F)) {
               float shade = Math.max(0.35F, Math.min(1.6F, luma(original[i]) / mean));
               int c = dst[i];
               int r = Math.round((c >> 16 & 0xFF) * (1.0F - w) + Math.min(255.0F, tr * shade) * w);
               int g = Math.round((c >> 8 & 0xFF) * (1.0F - w) + Math.min(255.0F, tg * shade) * w);
               int b = Math.round((c & 0xFF) * (1.0F - w) + Math.min(255.0F, tb * shade) * w);
               dst[i] = c & 0xFF000000 | r << 16 | g << 8 | b;
            }
         }
      }
   }

   public static void trim(int[] argb, int trimRgb) {
      float[] m = mask(argb);
      int[] orig = (int[])argb.clone();
      apply(argb, orig, m, trimRgb);
   }
}
