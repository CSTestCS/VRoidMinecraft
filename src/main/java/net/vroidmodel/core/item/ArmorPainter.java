package net.vroidmodel.core.item;

import java.util.Arrays;
import net.vroidmodel.core.gltf.GltfModel;

/**
 * Paints a VRoid garment's texture with the pixels of a Minecraft armor and its trim. The armor supplies pattern and colour, placed where it
 * sits on the body; the garment's own texture supplies the folds, seams and outlines on top. Transparency always stays the garment's.
 */
public final class ArmorPainter {
   private static final int MIN_SIZE = 512;

   private ArmorPainter() {
   }

   public record Result(int[] px, int width, int height) {
   }

   /**
    * @param orig  the garment's texture, only read for shading
    * @param base  what shows where the armor is not painted (the same texture, possibly dyed)
    * @param paint whether to paint the armor itself or only the trim
    * @return null if this material can't be painted, because its UV map reuses the same texels all over the garment
    */
   public static Result paint(int[] orig, int[] base, int w, int h, ArmorModel item, int material, String slot, ArmorSheet armor, ArmorSheet trim, boolean paint) {
      int up = Math.max(1, (MIN_SIZE + Math.max(w, h) - 1) / Math.max(w, h));
      if (up > 1) {
         orig = enlarge(orig, w, h, up);
         base = base == null ? null : enlarge(base, w, h, up);
         w *= up;
         h *= up;
      }

      Canvas c = new Canvas(w, h);

      for (ArmorShape shape : ArmorShape.of(item, material, slot)) {
         ArmorWrap crest = shape.groups[0].used ? ArmorWrap.build(ArmorShape.Part.CREST, armor, trim) : null;
         ArmorWrap[] wraps = new ArmorWrap[shape.groups.length];

         for (int i = 0; i < wraps.length; i++) {
            wraps[i] = shape.groups[i].used ? ArmorWrap.build(shape.groups[i].part, armor, trim) : null;
         }

         boolean hasCrest = crest != null && (crest.armorAt(4.0F, 4.0F) != 0 || armor == null);

         for (ArmorShape.Piece p : shape.pieces) {
            if (p.prim.material == material) {
               c.piece(p, shape, wraps, crest, hasCrest);
            }
         }
      }

      if (c.painted == 0 || c.clashes > c.painted * 0.35F) {
         return null;
      }

      c.spread();
      float[] detail = detail(orig, w, h, c.covered);
      int[] out = new int[w * h];

      for (int i = 0; i < out.length; i++) {
         int a = orig[i] & 0xFF000000;
         int color = paint && c.armor[i] != 0 ? shade(c.armor[i], detail[i]) : base[i];
         if (c.trim[i] >>> 24 >= 128) {
            // Trims are inlays of their own: they keep the folds, but not enough of them to lose the pattern.
            color = shade(c.trim[i], 1.0F + (detail[i] - 1.0F) * 0.7F);
         }

         out[i] = a | color & 0xFFFFFF;
      }

      return new Result(out, w, h);
   }

   private static int[] enlarge(int[] px, int w, int h, int k) {
      int[] out = new int[w * k * h * k];

      for (int y = 0; y < h * k; y++) {
         for (int x = 0; x < w * k; x++) {
            out[y * w * k + x] = px[y / k * w + x / k];
         }
      }

      return out;
   }

   private static int shade(int c, float d) {
      int r = c >> 16 & 0xFF;
      int g = c >> 8 & 0xFF;
      int b = c & 0xFF;
      if (d > 1.0F) {
         // Highlights lift towards white rather than burning out the colour.
         float k = Math.min(1.0F, d - 1.0F) * 0.45F;
         r += (int)((255 - r) * k);
         g += (int)((255 - g) * k);
         b += (int)((255 - b) * k);
      } else {
         r = (int)(r * d);
         g = (int)(g * d);
         b = (int)(b * d);
      }

      return r << 16 | g << 8 | b;
   }

