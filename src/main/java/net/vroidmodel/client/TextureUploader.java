package net.vroidmodel.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import java.awt.AlphaComposite;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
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
import net.minecraft.client.resources.metadata.texture.PaletteMetadataSection;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.vroidmodel.core.ReflectionMap;
import net.vroidmodel.core.TexturedModel;
import net.vroidmodel.core.gltf.GltfModel;
import net.vroidmodel.core.gltf.Pixels;
import net.vroidmodel.core.item.ArmorModel;
import net.vroidmodel.core.item.ArmorPainter;
import net.vroidmodel.core.item.ArmorSheet;
import net.vroidmodel.core.item.ArmorSkin;
import net.vroidmodel.core.item.PaletteMap;
import net.vroidmodel.core.item.TrimMask;

public final class TextureUploader {
   public static volatile int maxSize = 1024;
   private static final int UPLOADS_PER_FRAME = 2;
   private static final long UPLOAD_NANOS_PER_FRAME = 4000000L;
   private static final Map<Identifier, TextureResources> registered = new HashMap<>();
   private static Identifier white;
   private static final Identifier[] REFLECTIONS = new Identifier[2];
   private static boolean reflectionsFailed;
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

   private static final Map<SkinKey, Skin> SKINS = new HashMap<>();
   private static final Map<String, Optional<ArmorSheet>> SHEETS = new ConcurrentHashMap<>();
   /** Painted textures kept before the ones that haven't been drawn for a while are dropped. */
   private static final int SKINS_KEPT = 48;
   private static final long SKIN_IDLE_FRAMES = 1200L;
   private static long frame;
   private static List<String> packs = List.of();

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

   /** What metal, or a wet surface, mirrors. */
   public static Identifier reflections(boolean wet) {
      int i = wet ? 1 : 0;
      if (REFLECTIONS[i] == null && !reflectionsFailed) {
         try {
            NativeImage img = toNative(wet ? ReflectionMap.wet() : ReflectionMap.metal(), ReflectionMap.SIZE, ReflectionMap.SIZE);
            Identifier id = Identifier.fromNamespaceAndPath("vroidmodel", wet ? "reflections_wet" : "reflections_metal");
            REFLECTIONS[i] = register(id, img, null, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
         } catch (Exception e) {
            reflectionsFailed = true;
            VRoidModelClient.LOGGER.error("[vroidmodel] could not create the reflection texture", e);
         }
      }

      return REFLECTIONS[i];
   }

   /** Shared textures that stay for the whole session. */
   private static boolean permanent(Identifier id) {
      return id.equals(white) || id.equals(REFLECTIONS[0]) || id.equals(REFLECTIONS[1]);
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
                  for (int c : px) {
                     if (c >>> 24 < 64) {
                        g.images.get(img).coverage = new GltfModel.Coverage(px, dims[0][0], dims[0][1]);
                        break;
                     }
                  }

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
      if (++frame % 40L == 0L) {
         tidySkins();
      }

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
         SKINS.keySet().removeIf(k -> k.model == m);
      }
   }

