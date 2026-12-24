package net.vroidmodel.core;

import com.google.gson.JsonObject;
import java.io.IOException;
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
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.vroidmodel.core.item.ArmorModel;

public final class ResourceSet {
   public static final int[] TIERS = new int[]{25, 50, 75};
   public final String label;
   public final AvatarModel avatar;
   public final Map<String, ArmorModel> armor = new LinkedHashMap<>();
   public final Map<String, ResourceSet.Entry> entries = new HashMap<>();
   public final List<String> errors = new ArrayList<>();
   public final Map<String, Path> variantFiles = new TreeMap<>();
   public final Map<String, AvatarModel> variantModels = new ConcurrentHashMap<>();
   public final Set<String> variantFailed = ConcurrentHashMap.newKeySet();
   public String defaultVariant;
   private static final Pattern TIER = Pattern.compile("^(.*?)@(25|50|75)$");
   private static final Pattern FLAG_PREFIX = Pattern.compile("^(?i)(transparent\\d{1,3}|t\\d{1,3}|hidehair|withhair|keephair|glowing|metallic)_(.+)$");

   private ResourceSet(String label, AvatarModel avatar) {
      this.label = label;
      this.avatar = avatar;
   }

   public static ResourceSet load(String label, Path dir, String avatarFile, Map<String, JsonObject> armorSettings) {
      return load(label, dir, avatarFile, armorSettings, true);
   }

   public static ResourceSet load(String label, Path dir, String avatarFile, Map<String, JsonObject> armorSettings, boolean variantAsDefault) {
      AvatarModel avatar = null;
      List<String> errs = new ArrayList<>();
      Map<String, Path> variantFiles = variantFiles(dir, avatarFile);
      Path av = dir.resolve(avatarFile);
      String defaultVariant = null;
      if (!Files.isRegularFile(av)) {
         Path any = null;
         Path exact = null;

         try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir, "*.{vrm,glb,VRM,GLB}")) {
            List<Path> roots = new ArrayList<>();

            for (Path p : ds) {
               roots.add(p);
            }

            roots.sort(null);

            for (Path p : roots) {
               if (!variantFiles.containsValue(p)) {
                  if (stripPrefix(p.getFileName().toString()).equalsIgnoreCase(avatarFile)) {
                     exact = p;
                     break;
                  }

                  if (any == null) {
                     any = p;
                  }
               }
            }
         } catch (IOException var39) {
         }