   /**
    * How much darker or lighter each texel is than the garment around it. Fine structure is kept in full, large areas of a different tone
    * only faintly, so a black garment doesn't turn iron black.
    */
   static float[] detail(int[] px, int w, int h, boolean[] covered) {
      float[] l = new float[px.length];
      float[] m = new float[px.length];
      double sum = 0.0;
      double n = 0.0;

      for (int i = 0; i < px.length; i++) {
         int c = px[i];
         if (covered[i] && c >>> 24 > 16) {
            l[i] = (0.299F * (c >> 16 & 0xFF) + 0.587F * (c >> 8 & 0xFF) + 0.114F * (c & 0xFF)) / 255.0F + 0.06F;
            m[i] = 1.0F;
            sum += l[i];
            n++;
         }
      }

      float mean = n == 0.0 ? 1.0F : (float)(sum / n);
      float[] near = l.clone();
      float[] weight = m.clone();
      int radius = Math.max(2, Math.max(w, h) / 40);

      for (int pass = 0; pass < 2; pass++) {
         blur(near, w, h, radius);
         blur(weight, w, h, radius);
      }

      float[] out = new float[px.length];

      for (int i = 0; i < px.length; i++) {
         if (m[i] == 0.0F || weight[i] < 1.0E-5F) {
            out[i] = 1.0F;
         } else {
            float local = near[i] / weight[i];
            float fine = (float)Math.pow(l[i] / local, 0.9);
            float broad = (float)Math.pow(local / mean, 0.35);
            out[i] = Math.max(0.35F, Math.min(1.8F, fine * Math.max(0.7F, Math.min(1.25F, broad))));
         }
      }

      return out;
   }

   private static void blur(float[] v, int w, int h, int r) {
      float[] line = new float[Math.max(w, h)];

      for (int y = 0; y < h; y++) {
         blurLine(v, y * w, 1, w, r, line);
      }

      for (int x = 0; x < w; x++) {
         blurLine(v, x, w, h, r, line);
      }
   }

   private static void blurLine(float[] v, int at, int step, int n, int r, float[] line) {
      double sum = 0.0;

      for (int i = 0; i < Math.min(r, n); i++) {
         sum += v[at + i * step];
      }

      for (int i = 0; i < n; i++) {
         if (i + r < n) {
            sum += v[at + (i + r) * step];
         }

         if (i - r - 1 >= 0) {
            sum -= v[at + (i - r - 1) * step];
         }

         line[i] = (float)Math.max(0.0, sum / (2 * r + 1));
      }

      for (int i = 0; i < n; i++) {
         v[at + i * step] = line[i];
      }
   }

   private static final class Canvas {
      final int w;
      final int h;
      final int[] armor;
      final int[] trim;
      final boolean[] covered;
      int painted;
      int clashes;
      private final float[] at = new float[2];

      Canvas(int w, int h) {
         this.w = w;
         this.h = h;
         this.armor = new int[w * h];
         this.trim = new int[w * h];
         this.covered = new boolean[w * h];
      }