   public static void releaseAll() {
      generation++;
      PALETTE_TEX.clear();
      PALETTES.clear();
      TINTS.clear();
      BAKED.clear();
      SKINS.clear();
      SHEETS.clear();
      IN_FLIGHT.clear();
      BY_MODEL.clear();

      TextureUploader.Ready r;
      while ((r = READY.poll()) != null) {
         r.image.close();
      }

      TextureManager tm = Minecraft.getInstance().getTextureManager();

      for (Identifier id : List.copyOf(registered.keySet())) {
         if (!permanent(id)) {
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
         public Object skinned(Object model, int material, ArmorSkin skin, boolean gray, int multiply, String scheme) {
            return TextureUploader.skinnedTexture(model, material, skin, gray, multiply, scheme);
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

   /** Drops painted textures nobody has worn for a while, and all of them when the resource packs change. */
   private static void tidySkins() {
      List<String> now = List.copyOf(Minecraft.getInstance().getResourcePackRepository().getSelectedIds());
      boolean changed = !now.equals(packs) && Minecraft.getInstance().gui.overlay() == null;
      if (changed) {
         packs = now;
         SHEETS.clear();
         PALETTES.clear();
         TINTS.clear();
      }

      if (changed || SKINS.size() > SKINS_KEPT) {
         TextureManager tm = Minecraft.getInstance().getTextureManager();
         SKINS.entrySet().removeIf(e -> {
            Skin s = e.getValue();
            if (!s.done || !changed && frame - s.used < SKIN_IDLE_FRAMES) {
               return false;
            }

            if (s.id != null) {
               free(tm, s.id);
               List<Identifier> ids = BY_MODEL.get(e.getKey().model);
               if (ids != null) {
                  ids.remove(s.id);
               }
            }

            return true;
         });
      }
   }

   private static Object skinnedTexture(Object model, int material, ArmorSkin skin, boolean gray, int multiply, String scheme) {
      if (!(model instanceof ArmorModel item)) {
         return null;
      }

      SkinKey key = new SkinKey(item, material, skin, gray, multiply, scheme);
      Skin cached = SKINS.get(key);
      if (cached != null) {
         cached.used = frame;
         return cached.done ? cached.id : PaletteMap.Source.PENDING;
      }

      Skin entry = new Skin();
      entry.used = frame;
      SKINS.put(key, entry);
      int img = item.imageForMaterial(material);
      byte[] data = img < 0 ? null : item.gltf.images.get(img).data;
      int gen = generation;
      WORKERS.execute(() -> {
         if (gen != generation) {
            return;
         }

         try {
            ArmorSheet armor = skin.armor() == null ? null : sheet(skin.armor());
            ArmorSheet trim = skin.trim() == null ? null : sheet(skin.trim());
            ArmorPainter.Result r = null;
            if (armor != null && skin.paint() || trim != null) {
               int[][] dims = new int[][]{{512, 512}};
               int[] orig;
               if (data != null) {
                  orig = decode(data, dims);
               } else {
                  orig = new int[512 * 512];
                  Arrays.fill(orig, -1);
               }

               int[] base = orig.clone();
               if (gray) {
                  grayscale(base);
               }

               int[] pal = scheme == null ? null : palette(scheme);
               if (pal != null) {
                  PaletteMap.apply(base, pal);
               } else {
                  multiply(base, multiply);
               }

               r = ArmorPainter.paint(orig, base, dims[0][0], dims[0][1], item, material, skin.slot(), armor, trim, skin.paint());
            }

            if (r != null) {
               READY.add(new TextureUploader.Ready(gen, "", toNative(r.px(), r.width(), r.height()), id -> {
                  entry.id = id;
                  entry.done = true;
               }, model));
               return;
            }
         } catch (Exception e) {
            VRoidModelClient.LOGGER.warn("[vroidmodel] painting armor on {} failed", item.textureNamespace(), e);
         }

         entry.done = true;
      });
      return PaletteMap.Source.PENDING;
   }

   private static void multiply(int[] px, int rgb) {
      if (rgb != -1) {
         int mr = rgb >> 16 & 0xFF;
         int mg = rgb >> 8 & 0xFF;
         int mb = rgb & 0xFF;

         for (int i = 0; i < px.length; i++) {
            int c = px[i];
            px[i] = c & 0xFF000000 | (c >> 16 & 0xFF) * mr / 255 << 16 | (c >> 8 & 0xFF) * mg / 255 << 8 | (c & 0xFF) * mb / 255;
         }
      }
   }

   /** Loads armor or trim layers written the way {@link ArmorSkin} describes. Null if none of the textures exist. */
   private static ArmorSheet sheet(String spec) {
      return SHEETS.computeIfAbsent(spec, k -> {
         String[] parts = k.split(";", -1);
         ArmorSheet.Layer main = layers(parts[0]);
         ArmorSheet.Layer legs = parts.length > 1 ? layers(parts[1]) : null;
         return main == null && legs == null ? Optional.empty() : Optional.of(new ArmorSheet(main, legs));
      }).orElse(null);
   }

   private static ArmorSheet.Layer layers(String spec) {
      ArmorSheet.Layer out = null;

      for (String one : spec.split("\\+")) {
         int hash = one.indexOf('#');
         int at = one.indexOf('@');
         int tint = hash < 0 ? -1 : Integer.parseInt(one.substring(hash + 1), 16);
         ArmorSheet.Layer l = one.isEmpty() ? null : layer(one.substring(0, hash >= 0 ? hash : (at >= 0 ? at : one.length())), at < 0 ? null : one.substring(at + 1));
         if (l != null) {
            out = ArmorSheet.Layer.over(out, l, tint);
         }
      }

      return out;
   }

   private static ArmorSheet.Layer layer(String texture, String palette) {
      Resource res = resource(texture);
      if (res == null) {
         return null;
      }

      try {
         ArmorSheet.Layer l = read(res);
         if (palette != null) {
            Identifier base = res.metadata()
               .getSection(PaletteMetadataSection.TYPE)
               .map(PaletteMetadataSection::basePalette)
               .orElse(Identifier.withDefaultNamespace("trim_base"));
            Resource from = resource(base.withPath(p -> "textures/palettes/" + p + ".png").toString());
            Resource to = resource(palette);
            if (from != null && to != null) {
               l.recolor(read(from), read(to));
            }
         }

         return l;
      } catch (IOException | RuntimeException e) {
         VRoidModelClient.LOGGER.warn("[vroidmodel] could not read {}: {}", texture, e.toString());
         return null;
      }
   }

   private static ArmorSheet.Layer read(Resource res) throws IOException {
      try (InputStream in = res.open()) {
         BufferedImage bi = Pixels.read(in.readAllBytes());
         int w = bi.getWidth();
         int h = bi.getHeight();
         return new ArmorSheet.Layer(bi.getRGB(0, 0, w, h, null, 0, w), w, h);
      }
   }

   private static Resource resource(String id) {
      Identifier parsed = Identifier.tryParse(id);
      return parsed == null ? null : Minecraft.getInstance().getResourceManager().getResource(parsed).orElse(null);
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

            multiply(px, multiply);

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
                  BufferedImage bi = Pixels.read(in.readAllBytes());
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
      return register(id, image, owner, RenderSystem.getSamplerCache().getRepeat(FilterMode.NEAREST));
   }

   private static Identifier register(Identifier id, NativeImage image, Object owner, GpuSampler sampler) {
      try (image) {
         TextureResources tex = TextureResources.from2dImage(id::toString, image, sampler);
         Minecraft.getInstance().getTextureManager().registerProvider(id, new ExternalTextureProvider(tex));
         registered.put(id, tex);
      }

      if (owner != null) {
         BY_MODEL.computeIfAbsent(owner, k -> new ArrayList<>()).add(id);
      }

      return id;
   }

   static int[] decode(byte[] data, int[][] dims) throws IOException {
      BufferedImage src = Pixels.read(data);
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

   private record SkinKey(ArmorModel model, int material, ArmorSkin skin, boolean gray, int multiply, String scheme) {
   }

   private static final class Skin {
      volatile Identifier id;
      volatile boolean done;
      long used;
   }

   private record Ready(int gen, String key, NativeImage image, Consumer<Identifier> store, Object owner) {
   }
}
