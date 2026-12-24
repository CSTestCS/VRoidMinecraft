package net.vroidmodel.client;

import com.mojang.blaze3d.platform.NativeImage;
import java.awt.AlphaComposite;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;
import javax.imageio.ImageIO;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.ExternalTextureProvider;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.client.renderer.texture.TextureResources;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.vroidmodel.core.TexturedModel;
import net.vroidmodel.core.gltf.GltfModel;
import net.vroidmodel.core.item.ArmorModel;
import net.vroidmodel.core.item.PaletteMap;
import net.vroidmodel.core.item.TrimMask;

public final class TextureUploader {
   public static volatile int maxSize = 1024;
   private static final int UPLOADS_PER_FRAME = 2;
   private static final long UPLOAD_NANOS_PER_FRAME = 4000000L;
   private static final Map<Identifier, TextureResources> registered = new HashMap<>();
   private static Identifier white;
   private static volatile int generation;
   private static int counter;
   private static final ExecutorService WORKERS = Executors.newFixedThreadPool(Math.max(1, Math.min(2, Runtime.getRuntime().availableProcessors() / 2)), r -> {
      Thread t = new Thread(r, "vroidmodel-textures");
      t.setDaemon(true);
      t.setPriority(2);
      return t;
   });
   private static final ConcurrentLinkedQueue<TextureUploader.Ready> READY = new ConcurrentLinkedQueue<>();
   private static final Map<String, Boolean> IN_FLIGHT = new ConcurrentHashMap<>();
   private static final Map<Object, List<Identifier>> BY_MODEL = new IdentityHashMap<>();
   private static final Identifier NONE = Identifier.fromNamespaceAndPath("vroidmodel", "none");
   private static final Identifier PENDING = Identifier.fromNamespaceAndPath("vroidmodel", "pending");
   private static final Map<String, Identifier> PALETTE_TEX = new ConcurrentHashMap<>();
   private static final Map<String, int[]> PALETTES = new ConcurrentHashMap<>();
   private static final Map<String, Integer> TINTS = new HashMap<>();
   private static final Map<String, Identifier> BAKED = new ConcurrentHashMap<>();

   private TextureUploader() {
   }

   public static Identifier white() {
      if (white == null) {
         try {
            BufferedImage img = new BufferedImage(4, 4, 2);

            for (int y = 0; y < 4; y++) {
               for (int x = 0; x < 4; x++) {
                  img.setRGB(x, y, -1);
               }
            }

            white = register(Identifier.fromNamespaceAndPath("vroidmodel", "white"), NativeImage.read(png(img)), null);
         } catch (Exception e) {
            VRoidModelClient.LOGGER.error("[vroidmodel] could not create fallback texture", e);
         }
      }

      return white;
   }

   public static void installRequester() {
      TexturedModel.REQUESTER[0] = TextureUploader::request;
   }

   private static void request(TexturedModel m, int img, boolean gray) {
      String key = System.identityHashCode(m) + "/" + img + (gray ? "/gray" : "");
      if (IN_FLIGHT.putIfAbsent(key, Boolean.TRUE) == null) {
         GltfModel g = m.gltf();
         if (img >= 0 && img < g.images.size() && g.images.get(img).data != null) {
            byte[] data = g.images.get(img).data;
            int gen = generation;
            Object[] handles = gray && m instanceof ArmorModel a ? a.grayTextureHandles() : m.textureHandles();
            WORKERS.execute(() -> {
               try {
                  if (gen != generation) {
                     return;
                  }

                  int[][] dims = new int[1][];
                  int[] px = decode(data, dims);
                  if (gray) {
                     grayscale(px);
                  }

                  NativeImage ni = toNative(px, dims[0][0], dims[0][1]);
                  READY.add(new TextureUploader.Ready(gen, key, ni, id -> {
                     if (img < handles.length) {
                        handles[img] = id;
                     }
                  }, m));
               } catch (Exception e) {
                  VRoidModelClient.LOGGER.warn("[vroidmodel] texture {} of {} failed: {}", new Object[]{img, m.textureNamespace(), e.toString()});
               }
            });
         } else {
            IN_FLIGHT.remove(key);
         }
      }
   }

   public static void processUploads() {
      long start = System.nanoTime();
      int n = 0;

      TextureUploader.Ready r;
      while (n < 2 && System.nanoTime() - start < 4000000L && (r = READY.poll()) != null) {
         if (r.gen != generation) {
            r.image.close();
            IN_FLIGHT.remove(r.key);
         } else {
            try {
               Identifier id = register(Identifier.fromNamespaceAndPath("vroidmodel", "g" + generation + "/t" + counter++), r.image, r.owner);
               r.store.accept(id);
            } catch (Exception e) {
               VRoidModelClient.LOGGER.warn("[vroidmodel] texture upload failed: {}", e.toString());
            }

            n++;
         }
      }
   }