      void piece(ArmorShape.Piece p, ArmorShape shape, ArmorWrap[] wraps, ArmorWrap crest, boolean hasCrest) {
         GltfModel.Primitive prim = p.prim;
         int[] ix = p.indices;
         int groups = shape.groups.length;
         float[] own = new float[groups];

         for (int t = 0; t + 2 < ix.length; t += 3) {
            int a = ix[t];
            int b = ix[t + 1];
            int c = ix[t + 2];
            float ax = prim.uvs[a * 2] * this.w;
            float ay = prim.uvs[a * 2 + 1] * this.h;
            float bx = prim.uvs[b * 2] * this.w;
            float by = prim.uvs[b * 2 + 1] * this.h;
            float cx = prim.uvs[c * 2] * this.w;
            float cy = prim.uvs[c * 2 + 1] * this.h;
            float area = (bx - ax) * (cy - ay) - (cx - ax) * (by - ay);
            int x0 = (int)Math.floor(Math.min(ax, Math.min(bx, cx)));
            int x1 = (int)Math.floor(Math.max(ax, Math.max(bx, cx)));
            int y0 = (int)Math.floor(Math.min(ay, Math.min(by, cy)));
            int y1 = (int)Math.floor(Math.max(ay, Math.max(by, cy)));
            boolean speck = Math.abs(area) < 0.5F;
            if (x1 - x0 > this.w * 4 || y1 - y0 > this.h * 4) {
               continue;
            }

            for (int y = y0; y <= y1; y++) {
               for (int x = x0; x <= x1; x++) {
                  float wb;
                  float wc;
                  if (speck) {
                     // Smaller than a texel: colour the ones it touches by its middle.
                     wb = wc = 1.0F / 3.0F;
                  } else {
                     float px = x + 0.5F - ax;
                     float py = y + 0.5F - ay;
                     wb = (px * (cy - ay) - (cx - ax) * py) / area;
                     wc = ((bx - ax) * py - px * (by - ay)) / area;
                  }

                  float wa = 1.0F - wb - wc;
                  if (wa < -1.0E-4F || wb < -1.0E-4F || wc < -1.0E-4F) {
                     continue;
                  }

                  int best = 0;

                  for (int k = 0; k < groups; k++) {
                     own[k] = wa * p.own[a * groups + k] + wb * p.own[b * groups + k] + wc * p.own[c * groups + k];
                     if (wraps[k] != null && (wraps[best] == null || own[k] > own[best])) {
                        best = k;
                     }
                  }

                  if (wraps[best] == null) {
                     continue;
                  }

                  float wx = wa * p.pos[a * 3] + wb * p.pos[b * 3] + wc * p.pos[c * 3];
                  float wy = wa * p.pos[a * 3 + 1] + wb * p.pos[b * 3 + 1] + wc * p.pos[c * 3 + 1];
                  float wz = wa * p.pos[a * 3 + 2] + wb * p.pos[b * 3 + 2] + wc * p.pos[c * 3 + 2];
                  ArmorShape.Part part = shape.locate(shape.groups[best], wx, wy, wz, wraps[best], hasCrest, this.at);
                  ArmorWrap wrap = part == ArmorShape.Part.CREST ? crest : wraps[best];
                  this.put(
                     Math.floorMod(y, this.h) * this.w + Math.floorMod(x, this.w),
                     wrap.armorAt(this.at[0], this.at[1]),
                     wrap.trimAt(this.at[0], this.at[1])
                  );
               }
            }
         }
      }

      private void put(int i, int armor, int trim) {
         if (!this.covered[i]) {
            this.covered[i] = true;
            this.armor[i] = armor;
            this.trim[i] = trim;
         } else {
            int o = this.armor[i];
            int d = Math.abs((o >> 16 & 0xFF) - (armor >> 16 & 0xFF)) + Math.abs((o >> 8 & 0xFF) - (armor >> 8 & 0xFF)) + Math.abs((o & 0xFF) - (armor & 0xFF));
            if (d > 60) {
               this.clashes++;
            }
         }

         this.painted++;
      }

      /** Gives every texel outside the UV islands the colour of the nearest one inside, so no unpainted seam can show. */
      void spread() {
         int[] queue = new int[this.w * this.h];
         int head = 0;
         int tail = 0;
         boolean[] done = Arrays.copyOf(this.covered, this.covered.length);

         for (int i = 0; i < done.length; i++) {
            if (done[i]) {
               queue[tail++] = i;
            }
         }

         while (head < tail) {
            int i = queue[head++];
            int x = i % this.w;
            int y = i / this.w;

            for (int d = 0; d < 4; d++) {
               int nx = x + (d == 0 ? 1 : (d == 1 ? -1 : 0));
               int ny = y + (d == 2 ? 1 : (d == 3 ? -1 : 0));
               if (nx >= 0 && ny >= 0 && nx < this.w && ny < this.h) {
                  int j = ny * this.w + nx;
                  if (!done[j]) {
                     done[j] = true;
                     this.armor[j] = this.armor[i];
                     this.trim[j] = this.trim[i];
                     queue[tail++] = j;
                  }
               }
            }
         }
      }
   }
}
