package net.vroidmodel.core.item;

/**
 * One body part of a Minecraft armor layer, unrolled into a strip that runs once around the part: outer side, front, inner side, back.
 * The armor strip has every see-through texel filled in, so a garment that covers more than the Minecraft model does stays fully painted.
 */
final class ArmorWrap {
   /** Width in texels of the outer/inner side and of the front/back. */
   final int depth;
   final int width;
   /** Texel rows the armor really uses on this part. */
   final int rows;
   /** Rows from the top that belong to the waist rather than the legs (lower body only). */
   final int waistRows;
   private final int scale;
   private final int[] armor;
   private final int trimScale;
   private final int[] trim;

   private ArmorWrap(int depth, int width, int rows, int waistRows, int scale, int[] armor, int trimScale, int[] trim) {
      this.depth = depth;
      this.width = width;
      this.rows = rows;
      this.waistRows = waistRows;
      this.scale = scale;
      this.armor = armor;
      this.trimScale = trimScale;
      this.trim = trim;
   }

   int perimeter() {
      return 2 * (this.depth + this.width);
   }

   int armorAt(float col, float row) {
      return at(this.armor, this.scale, col, row);
   }

   int trimAt(float col, float row) {
      return at(this.trim, this.trimScale, col, row);
   }

   private int at(int[] px, int k, float col, float row) {
      if (px == null) {
         return 0;
      }

      int w = this.perimeter() * k;
      int x = Math.floorMod((int)Math.floor(col * k), w);
      int y = Math.max(0, Math.min(this.rows * k - 1, (int)Math.floor(row * k)));
      return px[y * w + x];
   }

   static ArmorWrap build(ArmorShape.Part part, ArmorSheet armor, ArmorSheet trim) {
      return switch (part) {
         case HEAD -> strip(armor, trim, false, new int[][]{{0, 8, 8, 8}}, 8, 8, 0);
         case CREST -> strip(armor, trim, false, new int[][]{{8, 0, 8, 8}}, 0, 4, 0);
         case BODY -> strip(armor, trim, false, new int[][]{{16, 20, 12, 11}}, 4, 8, 0);
         case ARM -> strip(armor, trim, false, new int[][]{{40, 20, 12, 5}}, 4, 4, 0);
         case BOOT -> strip(armor, trim, false, new int[][]{{0, 20, 12, 6}}, 4, 4, 0);
         case LEG -> strip(armor, trim, true, new int[][]{{16, 20, 12, 5}, {0, 20, 12, 9}}, 4, 4, 1);
         case LOWER -> strip(armor, trim, true, new int[][]{{16, 20, 12, 5}, {0, 20, 12, 9}}, 4, 8, 1);
      };
   }

   /** Each band is {x, y, rows, rows used when the armor has no texture}; bands are stacked and cut down to the rows in use. */
   private static ArmorWrap strip(ArmorSheet armor, ArmorSheet trim, boolean leggings, int[][] bands, int depth, int width, int waistBands) {
      ArmorSheet.Layer a = armor == null ? null : armor.layer(leggings);
      ArmorSheet.Layer t = trim == null ? null : trim.layer(leggings);
      int k = a == null ? 1 : a.scale();
      int tk = t == null ? 1 : t.scale();
      int[][] used = new int[bands.length][];
      int rows = 0;
      int waist = 0;

      for (int i = 0; i < bands.length; i++) {
         used[i] = usedRows(a, k, bands[i], i == 0 && bands.length > 1);
         rows += used[i][1];
         if (i < waistBands) {
            waist += used[i][1];
         }
      }

      int per = 2 * (depth + width);
      int[] ap = new int[per * k * rows * k];
      int[] tp = t == null ? null : new int[per * tk * rows * tk];
      int at = 0;

      for (int i = 0; i < bands.length; i++) {
         copy(a, k, bands[i], used[i], ap, at, per, depth, width);
         if (tp != null) {
            copy(t, tk, bands[i], used[i], tp, at, per, depth, width);
         }

         at += used[i][1];
      }

      return new ArmorWrap(depth, width, rows, waist, k, a != null && fill(ap, per * k, rows * k) ? ap : null, tk, tp);
   }