   public static void release(List<TexturedModel> models) {
      TextureManager tm = Minecraft.getInstance().getTextureManager();

      for (TexturedModel m : models) {
         List<Identifier> ids = BY_MODEL.remove(m);
         if (ids != null) {
            for (Identifier id : ids) {
               free(tm, id);
            }
         }

         Arrays.fill(m.textureHandles(), null);
         if (m instanceof ArmorModel a) {
            Arrays.fill(a.grayTextureHandles(), null);
         }

         String prefix = System.identityHashCode(m) + "/";
         IN_FLIGHT.keySet().removeIf(k -> k.startsWith(prefix));
         PALETTE_TEX.keySet().removeIf(k -> k.startsWith(prefix));
         BAKED.keySet().removeIf(k -> k.startsWith(prefix));
      }
   }

   public static void releaseAll() {
      generation++;
      PALETTE_TEX.clear();
      PALETTES.clear();
      TINTS.clear();
      BAKED.clear();
      IN_FLIGHT.clear();
      BY_MODEL.clear();

      TextureUploader.Ready r;
      while ((r = READY.poll()) != null) {
         r.image.close();
      }

      TextureManager tm = Minecraft.getInstance().getTextureManager();

      for (Identifier id : List.copyOf(registered.keySet())) {
         if (!id.equals(white)) {
            free(tm, id);
         }
      }
   }

   /** The texture manager only forgets textures handed to it from outside, so the GPU side is closed here. */
   private static void free(TextureManager tm, Identifier id) {
      TextureResources res = registered.remove(id);

      try {
         tm.release(id);
         if (res != null) {
            res.close();
         }
      } catch (Exception e) {
         VRoidModelClient.LOGGER.warn("[vroidmodel] could not free texture {}: {}", id, e.toString());
      }
   }

   public static void installPaletteSource() {
      PaletteMap.source = new PaletteMap.Source() {
         @Override
         public Object texture(Object model, int material, String scheme) {
            return TextureUploader.paletteTexture(model, material, scheme);
         }

         @Override
         public int tint(String scheme) {
            return TextureUploader.schemeTint(scheme);
         }

         @Override
         public Object baked(Object model, int material, boolean gray, int multiply, int trim) {
            return TextureUploader.bakedTexture(model, material, gray, multiply, trim);
         }
      };
   }

   private static int schemeTint(String scheme) {
      Integer t = TINTS.get(scheme);
      if (t == null) {
         t = PaletteMap.tint(palette(scheme));
         TINTS.put(scheme, t);
      }

      return t;
   }

   private static Object derived(Map<String, Identifier> cache, String key, Object model, int img, UnaryOperator<int[]> op) {
      Identifier cached = cache.get(key);
      if (cached == null) {
         cache.put(key, PENDING);
         GltfModel g = ((TexturedModel)model).gltf();
         byte[] data = g.images.get(img).data;
         int gen = generation;
         WORKERS.execute(() -> {
            try {
               if (gen != generation) {
                  return;
               }

               int[][] dims = new int[1][];
               int[] px = op.apply(decode(data, dims));
               if (px == null) {
                  cache.put(key, NONE);
                  return;
               }

               NativeImage ni = toNative(px, dims[0][0], dims[0][1]);
               READY.add(new TextureUploader.Ready(gen, key, ni, id -> cache.put(key, id), model));
            } catch (Exception e) {
               cache.put(key, NONE);
               VRoidModelClient.LOGGER.warn("[vroidmodel] derived texture failed: {}", e.toString());
            }
         });
         return null;
      } else {
         return cached != NONE && cached != PENDING ? cached : null;
      }
   }

   private static Object bakedTexture(Object model, int material, boolean gray, int multiply, int trim) {
      if (model instanceof TexturedModel tm) {
         int img = tm.imageForMaterial(material);
         if (img < 0) {
            return null;
         }

         String key = System.identityHashCode(model) + "/" + img + "/" + gray + "/" + multiply + "/" + trim;
         int trimFallback = model instanceof ArmorModel am ? am.trimFallbackMaterial() : -1;
         return derived(BAKED, key, model, img, orig -> {
            int[] px = (int[])orig.clone();
            if (gray) {
               grayscale(px);
            }

            if (multiply != -1) {
               int mr = multiply >> 16 & 0xFF;
               int mg = multiply >> 8 & 0xFF;
               int mb = multiply & 0xFF;

               for (int i = 0; i < px.length; i++) {
                  int c = px[i];
                  px[i] = c & 0xFF000000 | (c >> 16 & 0xFF) * mr / 255 << 16 | (c >> 8 & 0xFF) * mg / 255 << 8 | (c & 0xFF) * mb / 255;
               }
            }

            if (trim != -1) {
               float[] mask = TrimMask.mask(orig);
               float sum = 0.0F;

               for (float f : mask) {
                  sum += f;
               }

               if (sum < 1.0F && material == trimFallback) {
                  for (int i = 0; i < mask.length; i++) {
                     mask[i] = (orig[i] >>> 24 & 0xFF) > 32 ? 1.0F : 0.0F;
                  }
               }

               TrimMask.apply(px, orig, mask, trim);
            }

            return px;
         });
      } else {
         return null;
      }
   }

