package net.vroidmodel.core;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.Map.Entry;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import net.vroidmodel.core.anim.AnimationLibrary;
import net.vroidmodel.core.anim.EmoteSet;
import net.vroidmodel.core.item.ArmorModel;
import net.vroidmodel.core.social.Persona;

public final class AvatarPack {
   public final String name;
   public final Path folder;
   public volatile ResourceSet dry;
   public volatile ResourceSet wet;
   public float targetHeight = 0.0F;
   public float scale = 1.0F;
   public boolean slotFallback = true;
   public String bodyMetallic;
   public float bodyGlow;
   public Persona.Spec persona;
   public final Map<String, String> armorMap = new LinkedHashMap<>();
   public final List<String> errors = new ArrayList<>();
   public AnimationLibrary animations;
   public AnimationLibrary zombieAnimations;
   public EmoteSet emotes = new EmoteSet();
   public List<String> variantIds = List.of();
   public boolean plainAvatar = true;
   public List<String> wetVariantIds = List.of();
   public Map<String, AnimationLibrary> mobOverridesShared = Map.of();
   public Map<String, AnimationLibrary> mobOverridesOwn = Map.of();
   private final Map<String, AnimationLibrary> mobAnimCache = new ConcurrentHashMap<>();
   private String avatarFile = "avatar.vrm";
   private Map<String, JsonObject> armorSettings = new HashMap<>();
   private boolean avatarFound;
   private boolean wetFolder;
   private volatile boolean loading;
   private volatile boolean wetLoading;
   private volatile boolean wetLoaded;
   public volatile long lastUsed = System.nanoTime();
   private static final ExecutorService LOADER = Executors.newSingleThreadExecutor(r -> {
      Thread t = new Thread(r, "vroidmodel-loader");
      t.setDaemon(true);
      t.setPriority(2);
      return t;
   });
   public static volatile Consumer<AvatarPack> ON_LOADED;
   public static volatile Consumer<List<TexturedModel>> ON_UNLOAD;
   private final Set<String> variantLoading = ConcurrentHashMap.newKeySet();

   private AvatarPack(String name, Path folder) {
      this.name = name;
      this.folder = folder;
   }

   public static AvatarPack load(String name, Path folder) {
      AvatarPack p = scan(name, folder);
      p.loadNow();
      p.loadWetNow();

      for (String v : p.variantIds) {
         p.dry.loadVariant(v);
      }

      if (p.wet != null) {
         for (String v : p.wetVariantIds) {
            p.wet.loadVariant(v);
         }
      }

      return p;
   }

   public String variantId(String id) {
      if (id != null && !id.isEmpty() && !id.equalsIgnoreCase("default")) {
         for (String v : this.variantIds) {
            if (v.equalsIgnoreCase(id)) {
               return v;
            }
         }

         return null;
      } else {
         return null;
      }
   }

   public AvatarModel variantModel(boolean wetSet, String id) {
      ResourceSet set = wetSet ? this.wet : this.dry;
      if (set == null) {
         return null;
      }

      if (id == null) {
         return set.avatar;
      }

      AvatarModel m = set.variantModels.get(id);
      if (m == null && set.variantFiles.containsKey(id) && !set.variantFailed.contains(id)) {
         String key = (wetSet ? "wet/" : "") + id;
         if (this.variantLoading.add(key)) {
            LOADER.execute(() -> {
               try {
                  int before = set.errors.size();
                  set.loadVariant(id);
                  if (set.errors.size() > before) {
                     for (String e : set.errors.subList(before, set.errors.size())) {
                        this.errors.add((wetSet ? "wet: " : "") + e);
                     }

                     Consumer<AvatarPack> cb = ON_LOADED;
                     if (cb != null) {
                        cb.accept(this);
                     }
                  }
               } finally {
                  this.variantLoading.remove(key);
               }
            });
         }

         return null;
      } else {
         return m;
      }
   }

   public boolean hasVariant(boolean wetSet, String id) {
      ResourceSet set = wetSet ? this.wet : this.dry;
      if (set == null) {
         return false;
      } else {
         return id == null ? set.avatar != null : set.variantFiles.containsKey(id);
      }
   }