   private static int[] usedRows(ArmorSheet.Layer a, int k, int[] band, boolean waist) {
      int first = -1;
      int last = -1;
      if (a != null) {
         int w = waist || band[0] == 16 ? 24 : 16;
         if (band[1] == 0) {
            w = 8;
         } else if (band[1] == 8) {
            w = 32;
         }

         for (int r = 0; r < band[2]; r++) {
            boolean any = false;

            for (int y = (band[1] + r) * k; y < (band[1] + r + 1) * k && !any; y++) {
               for (int x = band[0] * k; x < (band[0] + w) * k && !any; x++) {
                  any = a.at(x, y) >>> 24 >= 128;
               }
            }

            if (any) {
               first = first < 0 ? r : first;
               last = r;
            }
         }
      }

      if (first >= 0) {
         return new int[]{first, last - first + 1};
      }

      // Nothing drawn here: assume the rows vanilla armor uses. Boots sit at the bottom of the leg, the belt at the bottom of the body.
      boolean bottom = waist || band[0] == 0 && band[3] == 6;
      return new int[]{bottom ? band[2] - band[3] : 0, band[3]};
   }

   private static void copy(ArmorSheet.Layer src, int k, int[] band, int[] used, int[] out, int row, int per, int depth, int width) {
      if (src != null) {
         int stride = per * k;

         for (int y = 0; y < used[1] * k; y++) {
            for (int x = 0; x < stride; x++) {
               int sx = depth == 0 ? x : column(band[0], x, k, depth, width);
               // The top of the helmet is a single face, the strip repeats it so any column stays in range.
               sx = depth == 0 ? sx % (width * 2 * k) : sx;
               out[(row * k + y) * stride + x] = src.at(band[0] * k + sx, (band[1] + used[0]) * k + y);
            }
         }
      }
   }

   private static int column(int bandX, int x, int k, int depth, int width) {
      if (bandX != 0 || width != 8 || depth != 4) {
         return x;
      }

      // Both legs side by side: right leg outside, right and left front, left leg outside, left and right back. The left leg is mirrored.
      int half = 4 * k;
      int part = x / half;
      int in = x % half;
      int back = half - 1 - in;
      return switch (part) {
         case 0 -> in;
         case 1 -> half + in;
         case 2 -> half + back;
         case 3 -> back;
         case 4 -> 3 * half + back;
         default -> 3 * half + in;
      };
   }

   /** Paints every see-through texel. The holes of a checkered mesh, like chainmail, become a dark version of their surroundings; the rest is extended. */
   private static boolean fill(int[] px, int w, int h) {
      int n = px.length;
      int[] src = px.clone();
      boolean any = false;

      for (int y = 0; y < h; y++) {
         for (int x = 0; x < w; x++) {
            int i = y * w + x;
            if (src[i] >>> 24 >= 128) {
               px[i] = src[i] | 0xFF000000;
               any = true;
               continue;
            }

            px[i] = 0;
            int r = 0;
            int g = 0;
            int b = 0;
            int c = 0;
            boolean mesh = true;

            for (int d = 0; d < 9 && mesh; d++) {
               int yy = y + d / 3 - 1;
               int xx = Math.floorMod(x + d % 3 - 1, w);
               if (yy >= 0 && yy < h) {
                  int s = src[yy * w + xx];
                  boolean solid = s >>> 24 >= 128;
                  // Odd steps are the direct neighbours: solid around a hole, with the next holes on the diagonals.
                  mesh = solid == (d % 2 == 1);
                  if (solid) {
                     r += s >> 16 & 0xFF;
                     g += s >> 8 & 0xFF;
                     b += s & 0xFF;
                     c++;
                  }
               }
            }

            if (mesh && c >= 3) {
               float k = 0.55F / c;
               px[i] = 0xFF000000 | (int)(r * k) << 16 | (int)(g * k) << 8 | (int)(b * k);
            }
         }
      }

      if (!any) {
         return false;
      }

      int[] solid = px.clone();

      for (int i = 0; i < n; i++) {
         if (solid[i] == 0) {
            px[i] = extend(solid, w, h, i % w, i / w);
         }
      }

      return true;
   }

   /** Mirrors the column's own pixels past its edge; a column with nothing in it borrows from the closest one that has. */
   private static int extend(int[] px, int w, int h, int x, int y) {
      for (int d = 0; d <= w / 2; d++) {
         for (int side = 0; side < (d == 0 ? 1 : 2); side++) {
            int xx = Math.floorMod(side == 0 ? x + d : x - d, w);

            for (int r = 1; r < h; r++) {
               for (int dir = -1; dir <= 1; dir += 2) {
                  int edge = y + dir * r;
                  if (edge >= 0 && edge < h && px[edge * w + xx] != 0) {
                     int m = edge + dir * (r - 1);
                     return m >= 0 && m < h && px[m * w + xx] != 0 ? px[m * w + xx] : px[edge * w + xx];
                  }
               }
            }

            if (px[y * w + xx] != 0) {
               return px[y * w + xx];
            }
         }
      }

      return 0xFF808080;
   }
}