   private static Object paletteTexture(Object model, int material, String scheme) {
      if (model instanceof TexturedModel tm) {
         int img = tm.imageForMaterial(material);
         if (img < 0) {
            return null;
         }

         int[] pal = palette(scheme);
         if (pal == null) {
            return null;
         }

         String key = System.identityHashCode(model) + "/" + img + "/" + scheme;
         return derived(PALETTE_TEX, key, model, img, px -> {
            PaletteMap.apply(px, pal);
            return px;
         });
      } else {
         return null;
      }
   }

   private static int[] palette(String scheme) {
      if (PALETTES.containsKey(scheme)) {
         return PALETTES.get(scheme);
      }

      int[] pal = null;
      String path = scheme;
      int tint = -1;
      int hash = scheme.indexOf(35);
      if (hash >= 0) {
         try {
            tint = Integer.parseInt(scheme.substring(hash + 1), 16);
         } catch (NumberFormatException var16) {
         }

         path = scheme.substring(0, hash);
      }

      for (String candidate : new String[]{path, path.replace("/humanoid_leggings/", "/humanoid/")}) {
         Identifier id = Identifier.tryParse(candidate);
         if (id != null) {
            Optional<Resource> res = Minecraft.getInstance().getResourceManager().getResource(id);
            if (!res.isEmpty()) {
               try (InputStream in = res.get().open()) {
                  BufferedImage bi = ImageIO.read(in);
                  if (bi != null) {
                     int w = bi.getWidth();
                     int h = bi.getHeight();
                     pal = PaletteMap.build(bi.getRGB(0, 0, w, h, null, 0, w), tint);
                     if (pal != null) {
                        break;
                     }
                  }
               } catch (IOException var18) {
               }
            }
         }
      }

      if (pal != null) {
         PALETTES.put(scheme, pal);
      }

      return pal;
   }

   private static Identifier register(Identifier id, NativeImage image, Object owner) {
      try (image) {
         TextureResources tex = TextureResources.from2dImage(id::toString, image);
         Minecraft.getInstance().getTextureManager().registerProvider(id, new ExternalTextureProvider(tex));
         registered.put(id, tex);
      }

      if (owner != null) {
         BY_MODEL.computeIfAbsent(owner, k -> new ArrayList<>()).add(id);
      }

      return id;
   }

   static int[] decode(byte[] data, int[][] dims) throws IOException {
      BufferedImage src = ImageIO.read(new ByteArrayInputStream(data));
      if (src == null) {
         throw new IOException("unsupported image format");
      }

      int limit = Math.max(16, maxSize);
      BufferedImage img = downscale(src, limit);
      int w = img.getWidth();
      int h = img.getHeight();
      dims[0] = new int[]{w, h};
      return img.getRGB(0, 0, w, h, null, 0, w);
   }

   static BufferedImage downscale(BufferedImage src, int max) {
      BufferedImage img = src;

      while (img.getWidth() > max || img.getHeight() > max) {
         int w = Math.max(1, img.getWidth() / 2);
         int h = Math.max(1, img.getHeight() / 2);
         BufferedImage half = new BufferedImage(w, h, 2);
         Graphics2D g = half.createGraphics();
         g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
         g.setComposite(AlphaComposite.Src);
         g.drawImage(img, 0, 0, w, h, null);
         g.dispose();
         img = half;
      }

      return img;
   }

   private static NativeImage toNative(int[] px, int w, int h) throws IOException {
      BufferedImage out = new BufferedImage(w, h, 2);
      out.setRGB(0, 0, w, h, px, 0, w);
      return NativeImage.read(png(out));
   }

   static void grayscale(int[] px) {
      float[] lum = new float[px.length];
      double sum = 0.0;
      int n = 0;

      for (int i = 0; i < px.length; i++) {
         int c = px[i];
         float l = (0.299F * (c >> 16 & 0xFF) + 0.587F * (c >> 8 & 0xFF) + 0.114F * (c & 0xFF)) / 255.0F;
         lum[i] = l;
         if ((c >>> 24 & 0xFF) > 16) {
            sum += l;
            n++;
         }
      }

      float avg = n == 0 ? 0.5F : (float)(sum / n);
      float gain = avg > 0.01F ? Math.min(4.0F, 0.82F / avg) : 1.0F;

      for (int i = 0; i < px.length; i++) {
         int v = Math.max(0, Math.min(255, Math.round(lum[i] * gain * 255.0F)));
         px[i] = px[i] & 0xFF000000 | v << 16 | v << 8 | v;
      }
   }

   private static byte[] png(BufferedImage img) throws IOException {
      ByteArrayOutputStream out = new ByteArrayOutputStream(img.getWidth() * img.getHeight());
      ImageIO.write(img, "png", out);
      return out.toByteArray();
   }

   private record Ready(int gen, String key, NativeImage image, Consumer<Identifier> store, Object owner) {
   }
}