   public AnimationLibrary animationsFor(String entityType, boolean zombie) {
      AnimationLibrary base = zombie && this.zombieAnimations != null ? this.zombieAnimations : this.animations;
      if (base != null && entityType != null && (!this.mobOverridesShared.isEmpty() || !this.mobOverridesOwn.isEmpty())) {
         AnimationLibrary shared = null;
         AnimationLibrary own = null;

         for (String k : mobFolderKeys(entityType)) {
            if (shared == null) {
               shared = this.mobOverridesShared.get(k);
            }

            if (own == null) {
               own = this.mobOverridesOwn.get(k);
            }
         }

         if (shared == null && own == null) {
            return base;
         }

         AnimationLibrary fs = shared;
         AnimationLibrary fo = own;
         return this.mobAnimCache.computeIfAbsent((zombie ? "z|" : "n|") + entityType, k -> {
            AnimationLibrary lib = base.copy();
            if (fs != null) {
               lib.putAll(fs);
            }

            if (fo != null) {
               lib.putAll(fo);
            }

            return lib;
         });
      } else {
         return base;
      }
   }

   public static List<String> mobFolderKeys(String entityType) {
      String t = entityType.toLowerCase(Locale.ROOT);
      int c = t.indexOf(58);
      return c < 0 ? List.of(t) : List.of(t.substring(0, c) + "__" + t.substring(c + 1).replace('/', '_'), t.substring(c + 1).replace('/', '_'));
   }

   public static AvatarPack scan(String name, Path folder) {
      List<String> errs = new ArrayList<>();
      JsonObject settings = new JsonObject();
      Path json = folder.resolve("avatar.json");
      if (Files.isRegularFile(json)) {
         try {
            String text = Files.readString(json, StandardCharsets.UTF_8);
            if (!text.isEmpty() && text.charAt(0) == '\ufeff') {
               text = text.substring(1);
            }

            settings = JsonParser.parseString(text).getAsJsonObject();
         } catch (Exception e) {
            errs.add(name + "/avatar.json: " + e.getMessage());
         }
      }

      Map<String, JsonObject> armorSettings = new HashMap<>();
      if (settings.has("armorSettings")) {
         for (Entry<String, JsonElement> e : settings.getAsJsonObject("armorSettings").entrySet()) {
            if (e.getValue().isJsonObject()) {
               armorSettings.put(e.getKey(), e.getValue().getAsJsonObject());
            }
         }
      }

      AvatarPack p = new AvatarPack(name, folder);
      p.errors.addAll(errs);
      p.armorSettings = armorSettings;
      p.avatarFile = settings.has("avatarFile") ? settings.get("avatarFile").getAsString() : "avatar.vrm";
      p.avatarFound = Files.isRegularFile(folder.resolve(p.avatarFile)) || hasModelFile(folder);
      p.wetFolder = Files.isDirectory(folder.resolve("wet"));
      Map<String, Path> vf = ResourceSet.variantFiles(folder, p.avatarFile);
      p.variantIds = List.copyOf(vf.keySet());
      p.plainAvatar = Files.isRegularFile(folder.resolve(p.avatarFile)) || countModelFiles(folder) > vf.size();
      if (p.wetFolder) {
         p.wetVariantIds = List.copyOf(ResourceSet.variantFiles(folder.resolve("wet"), p.avatarFile).keySet());
      }

      if (!p.avatarFound) {
         p.errors.add(name + ": no avatar model (put avatar.vrm in " + folder + ")");
      }

      if (settings.has("targetHeight")) {
         p.targetHeight = settings.get("targetHeight").getAsFloat();
      }

      if (settings.has("scale")) {
         p.scale = settings.get("scale").getAsFloat();
      }

      if (settings.has("metallic")) {
         JsonElement m = settings.get("metallic");
         if (m.isJsonPrimitive() && m.getAsJsonPrimitive().isBoolean()) {
            p.bodyMetallic = m.getAsBoolean() ? "#E6EBF0" : null;
         } else if (m.isJsonPrimitive()) {
            p.bodyMetallic = m.getAsString().trim();
         }
      }

      if (settings.has("persona") && settings.get("persona").isJsonObject()) {
         try {
            p.persona = (Persona.Spec)new Gson().fromJson(settings.get("persona"), Persona.Spec.class);
         } catch (Exception e) {
            p.errors.add(name + "/avatar.json persona: " + e.getMessage());
         }
      }

      if (settings.has("glow")) {
         p.bodyGlow = ArmorModel.glowValue(settings.get("glow"));
      }

      if (settings.has("useSlotFallbackFiles")) {
         p.slotFallback = settings.get("useSlotFallbackFiles").getAsBoolean();
      }

      if (settings.has("armor")) {
         for (Entry<String, JsonElement> e : settings.getAsJsonObject("armor").entrySet()) {
            p.armorMap.put(e.getKey(), e.getValue().getAsString());
         }
      }

      return p;
   }