         if (exact != null) {
            av = exact;
         } else if (any != null) {
            av = any;
         } else if (variantAsDefault && !variantFiles.isEmpty()) {
            Map.Entry<String, Path> first = variantFiles.entrySet().iterator().next();
            defaultVariant = first.getKey();
            av = first.getValue();
         }
      }

      if (Files.isRegularFile(av)) {
         try {
            avatar = loadAvatar(av);
         } catch (Exception e) {
            errs.add(dir.getFileName() + "/" + av.getFileName() + ": " + e.getMessage());
         }
      }

      ResourceSet set = new ResourceSet(label, avatar);
      set.errors.addAll(errs);
      set.variantFiles.putAll(variantFiles);
      set.defaultVariant = defaultVariant;
      if (defaultVariant != null && avatar != null) {
         set.variantModels.put(defaultVariant, avatar);
      }

      for (String sub : new String[]{"armor", "items"}) {
         Path armorDir = dir.resolve(sub);
         if (Files.isDirectory(armorDir)) {
            List<Path> files = new ArrayList<>();

            try (DirectoryStream<Path> ds = Files.newDirectoryStream(armorDir)) {
               for (Path p : ds) {
                  files.add(p);
               }
            } catch (IOException e) {
               set.errors.add(sub + "/: " + e.getMessage());
            }

            files.sort(null);

            for (Path p : files) {
               String fn = p.getFileName().toString();
               if (Files.isDirectory(p)) {
                  List<Path> inner = new ArrayList<>();

                  try (DirectoryStream<Path> ds = Files.newDirectoryStream(p)) {
                     for (Path q : ds) {
                        if (Files.isRegularFile(q) && ArmorModel.isModelFile(q.getFileName().toString())) {
                           inner.add(q);
                        }
                     }
                  } catch (IOException e) {
                     set.errors.add(sub + "/" + fn + "/: " + e.getMessage());
                  }

                  inner.sort(null);
                  ResourceSet.Flags folderFlags = flags(fn);
                  String folderBase = stripPrefix(fn).toLowerCase(Locale.ROOT);

                  for (Path q : inner) {
                     String qn = q.getFileName().toString();
                     set.addFile(
                        sub,
                        q,
                        fn.toLowerCase(Locale.ROOT) + "/" + qn.toLowerCase(Locale.ROOT),
                        folderBase,
                        stem(stripPrefix(qn)),
                        armorSettings,
                        flags(qn).or(folderFlags)
                     );
                  }
               } else if (ArmorModel.isModelFile(fn)) {
                  ResourceSet.Flags fileFlags = flags(fn);
                  String stem = stem(stripPrefix(fn));
                  String rest = stem;
                  Matcher tm = TIER.matcher(rest);
                  if (tm.matches()) {
                     rest = tm.group(1);
                  }

                  String part = "";
                  int plus = rest.indexOf(43);
                  if (plus > 0) {
                     part = rest.substring(plus + 1);
                     rest = rest.substring(0, plus);
                     int t2 = part.indexOf(126);
                     if (t2 >= 0) {
                        rest = rest + part.substring(t2);
                        part = part.substring(0, t2);
                     }
                  }

                  int tilde = rest.indexOf(126);
                  String base = tilde >= 0 ? rest.substring(0, tilde) : rest;
                  String variantPart = tilde >= 0 ? rest.substring(tilde + 1) : "";
                  String withTier = variantPart + (part.isEmpty() ? "" : "+" + part) + (tm.matches() ? "@" + tm.group(2) : "");
                  set.addFile(sub, p, fn.toLowerCase(Locale.ROOT), base, withTier.isEmpty() ? "" : withTier, armorSettings, fileFlags);
               }
            }
         }
      }

      return set;
   }

   private void addFile(String sub, Path p, String key, String base, String variantStem, Map<String, JsonObject> armorSettings, ResourceSet.Flags fl) {
      String variant = variantStem;
      int tier = 0;
      Matcher tm = TIER.matcher(variant);
      if (tm.matches()) {
         variant = tm.group(1);
         tier = Integer.parseInt(tm.group(2));
      }

      String part = null;
      int plus = variant.indexOf(43);
      if (plus >= 0) {
         part = variant.substring(plus + 1).trim();
         variant = variant.substring(0, plus);
         if (part.isEmpty()) {
            part = null;
         }
      }

      if (variant.isEmpty()) {
         variant = "default";
      }

      try {
         JsonObject s = armorSettings == null ? null : settingsFor(armorSettings, key, base);
         ArmorModel a = ArmorModel.load(p, s);
         a.label = this.label;
         if (fl != null) {
            if (fl.opacity() != null && (s == null || !s.has("opacity"))) {
               a.opacity = fl.opacity();
            }

            if (fl.hideHair() && (s == null || !s.has("hideHair"))) {
               a.hideAvatarHair = true;
            }

            if (fl.keepHair() && (s == null || !s.has("keepHair"))) {
               a.keepHair = true;
            }

            if (fl.glowing() && (s == null || !s.has("glow"))) {
               a.glow = 1.0F;
               a.glowDefined = true;
            }

            if (fl.metallic() && (s == null || !s.has("metallic"))) {
               a.metallic = "#E6EBF0";
            }
         }

         if (this.armor.putIfAbsent(key, a) != null) {
            return;
         }

         ResourceSet.Entry e = this.entries.computeIfAbsent(base, ResourceSet.Entry::new);
         ResourceSet.Variant v = e.variants.computeIfAbsent(variant, ResourceSet.Variant::new);
         if (part != null) {
            v = v.parts.computeIfAbsent(part, ResourceSet.Variant::new);
         }

         if (tier == 0) {
            if (v.normal == null) {
               v.normal = a;
            }
         } else {
            v.damaged.putIfAbsent(tier, a);
         }
      } catch (Exception ex) {
         this.errors.add(sub + "/" + key + ": " + ex.getMessage());
      }
   }

   static AvatarModel loadAvatar(Path file) throws Exception {
      AvatarModel m = AvatarModel.load(file);
      ResourceSet.Flags f = flags(file.getFileName().toString());
      if (f.opacity() != null) {
         m.opacity = f.opacity();
      }

      if (f.glowing()) {
         m.glow = 1.0F;
      }

      if (f.metallic()) {
         m.metallic = "#E6EBF0";
      }

      return m;
   }

   public static Map<String, Path> variantFiles(Path dir, String avatarFile) {
      Map<String, Path> out = new TreeMap<>();
      String base = stem(stripPrefix(avatarFile)) + "~";
      if (!Files.isDirectory(dir)) {
         return out;
      }

      List<Path> files = new ArrayList<>();

      try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir, "*.{vrm,glb,VRM,GLB}")) {
         for (Path p : ds) {
            if (Files.isRegularFile(p)) {
               files.add(p);
            }
         }
      } catch (IOException var10) {
      }

      files.sort(null);

      for (Path p : files) {
         String st = stem(stripPrefix(p.getFileName().toString()));
         if (st.startsWith(base) && st.length() > base.length()) {
            out.putIfAbsent(st.substring(base.length()), p);
         }
      }

      return out;
   }

   public AvatarModel loadVariant(String id) {
      if (id == null) {
         return this.avatar;
      }

      AvatarModel m = this.variantModels.get(id);
      if (m != null) {
         return m;
      }

      Path f = this.variantFiles.get(id);
      if (f != null && !this.variantFailed.contains(id)) {
         try {
            m = loadAvatar(f);
            this.variantModels.put(id, m);
            return m;
         } catch (Exception e) {
            this.variantFailed.add(id);
            this.errors.add(this.label + "/" + f.getFileName() + ": " + e.getMessage());
            return null;
         }
      } else {
         return null;
      }
   }

   public static ResourceSet.Flags flags(String fileName) {
      Float op = null;
      boolean hide = false;
      boolean keep = false;
      boolean glow = false;
      boolean metal = false;
      String n = fileName;

      for (int guard = 0; guard < 8; guard++) {
         Matcher m = FLAG_PREFIX.matcher(n);
         if (!m.matches()) {
            break;
         }

         String f = m.group(1).toLowerCase(Locale.ROOT);
         switch (f) {
            case "hidehair":
               hide = true;
               break;
            case "withhair":
            case "keephair":
               keep = true;
               break;
            case "glowing":
               glow = true;
               break;
            case "metallic":
               metal = true;
               break;
            default:
               int pct = Math.min(95, Integer.parseInt(f.replaceAll("\\D", "")));
               op = 1.0F - pct / 100.0F;
         }

         n = m.group(2);
      }

      return new ResourceSet.Flags(op, hide, keep, glow, metal);
   }

   public static String stripPrefix(String fileName) {
      String n = fileName;

      for (int guard = 0; guard < 8; guard++) {
         Matcher m = FLAG_PREFIX.matcher(n);
         if (!m.matches()) {
            break;
         }

         n = m.group(2);
      }

      return n;
   }

   public static Float prefixOpacity(String fileName) {
      return flags(fileName).opacity();
   }

   static String stem(String fileName) {
      String n = fileName.toLowerCase(Locale.ROOT);
      int dot = n.lastIndexOf(46);
      return dot > 0 ? n.substring(0, dot) : n;
   }

   private static JsonObject settingsFor(Map<String, JsonObject> settings, String key, String base) {
      String file = key.contains("/") ? key.substring(key.lastIndexOf(47) + 1) : key;
      JsonObject byBase = null;

      for (Map.Entry<String, JsonObject> e : settings.entrySet()) {
         String k = e.getKey().toLowerCase(Locale.ROOT);
         if (!k.equals(key) && !(k + ".vrm").equals(key) && !(k + ".glb").equals(key)) {
            if (!k.equals(file) && !(k + ".vrm").equals(file) && !(k + ".glb").equals(file)) {
               if (k.equals(base) || k.equals(base + ".vrm") || k.equals(base + ".glb")) {
                  byBase = e.getValue();
               }
               continue;
            }

            return e.getValue();
         }

         return e.getValue();
      }

      return byBase;
   }

   public boolean isEmpty() {
      return this.avatar == null && this.armor.isEmpty() && this.variantFiles.isEmpty();
   }

   static List<String> candidates(String itemId, Map<String, String> explicit) {
      List<String> out = new ArrayList<>();
      if (explicit != null) {
         String f = explicit.get(itemId);
         if (f == null && itemId.startsWith("minecraft:")) {
            f = explicit.get(itemId.substring(10));
         }

         if (f != null) {
            out.add(stem(f));
         }
      }

      String ns = "minecraft";
      String path = itemId;
      int c = itemId.indexOf(58);
      if (c >= 0) {
         ns = itemId.substring(0, c);
         path = itemId.substring(c + 1);
      }

      path = path.replace('/', '_').toLowerCase(Locale.ROOT);
      out.add((ns + "__" + path).toLowerCase(Locale.ROOT));
      out.add(path);
      return out;
   }

   public ResourceSet.Resolved resolve(
      String itemId, Map<String, String> explicit, String slot, boolean slotFallback, long seed, float durability, String preferVariant
   ) {
      for (String base : candidates(itemId, explicit)) {
         ResourceSet.Resolved r = this.resolveBase(base, seed, durability, preferVariant, false);
         if (r != null) {
            return r;
         }
      }

      return slotFallback && slot != null ? this.resolveBase("_" + slot, seed, durability, preferVariant, true) : null;
   }

   public ResourceSet.Resolved resolveEmpty(String slot, long seed, String preferVariant) {
      return this.resolveBase("empty_" + slot, seed, -1.0F, preferVariant, false);
   }

   public ResourceSet.Resolved resolveBase(String base, long seed, float durability, String preferVariant) {
      return this.resolveBase(base, seed, durability, preferVariant, false);
   }

   private ResourceSet.Resolved resolveBase(String base, long seed, float durability, String preferVariant, boolean fallback) {
      ResourceSet.Entry e = this.entries.get(base);
      if (e == null) {
         return null;
      }

      ResourceSet.Variant v = e.pick(seed, preferVariant);
      if (v == null) {
         return null;
      }

      ArmorModel m = v.forDurability(durability);
      List<ArmorModel> parts = v.partsFor(durability);
      if (m == null) {
         if (parts.isEmpty()) {
            return null;
         }

         m = parts.remove(0);
      }

      return new ResourceSet.Resolved(m, keyOf(this, m), v.id, fallback, e.variants.size(), List.copyOf(parts));
   }

   public ArmorModel find(String itemId, Map<String, String> explicit, String slot, boolean slotFallback) {
      ResourceSet.Resolved r = this.resolve(itemId, explicit, slot, slotFallback, 0L, -1.0F, "default");
      return r == null ? null : r.model();
   }

   public static String keyOf(ResourceSet set, ArmorModel item) {
      for (Map.Entry<String, ArmorModel> e : set.armor.entrySet()) {
         if (e.getValue() == item) {
            return e.getKey();
         }
      }

      return null;
   }

   public static final class Entry {
      public final String base;
      public final Map<String, ResourceSet.Variant> variants = new TreeMap<>();

      Entry(String base) {
         this.base = base;
      }

      public List<ResourceSet.Variant> list() {
         return new ArrayList<>(this.variants.values());
      }

      public ResourceSet.Variant pick(long seed, String preferId) {
         if (preferId != null && this.variants.containsKey(preferId)) {
            return this.variants.get(preferId);
         }

         List<ResourceSet.Variant> l = this.list();
         return l.isEmpty() ? null : l.get((int)Math.floorMod((long)seed, (long)l.size()));
      }
   }

   public record Flags(Float opacity, boolean hideHair, boolean keepHair, boolean glowing, boolean metallic) {
      public static final ResourceSet.Flags NONE = new ResourceSet.Flags(null, false, false, false, false);

      public ResourceSet.Flags or(ResourceSet.Flags outer) {
         return outer == null
            ? this
            : new ResourceSet.Flags(
               this.opacity != null ? this.opacity : outer.opacity,
               this.hideHair || outer.hideHair,
               this.keepHair || outer.keepHair,
               this.glowing || outer.glowing,
               this.metallic || outer.metallic
            );
      }
   }

   public record Resolved(ArmorModel model, String key, String variant, boolean fallback, int variantCount, List<ArmorModel> parts) {
      public Resolved(ArmorModel model, String key, String variant, boolean fallback, int variantCount) {
         this(model, key, variant, fallback, variantCount, List.of());
      }

      public List<ArmorModel> all() {
         List<ArmorModel> l = new ArrayList<>(1 + this.parts.size());
         l.add(this.model);
         l.addAll(this.parts);
         return l;
      }
   }

   public static final class Variant {
      public final String id;
      public ArmorModel normal;
      public final Map<Integer, ArmorModel> damaged = new TreeMap<>();
      public final Map<String, ResourceSet.Variant> parts = new TreeMap<>();

      Variant(String id) {
         this.id = id;
      }

      public List<ArmorModel> partsFor(float durability) {
         List<ArmorModel> out = new ArrayList<>();

         for (ResourceSet.Variant p : this.parts.values()) {
            ArmorModel m = p.forDurability(durability);
            if (m != null) {
               out.add(m);
            }
         }

         return out;
      }

      public ArmorModel forDurability(float durability) {
         if (durability >= 0.0F) {
            for (int t : ResourceSet.TIERS) {
               if (durability * 100.0F < t) {
                  for (int u : ResourceSet.TIERS) {
                     if (u >= t && this.damaged.containsKey(u)) {
                        return this.damaged.get(u);
                     }
                  }
                  break;
               }
            }
         }

         if (this.normal != null) {
            return this.normal;
         }

         ArmorModel best = null;

         for (ArmorModel m : this.damaged.values()) {
            best = m;
         }

         return best;
      }
   }
}
