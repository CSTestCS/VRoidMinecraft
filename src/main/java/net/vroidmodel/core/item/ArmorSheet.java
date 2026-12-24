package net.vroidmodel.core.item;

/** The two 64x32 armor layers Minecraft draws a piece from: {@code main} for helmet, chestplate and boots, {@code legs} for leggings. */
public record ArmorSheet(Layer main, Layer legs) {
   public Layer layer(boolean leggings) {
      return leggings ? (this.legs != null ? this.legs : this.main) : (this.main != null ? this.main : this.legs);
   }

   public record Layer(int[] px, int width, int height) {
      /** Pixels per vanilla texel, above 1 for high resolution resource packs. */
      public int scale() {
         return Math.max(1, this.width / 64);
      }

      public int at(int x, int y) {
         return x >= 0 && y >= 0 && x < this.width && y < this.height ? this.px[y * this.width + x] : 0;
      }

      /** Draws {@code top} over this layer, multiplied by {@code tint} (-1 for none). */
      public static Layer over(Layer base, Layer top, int tint) {
         int w = base == null ? top.width : Math.max(base.width, top.width);
         int h = base == null ? top.height : Math.max(base.height, top.height);
         int[] out = new int[w * h];

         for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
               int b = base == null ? 0 : base.at(x * base.width / w, y * base.height / h);
               int t = top.at(x * top.width / w, y * top.height / h);
               if (tint != -1) {
                  t = t & 0xFF000000 | mul(t >> 16, tint >> 16) << 16 | mul(t >> 8, tint >> 8) << 8 | mul(t, tint);
               }

               int a = t >>> 24;
               out[y * w + x] = a >= 128 ? t | 0xFF000000 : b;
            }
         }

         return new Layer(out, w, h);
      }

      /** Swaps every colour of the {@code from} palette for the one at the same place in {@code to}. */
      public void recolor(Layer from, Layer to) {
         int n = Math.min(from.px.length, to.px.length);

         for (int i = 0; i < this.px.length; i++) {
            if (this.px[i] >>> 24 != 0) {
               for (int k = 0; k < n; k++) {
                  if ((this.px[i] ^ from.px[k]) << 8 == 0) {
                     int a = (this.px[i] >>> 24) * (to.px[k] >>> 24) / 255;
                     this.px[i] = a << 24 | to.px[k] & 0xFFFFFF;
                     break;
                  }
               }
            }
         }
      }

      private static int mul(int a, int b) {
         return (a & 0xFF) * (b & 0xFF) / 255;
      }
   }
}