   private static int countModelFiles(Path dir) {
      int n = 0;

      try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir, "*.{vrm,glb,VRM,GLB}")) {
         for (Path ignored : ds) {
            n++;
         }
      } catch (IOException var7) {
      }

      return n;
   }

   private static boolean hasModelFile(Path dir) {
      try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir, "*.{vrm,glb,VRM,GLB}")) {
         return ds.iterator().hasNext();
      } catch (IOException e) {
         return false;
      }
   }

   public boolean loaded() {
      return this.dry != null;
   }

   public void requestLoad() {
      if (this.dry == null && !this.loading && this.avatarFound) {
         this.loading = true;
         LOADER.execute(() -> {
            try {
               this.loadNow();
            } finally {
               this.loading = false;
            }
         });
      }
   }

   public void requestWetLoad() {
      if (!this.wetLoaded && !this.wetLoading && this.wetFolder) {
         this.wetLoading = true;
         LOADER.execute(() -> {
            try {
               this.loadWetNow();
            } finally {
               this.wetLoading = false;
            }
         });
      }
   }

   public boolean wetLoaded() {
      return this.wetLoaded || !this.wetFolder;
   }

   synchronized void loadNow() {
      if (this.dry == null) {
         ResourceSet d = ResourceSet.load(this.name, this.folder, this.avatarFile, this.armorSettings);
         this.errors.addAll(d.errors);
         if (d.avatar == null && this.avatarFound) {
            this.errors.add(this.name + ": the avatar model could not be loaded");
         }

         prepare(d);
         this.dry = d;
         Consumer<AvatarPack> cb = ON_LOADED;
         if (cb != null) {
            cb.accept(this);
         }
      }
   }

   synchronized void loadWetNow() {
      if (!this.wetLoaded) {
         if (this.wetFolder) {
            ResourceSet w = ResourceSet.load(this.name + "/wet", this.folder.resolve("wet"), this.avatarFile, this.armorSettings, false);

            for (String e : w.errors) {
               this.errors.add("wet: " + e);
            }

            prepare(w);
            this.wet = w;
         }

         this.wetLoaded = true;
      }
   }

   private static void prepare(ResourceSet set) {
      for (ArmorModel a : set.armor.values()) {
         a.trimFallbackMaterial();
         a.dropUnusedImages();
      }
   }

   public synchronized void unload() {
      if (this.dry != null || this.wet != null) {
         List<TexturedModel> models = this.models();
         this.dry = null;
         this.wet = null;
         this.wetLoaded = false;
         Consumer<List<TexturedModel>> cb = ON_UNLOAD;
         if (cb != null) {
            cb.accept(models);
         }
      }
   }

   public boolean usable() {
      ResourceSet d = this.dry;
      return d != null ? d.avatar != null : this.avatarFound;
   }

   public boolean hasVariants() {
      return !this.variantIds.isEmpty();
   }

   public boolean hasWet() {
      ResourceSet w = this.wet;
      return this.wetLoaded ? w != null && !w.isEmpty() : this.wetFolder;
   }

   public List<TexturedModel> models() {
      List<TexturedModel> out = new ArrayList<>();

      for (ResourceSet s : new ResourceSet[]{this.dry, this.wet}) {
         if (s != null) {
            if (s.avatar != null) {
               out.add(s.avatar);
            }

            for (AvatarModel v : s.variantModels.values()) {
               if (v != s.avatar) {
                  out.add(v);
               }
            }

            out.addAll(s.armor.values());
         }
      }

      return out;
   }
}
