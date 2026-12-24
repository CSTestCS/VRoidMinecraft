package net.vroidmodel.core.gltf;

import java.awt.image.BufferedImage;
import java.awt.image.ColorModel;
import java.awt.image.WritableRaster;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import javax.imageio.ImageIO;

/** Reads images as plain sRGB values. */
public final class Pixels {
   private Pixels() {
   }

   /** Never null; PNG and JPEG. */
   public static BufferedImage read(byte[] data) throws IOException {
      BufferedImage src = ImageIO.read(new ByteArrayInputStream(data));
      if (src == null) {
         throw new IOException("unsupported image format");
      }

      ColorModel cm = src.getColorModel();
      WritableRaster r = src.getRaster();
      if (cm.getNumColorComponents() != 1 || r.getSampleModel().getSampleSize(0) < 8 || cm instanceof java.awt.image.IndexColorModel) {
         return src;
      }

      // Java treats greyscale files as linear light and brightens them; the values are meant to be used as they are.
      int w = src.getWidth();
      int h = src.getHeight();
      int shift = r.getSampleModel().getSampleSize(0) - 8;
      BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
      int[] line = new int[w * r.getNumBands()];

      for (int y = 0; y < h; y++) {
         r.getPixels(0, y, w, 1, line);

         for (int x = 0; x < w; x++) {
            int v = line[x * r.getNumBands()] >> shift & 0xFF;
            int a = r.getNumBands() > 1 ? line[x * r.getNumBands() + 1] >> shift & 0xFF : 255;
            out.setRGB(x, y, a << 24 | v << 16 | v << 8 | v);
         }
      }

      return out;
   }
}
