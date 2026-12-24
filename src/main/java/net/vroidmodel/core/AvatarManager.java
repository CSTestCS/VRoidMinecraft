package net.vroidmodel.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.Map.Entry;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Pattern;
import net.vroidmodel.config.ModConfig;
import net.vroidmodel.core.anim.AnimationLibrary;
import net.vroidmodel.core.item.ArmorModel;
import net.vroidmodel.core.item.ArmorSkin;
import net.vroidmodel.core.wet.WetnessTracker;

public final class AvatarManager {
   public static final String[] SLOTS = new String[]{"head", "chest", "legs", "feet"};
   private ModConfig config = new ModConfig();
   private final Map<String, AvatarPack> packs = new LinkedHashMap<>();
   private final Map<UUID, AvatarManager.PlayerState> players = new HashMap<>();
   private UUID self;
   private int generation;
   private List<AvatarPack> poolCache;
   private int poolKey;
   private static final AvatarManager.Choice NONE = new AvatarManager.Choice(null, null);
   private final Map<String, Optional<ModConfig.RandomMob>> ruleCache = new ConcurrentHashMap<>();
   private int ruleCacheKey;
   private WorldMobStore world = WorldMobStore.memory();
   public volatile Runnable onLegacyMigrated;
   private WorldMobStore unsorted;
   private static final Map<String, String> PIECE_PREFIX = Map.of(
      "leather",
      "leather",
      "chainmail",
      "chainmail",
      "iron",
      "iron",
      "copper",
      "copper",
      "gold",
      "golden",
      "diamond",
      "diamond",
      "netherite",
      "netherite",
      "turtle",
      "turtle"
   );
   private static final Map<String, String> ASSET_OF = Map.of(
      "leather",
      "leather",
      "chainmail",
      "chainmail",
      "iron",
      "iron",
      "copper",
      "copper",
      "gold",
      "gold",
      "diamond",
      "diamond",
      "netherite",
      "netherite",
      "turtle",
      "turtle_scute"
   );
   private static final Map<String, String> PIECE_OF_SLOT = Map.of("head", "helmet", "chest", "chestplate", "legs", "leggings", "feet", "boots");

   public synchronized void install(ModConfig config, List<AvatarPack> loaded) {
      this.generation++;
      this.config = config;
      this.packs.clear();

      for (AvatarPack p : loaded) {
         this.packs.put(p.name.toLowerCase(Locale.ROOT), p);
      }

      for (AvatarManager.PlayerState s : this.players.values()) {
         s.dry = s.wet = s.last = null;
         s.dryModel = s.wetModel = null;
         s.packName = null;
      }
   }

   public ModConfig config() {
      return this.config;
   }

   public synchronized List<AvatarPack> packs() {
      return new ArrayList<>(this.packs.values());
   }

   public synchronized AvatarPack pack(String name) {
      return name == null ? null : this.packs.get(name.toLowerCase(Locale.ROOT));
   }

   public void setSelf(UUID self) {
      this.self = self;
   }

   public synchronized AvatarManager.PlayerState state(UUID id) {
      return this.players.computeIfAbsent(id, AvatarManager.PlayerState::new);
   }

   public synchronized List<AvatarManager.PlayerState> states() {
      return new ArrayList<>(this.players.values());
   }

   public synchronized int prune(double maxAgeSeconds) {
      long now = System.nanoTime();
      int before = this.players.size();
      this.players.values().removeIf(s -> !s.id.equals(this.self) && (now - s.lastSeen) / 1.0E9 > maxAgeSeconds);
      return before - this.players.size();
   }

   public static long mix(UUID id, long salt) {
      long z = id.getMostSignificantBits() * -7046029254386353131L ^ id.getLeastSignificantBits() ^ salt * -4658895280553007687L;
      z = (z ^ z >>> 30) * -4658895280553007687L;
      z = (z ^ z >>> 27) * -7723592293110705685L;
      return z ^ z >>> 31;
   }

   public synchronized List<AvatarPack> randomPool() {
      int usableHash = 1;

      for (AvatarPack p : this.packs.values()) {
         usableHash = usableHash * 31 + (p.usable() ? 1 : 0);
      }

      int key = Objects.hash(this.generation, this.config.randomAvatarPool, usableHash, System.identityHashCode(this.config));
      if (this.poolCache != null && key == this.poolKey) {
         return this.poolCache;
      }

      List<AvatarPack> out = this.buildRandomPool();
      this.poolCache = List.copyOf(out);
      this.poolKey = key;
      return this.poolCache;
   }

   private List<AvatarPack> buildRandomPool() {
      List<AvatarPack> out = new ArrayList<>();
      if (this.config.randomAvatarPool != null) {
         for (String n : this.config.randomAvatarPool) {
            AvatarPack p = this.pack(n);
            if (p != null && p.usable() && !out.contains(p)) {
               out.add(p);
            }
         }
      }

      if (out.isEmpty()) {
         for (AvatarPack p : this.packs.values()) {
            if (p.usable()) {
               out.add(p);
            }
         }
      }

      return out;
   }

   public synchronized String randomAvatar(UUID id, long salt) {
      List<AvatarPack> pool = this.randomPool();
      return pool.isEmpty() ? null : pool.get((int)Math.floorMod((long)mix(id, salt), (long)pool.size())).name;
   }

   private String usableName(String name) {
      AvatarPack p = this.pack(name);
      return p != null && p.usable() ? p.name : null;
   }

   public synchronized String avatarFor(UUID id) {
      return this.choosePlayer(id).avatar();
   }

   private AvatarManager.Choice choosePlayer(UUID id) {
      if (!this.config.enabled) {
         return NONE;
      }

      ModConfig.Assignment a = this.config.players.get(id.toString());
      if (a != null && a.avatar != null && !a.avatar.isEmpty()) {
         if (a.avatar.equalsIgnoreCase("none") || a.avatar.equalsIgnoreCase("vanilla")) {
            return NONE;
         } else {
            return a.avatar.equalsIgnoreCase("random")
               ? new AvatarManager.Choice(this.randomAvatar(id, 1347174745L), a.variant != null ? a.variant : this.randomSpec())
               : new AvatarManager.Choice(this.usableName(a.avatar), a.variant);
         }
      } else if (id.equals(this.self)) {
         String n = this.usableName(this.config.selfAvatar);
         if (n != null) {
            return new AvatarManager.Choice(n, null);
         }

         for (AvatarPack q : this.packs.values()) {
            if (q.usable()) {
               return new AvatarManager.Choice(q.name, null);
            }
         }

         return NONE;
      } else {
         if (this.config.randomizeUnassignedPlayers) {
            String r = this.randomAvatar(id, 1347174745L);
            if (r != null) {
               return new AvatarManager.Choice(r, this.randomSpec());
            }
         }

         return new AvatarManager.Choice(this.usableName(this.config.defaultOtherAvatar), null);
      }
   }

   private String randomSpec() {
      return this.config.randomVariants ? "random" : null;
   }

   public synchronized String variantFor(UUID id, AvatarManager.Subject subject) {
      AvatarManager.Choice c = this.choose(id, subject);
      return resolveVariant(this.pack(c.avatar()), id, c.variant());
   }

   private AvatarManager.Choice choose(UUID id, AvatarManager.Subject subject) {
      return subject != null && !subject.player() ? this.chooseMob(id, subject.type()) : this.choosePlayer(id);
   }

   static String resolveVariant(AvatarPack pack, UUID id, String spec) {
      if (pack == null || spec == null || spec.isEmpty() || !pack.hasVariants()) {
         return null;
      }

      if (spec.equalsIgnoreCase("random")) {
         List<String> choices = new ArrayList<>();
         if (pack.plainAvatar) {
            choices.add(null);
         }

         choices.addAll(pack.variantIds);
         return choices.get((int)Math.floorMod((long)mix(id, 1447121481L), (long)choices.size()));
      } else {
         return pack.variantId(spec);
      }
   }

   public boolean isZombieType(String type) {
      return type != null && this.config.mobs != null && this.config.mobs.zombieTypes != null && this.config.mobs.zombieTypes.containsKey(type);
   }

   public boolean zombieStyle(String type) {
      if (this.isZombieType(type)) {
         return true;
      }

      ModConfig.RandomMob r = this.randomMobRule(type);
      return r != null && r.zombieStyle;
   }

   public ModConfig.RandomMob randomMobRule(String type) {
      if (type != null && this.config.mobs != null && this.config.mobs.randomMobs != null && !this.config.mobs.randomMobs.isEmpty()) {
         int key = Objects.hash(System.identityHashCode(this.config), ModConfig.revision(), this.config.mobs.randomMobs.size());
         if (key != this.ruleCacheKey) {
            this.ruleCache.clear();
            this.ruleCacheKey = key;
         }

         return this.ruleCache.computeIfAbsent(type, t -> Optional.ofNullable(matchRule(this.config.mobs.randomMobs, t))).orElse(null);
      } else {
         return null;
      }
   }

   static ModConfig.RandomMob matchRule(Map<String, ModConfig.RandomMob> rules, String type) {
      String t = type.toLowerCase(Locale.ROOT);
      ModConfig.RandomMob best = null;
      int bestScore = -1;

      for (Entry<String, ModConfig.RandomMob> e : rules.entrySet()) {
         if (e.getValue() != null) {
            String k = e.getKey().trim().toLowerCase(Locale.ROOT);
            if (k.equals(t)) {
               return e.getValue();
            }

            if (!k.contains("*")) {
               if (!k.contains(":") && t.equals("minecraft:" + k)) {
                  return e.getValue();
               }
            } else if (globMatches(k, t)) {
               int score = k.replace("*", "").length();
               if (score > bestScore) {
                  bestScore = score;
                  best = e.getValue();
               }
            }
         }
      }

      return best;
   }

   static boolean globMatches(String pattern, String text) {
      String[] parts = pattern.split("\\*", -1);
      StringBuilder re = new StringBuilder();

      for (int i = 0; i < parts.length; i++) {
         if (i > 0) {
            re.append(".*");
         }

         if (!parts[i].isEmpty()) {
            re.append(Pattern.quote(parts[i]));
         }
      }

      return text.matches(re.toString());
   }

   public boolean zombieRoll(UUID id) {
      return roll(id, this.config.mobs.zombieChance, 1515146562L);
   }

   private static boolean roll(UUID id, float chance, long salt) {
      if (chance <= 0.0F) {
         return false;
      }

      if (chance >= 1.0F) {
         return true;
      }

      double u = (mix(id, salt) >>> 11) / 9.007199E15F;
      return u < chance;
   }

   public synchronized void setWorld(WorldMobStore store) {
      this.world = store != null ? store : WorldMobStore.memory();

      for (AvatarManager.PlayerState s : this.players.values()) {
         if (!s.subject.player()) {
            s.packName = null;
         }
      }

      this.generation++;
   }

   public synchronized WorldMobStore world() {
      return this.world;
   }

   public synchronized void setUnsorted(WorldMobStore store) {
      this.unsorted = store;
   }

   public synchronized int moveLegacyMobs(WorldMobStore holding) {
      Map<String, ModConfig.MobAssignment> legacy = this.config.mobs.assigned;
      this.unsorted = holding;
      if (legacy != null && !legacy.isEmpty()) {
         for (Entry<String, ModConfig.MobAssignment> e : legacy.entrySet()) {
            holding.putQuiet(e.getKey(), e.getValue());
         }

         holding.save();
         int n = legacy.size();
         this.config.mobs.assigned = null;
         return n;
      } else {
         this.config.mobs.assigned = null;
         return 0;
      }
   }

   private ModConfig.MobAssignment mobAssignment(String uuid) {
      ModConfig.MobAssignment a = this.world.get(uuid);
      if (a == null && this.unsorted != null && this.unsorted != this.world) {
         a = this.unsorted.get(uuid);
         if (a != null) {
            this.world.put(uuid, a);
            this.unsorted.remove(uuid);
         }
      }

      Map<String, ModConfig.MobAssignment> legacy = this.config.mobs.assigned;
      if (a == null && legacy != null && !legacy.isEmpty()) {
         a = legacy.remove(uuid);
         if (a != null) {
            this.world.put(uuid, a);
            if (legacy.isEmpty()) {
               this.config.mobs.assigned = null;
            }

            Runnable cb = this.onLegacyMigrated;
            if (cb != null) {
               cb.run();
            }
         }
      }

      return a;
   }

   public synchronized String avatarForMob(UUID id, String type) {
      return this.chooseMob(id, type).avatar();
   }

   private AvatarManager.Choice chooseMob(UUID id, String type) {
      if (this.config.enabled && this.config.mobs != null && this.config.mobs.enabled) {
         ModConfig.MobAssignment a = this.mobAssignment(id.toString());
         if (a == null || a.avatar == null || a.avatar.isEmpty()) {
            ModConfig.RandomMob rule = this.randomMobRule(type);
            if (this.isZombieType(type)) {
               boolean hit = rule != null ? roll(id, rule.chance, 1515146562L) : this.zombieRoll(id);
               return hit ? new AvatarManager.Choice(this.randomAvatar(id, 1515146561L), this.randomSpec()) : NONE;
            } else {
               return rule != null && roll(id, rule.chance, 1380861005L)
                  ? new AvatarManager.Choice(this.randomAvatar(id, 1380860993L), this.randomSpec())
                  : NONE;
            }
         } else if (!a.avatar.equalsIgnoreCase("none") && !a.avatar.equalsIgnoreCase("vanilla")) {
            String v = a.variant != null ? a.variant : this.randomSpec();
            return a.avatar.equalsIgnoreCase("random")
               ? new AvatarManager.Choice(this.randomAvatar(id, 1297039921L), v)
               : new AvatarManager.Choice(this.usableName(a.avatar), v);
         } else {
            return NONE;
         }
      } else {
         return NONE;
      }
   }

   public synchronized boolean randomByType(UUID id, String type) {
      if (this.isZombieType(type)) {
         ModConfig.RandomMob rule = this.randomMobRule(type);
         return rule != null ? roll(id, rule.chance, 1515146562L) : this.zombieRoll(id);
      } else {
         ModConfig.RandomMob rule = this.randomMobRule(type);
         return rule != null && roll(id, rule.chance, 1380861005L);
      }
   }

   public String avatarFor(UUID id, AvatarManager.Subject subject) {
      return subject != null && !subject.player() ? this.avatarForMob(id, subject.type()) : this.avatarFor(id);
   }

   public synchronized String assignMob(UUID id, String type, String avatar) {
      return this.assignMob(id, type, avatar, null);
   }

   public synchronized String assignMob(UUID id, String type, String avatar, String variant) {
      String chosen;
      if (avatar.equalsIgnoreCase("none") || avatar.equalsIgnoreCase("vanilla")) {
         chosen = "none";
      } else if (avatar.equalsIgnoreCase("random")) {
         List<AvatarPack> pool = this.randomPool();
         if (pool.isEmpty()) {
            return null;
         }

         chosen = pool.get(ThreadLocalRandom.current().nextInt(pool.size())).name;
      } else {
         chosen = this.usableName(avatar);
         if (chosen == null) {
            return null;
         }
      }

      this.mobAssignment(id.toString());
      this.world.put(id.toString(), new ModConfig.MobAssignment(type, chosen, variant));
      AvatarManager.PlayerState s = this.players.get(id);
      if (s != null) {
         s.packName = null;
      }

      this.generation++;
      return chosen;
   }

   public synchronized boolean clearMob(UUID id) {
      boolean had = this.mobAssignment(id.toString()) != null;
      this.world.remove(id.toString());
      this.generation++;
      return had;
   }

   public float mobSizeFor(String type) {
      ModConfig.RandomMob r = this.randomMobRule(type);
      return r != null && r.scale > 0.0F ? r.scale : 1.0F;
   }

   public int tintFor(AvatarManager.Subject subject) {
      if (subject != null && !subject.player() && this.config.mobs != null) {
         ModConfig.RandomMob rule = this.randomMobRule(subject.type());
         String hex = rule != null && rule.tint != null && !rule.tint.isBlank() ? rule.tint : this.config.mobs.zombieTypes.get(subject.type());
         if (hex == null) {
            hex = this.config.mobs.otherMobTint;
         }

         return parseHex(hex);
      } else {
         return -1;
      }
   }

   public boolean wetVariantAvailable(AvatarPack p) {
      return this.config.wetVariantEnabled && p != null && p.hasWet();
   }

   public synchronized boolean showingWet(UUID id) {
      AvatarManager.PlayerState s = this.players.get(id);
      if (s == null) {
         return false;
      }

      AvatarPack p = this.pack(this.avatarFor(id, s.subject));
      return s.wetness.isWet() && this.wetVariantAvailable(p);
   }

   public AvatarRuntime select(UUID id, String playerName, List<AvatarManager.Worn> worn) {
      return this.select(id, playerName, worn, AvatarManager.Subject.PLAYER);
   }

   public synchronized AvatarRuntime select(UUID id, String displayName, List<AvatarManager.Worn> worn, AvatarManager.Subject subject) {
      if (subject == null) {
         subject = AvatarManager.Subject.PLAYER;
      }

      AvatarManager.Choice choice = this.choose(id, subject);
      String name = choice.avatar();
      if (name == null) {
         return null;
      }

      AvatarPack pack = this.pack(name);
      if (pack == null) {
         return null;
      }

      AvatarManager.PlayerState s = this.state(id);
      s.lastSeen = System.nanoTime();
      s.subject = subject;
      if (displayName != null) {
         s.name = displayName;
      }

      pack.lastUsed = s.lastSeen;
      if (!pack.loaded()) {
         pack.requestLoad();
         return null;
      }

      if (pack.dry.avatar == null) {
         return null;
      }

      String variant = resolveVariant(pack, id, choice.variant());
      AvatarModel dryModel = pack.variantModel(false, variant);
      if (dryModel == null) {
         if (variant != null && !pack.dry.variantFailed.contains(variant)) {
            if (name.equals(s.packName) && s.last != null) {
               return s.last;
            }

            return null;
         }

         variant = null;
         dryModel = pack.dry.avatar;
      }

      boolean zombie = !subject.player() && this.zombieStyle(subject.type());
      if (!name.equals(s.packName) || zombie != s.zombie || s.dry == null || s.dryModel != dryModel) {
         s.packName = name;
         s.zombie = zombie;
         s.variant = variant;
         s.dryModel = dryModel;
         s.dry = this.newRuntime(pack, dryModel, zombie, subject);
         s.wet = null;
         s.wetModel = null;
         s.last = null;
      }

      boolean wetNow = s.wetness.isWet();
      boolean useWet = wetNow && this.wetVariantAvailable(pack);
      if (useWet && !pack.wetLoaded()) {
         pack.requestWetLoad();
         useWet = false;
      }

      if (useWet && s.wet == null && pack.wet != null) {
         AvatarModel wm = pack.variantModel(true, variant);
         if (wm != null) {
            s.wet = this.newRuntime(pack, wm, zombie, subject);
            s.wetModel = wm;
         }
      }

      AvatarRuntime rt = useWet && s.wet != null ? s.wet : s.dry;
      rt.setStyle(this.config.fitArmorToAvatar, this.config.armorFitClearance / 100.0F);
      Object key = Arrays.asList(
         name, variant, zombie, useWet, wetNow, List.copyOf(worn), subject, ModConfig.revision(), this.generation, this.lookFingerprint()
      );
      if (rt == s.last && key.equals(s.lastKey)) {
         return rt;
      }

      s.lastKey = key;
      List<ArmorModel> items = new ArrayList<>(4);
      Map<ArmorModel, Integer> dyes = new HashMap<>();
      Map<ArmorModel, Integer> metals = new HashMap<>();
      Map<ArmorModel, String> palettes = new HashMap<>();
      Map<ArmorModel, Integer> trims = new HashMap<>();
      Map<ArmorModel, ArmorSkin> skins = new HashMap<>();
      Map<ArmorModel, Float> opacities = new HashMap<>();
      Map<ArmorModel, Float> glows = new HashMap<>();
      Map<ArmorModel, Float> shines = new HashMap<>();
      s.resolved.clear();
      Set<String> filled = new HashSet<>();

      for (AvatarManager.Worn w : worn) {
         filled.add(w.slot());
         AvatarManager.Pick pk = this.resolve(pack, id, w, useWet);
         if (pk == null) {
            s.resolved.add(w.slot() + ": " + w.itemId() + " -> no model");
         } else {
            ArmorModel item = pk.res.model();
            s.resolved
               .add(
                  w.slot()
                     + ": "
                     + w.itemId()
                     + " -> "
                     + (pk.wet ? "wet/" : "")
                     + "armor/"
                     + pk.res.key()
                     + (pk.res.variantCount() > 1 ? " (variation " + pk.res.variant() + " of " + pk.res.variantCount() + ")" : "")
                     + (w.durability() >= 0.0F && w.durability() < 0.75F ? String.format(" [durability %d%%]", Math.round(w.durability() * 100.0F)) : "")
                     + (pk.viaLike ? " (like " + pk.look.material() + ")" : "")
                     + (
                        pk.res.fallback()
                           ? " (slot fallback"
                              + (pk.look.material() != null && pk.look.definition() != null ? ", like " + pk.look.material() : "")
                              + (
                                 w.palette() != null && this.config.fallbackArmorColors
                                    ? ", " + (pk.look.likePalette() != null ? pk.look.likePalette() : w.palette()) + " colours)"
                                    : ")"
                              )
                           : ""
                     )
                     + (pk.look.defined() ? "" : " [undefined: /vroid armor]")
               );
            if (!pk.res.parts().isEmpty()) {
               StringBuilder pn = new StringBuilder();
               ResourceSet set = pk.wet ? pack.wet : pack.dry;

               for (ArmorModel part : pk.res.parts()) {
                  pn.append(pn.length() == 0 ? "" : ", ").append("armor/").append(ResourceSet.keyOf(set, part));
               }

               s.resolved.add("   + " + pn);
            }

            for (ArmorModel piece : pk.res.all()) {
               AvatarManager.Look look = pk.look;
               if (items.contains(piece)) {
                  float op2 = this.opacityFor(piece, look);
                  if (op2 < 0.999F && op2 < opacities.getOrDefault(piece, 1.0F)) {
                     opacities.put(piece, op2);
                  }

                  float gl2 = piece.glowDefined ? piece.glow : look.glow();
                  if (gl2 > glows.getOrDefault(piece, 0.0F)) {
                     glows.put(piece, gl2);
                  }
               } else {
                  items.add(piece);
                  dyes.put(piece, w.dye());
                  int metal = this.metalTint(piece, look);
                  if (metal != -1) {
                     metals.put(piece, metal);
                     shines.put(piece, this.shineLevel(piece, look) * this.config.metallicArmor.strength);
                  }

                  String pal = look.likePalette() != null ? look.likePalette() : w.palette();
                  if (pk.res.fallback() && this.config.fallbackArmorColors && pal != null) {
                     palettes.put(piece, pal);
                  }

                  if (w.trim() != -1 && this.config.armorTrims) {
                     trims.put(piece, w.trim());
                  }

                  ArmorSkin skin = this.skinFor(w, look, pk.res.fallback());
                  if (!skin.isEmpty()) {
                     skins.put(piece, skin);
                  }

                  float op = this.opacityFor(piece, look);
                  if (op < 0.999F) {
                     opacities.put(piece, op);
                  }

                  float gl = piece.glowDefined ? piece.glow : look.glow();
                  if (gl > 0.0F) {
                     glows.put(piece, gl);
                  }
               }
            }
         }
      }

      if (subject.wool() != -1 && this.config.mobs.sheepWool) {
         AvatarManager.Pick wool = this.woolItem(pack, id, useWet);
         if (wool != null && !items.contains(wool.res.model())) {
            ArmorModel m = wool.res.model();
            items.add(m);
            dyes.put(m, subject.wool() & 16777215);
            if (m.glow > 0.0F) {
               glows.put(m, m.glow);
            }

            s.resolved.add(String.format("wool #%06X -> %sarmor/%s", subject.wool() & 16777215, wool.wet ? "wet/" : "", wool.res.key()));
         }
      }

      for (String slot : SLOTS) {
         if (!filled.contains(slot)) {
            long seed = mix(id, ("empty:" + slot).hashCode());
            ResourceSet.Resolved r = null;
            boolean wet = false;
            ResourceSet.Resolved dryR = pack.dry.resolveEmpty(slot, seed, null);
            if (useWet && pack.wet != null) {
               r = pack.wet.resolveEmpty(slot, seed, dryR != null ? dryR.variant() : null);
               wet = r != null;
            }

            if (r == null) {
               r = dryR;
            }

            if (r != null && !items.contains(r.model())) {
               items.add(r.model());
               if (r.model().glow > 0.0F) {
                  glows.put(r.model(), r.model().glow);
               }

               s.resolved.add(slot + ": (empty) -> " + (wet ? "wet/" : "") + "armor/" + r.key());
            }
         }
      }

      rt.setEquipment(items);
      rt.setDyes(dyes);
      rt.setMetals(metals, shines, this.config.metallicArmor.strength);
      ModConfig.RandomMob rule = subject.player() ? null : this.randomMobRule(subject.type());
      AvatarModel body = rt.avatar;
      String bodyMetal = rule != null && rule.metallic != null && !rule.metallic.isBlank()
         ? rule.metallic
         : (body.metallic != null ? body.metallic : pack.bodyMetallic);
      int bm = bodyMetal != null && !bodyMetal.equalsIgnoreCase("none") ? parseHex(bodyMetal) : -1;
      if (bodyMetal != null && bm == -1 && (bodyMetal.equalsIgnoreCase("true") || bodyMetal.isBlank())) {
         bm = parseHex("#E6EBF0");
      }

      rt.setBodyMetal(bm, this.config.metallicArmor.strength);
      float bodyGlow = Math.max(rule != null ? rule.glow : 0.0F, Math.max(body.glow, pack.bodyGlow));
      rt.setGlows(glows, Math.max(0.0F, Math.min(1.0F, bodyGlow)));
      if (wetNow && this.config.wetShine != null && this.config.wetShine.enabled) {
         int c = parseHex(this.config.wetShine.color);
         rt.setWetShine(c != -1 ? c : 16777215, this.config.wetShine.strength);
      }

      rt.setPalettes(palettes);
      rt.setTrims(trims);
      rt.setSkins(skins);
      rt.setOpacities(opacities);
      rt.setBodyTint(this.tintFor(subject));
      if (rt != s.last) {
         rt.resetPhysics();
         s.last = rt;
      }

      return rt;
   }

   private AvatarRuntime newRuntime(AvatarPack pack, AvatarModel model, boolean zombie, AvatarManager.Subject subject) {
      AvatarRuntime r = new AvatarRuntime(model, this.config.physics);
      AnimationLibrary lib = subject != null && !subject.player()
         ? pack.animationsFor(subject.type(), zombie)
         : (zombie && pack.zombieAnimations != null ? pack.zombieAnimations : pack.animations);
      r.autoBlink = this.config.autoBlink;
      r.setExpressionNames(this.config.expressions.names);
      if (this.config.animationClips && lib != null) {
         r.setAnimations(lib);
         if (r.controller() != null) {
            r.controller().setSpeeds(this.config.animationSpeeds);
         }
      }

      return r;
   }

   public synchronized int unloadUnused(double idleSeconds) {
      if (idleSeconds <= 0.0) {
         return 0;
      }

      long now = System.nanoTime();
      int n = 0;

      for (AvatarPack p : this.packs.values()) {
         if (p.loaded() && !((now - p.lastUsed) / 1.0E9 < idleSeconds)) {
            for (AvatarManager.PlayerState s : this.players.values()) {
               if (p.name.equals(s.packName)) {
                  s.dry = s.wet = s.last = null;
                  s.dryModel = s.wetModel = null;
                  s.packName = null;
                  s.lastKey = null;
               }
            }

            p.unload();
            n++;
         }
      }

      return n;
   }

   private AvatarManager.Pick woolItem(AvatarPack pack, UUID id, boolean useWet) {
      List<String> bases = new ArrayList<>();

      for (String b : pack.dry.entries.keySet()) {
         if (b.startsWith("wool")) {
            bases.add(b);
         }
      }

      if (bases.isEmpty()) {
         for (String b : pack.dry.entries.keySet()) {
            if (!b.startsWith("empty_")) {
               bases.add(b);
            }
         }
      }

      if (bases.isEmpty()) {
         return null;
      }

      Collections.sort(bases);
      long seed = mix(id, 1464815436L);
      String base = bases.get((int)Math.floorMod((long)seed, (long)bases.size()));
      ResourceSet.Resolved dryR = pack.dry.resolveBase(base, seed >>> 7, -1.0F, null);
      if (useWet && pack.wet != null) {
         ResourceSet.Resolved wetR = pack.wet.resolveBase(base, seed >>> 7, -1.0F, dryR != null ? dryR.variant() : null);
         if (wetR != null) {
            return new AvatarManager.Pick(wetR, true);
         }
      }

      return dryR == null ? null : new AvatarManager.Pick(dryR, false);
   }

   public synchronized String describeModel(UUID id, AvatarManager.Worn w) {
      AvatarManager.PlayerState st = this.players.get(id);
      String name = this.avatarFor(id, st != null ? st.subject : AvatarManager.Subject.PLAYER);
      AvatarPack pack = this.pack(name);
      if (pack == null) {
         return "no avatar";
      }

      if (!pack.loaded()) {
         return "avatar loading";
      }

      AvatarManager.Pick pk = this.resolve(pack, id, w, false);
      if (pk == null) {
         return "no model (vanilla armor isn't drawn on avatars)";
      }

      StringBuilder parts = new StringBuilder();

      for (ArmorModel part : pk.res.parts()) {
         parts.append(" + armor/").append(ResourceSet.keyOf(pack.dry, part));
      }

      return "armor/" + pk.res.key() + parts + (pk.viaLike ? " (the " + pk.look.material() + " model)" : "") + (pk.res.fallback() ? " (slot fallback)" : "");
   }

   private ArmorSkin skinFor(AvatarManager.Worn w, AvatarManager.Look look, boolean fallback) {
      String armor = look.likePalette() != null ? bothLayers(look.likePalette()) : w.armorLayers();
      boolean paint = fallback && armor != null && this.config.fallbackArmorColors && this.config.paintsFallbackArmor();
      return new ArmorSkin(w.slot(), armor, this.config.armorTrims ? w.trimLayers() : null, paint);
   }

   private static String bothLayers(String texture) {
      return texture.replace("/humanoid_leggings/", "/humanoid/") + ";" + texture.replace("/humanoid/", "/humanoid_leggings/");
   }

   private AvatarManager.Pick resolve(AvatarPack pack, UUID id, AvatarManager.Worn w, boolean useWet) {
      AvatarManager.Look look = this.lookFor(w);
      long seed = mix(id, (w.slot() + "|" + w.itemId()).hashCode());
      Object[] dry = chain(pack.dry, pack, w, look, seed, null);
      ResourceSet.Resolved dryR = dry == null ? null : (ResourceSet.Resolved)dry[0];
      if (useWet && pack.wet != null) {
         Object[] wet = chain(pack.wet, pack, w, look, seed, dryR != null ? dryR.variant() : null);
         if (wet != null && (dry == null || (Integer)wet[1] <= (Integer)dry[1])) {
            return new AvatarManager.Pick((ResourceSet.Resolved)wet[0], true, (Integer)wet[1] == 1, look);
         }
      }

      return dry == null ? null : new AvatarManager.Pick(dryR, false, (Integer)dry[1] == 1, look);
   }

   private static Object[] chain(ResourceSet set, AvatarPack pack, AvatarManager.Worn w, AvatarManager.Look look, long seed, String prefer) {
      ResourceSet.Resolved r = set.resolve(w.itemId(), pack.armorMap, w.slot(), false, seed, w.durability(), prefer);
      if (r != null) {
         return new Object[]{r, 0};
      }

      if (look.likeItem() != null) {
         r = set.resolve(look.likeItem(), pack.armorMap, w.slot(), false, seed, w.durability(), prefer);
         if (r != null) {
            return new Object[]{r, 1};
         }
      }

      if (pack.slotFallback) {
         r = set.resolve(w.itemId(), pack.armorMap, w.slot(), true, seed, w.durability(), prefer);
         if (r != null) {
            return new Object[]{r, 2};
         }
      }

      return null;
   }

   private static int armorLookHash(ModConfig c) {
      int h = c.guessModdedArmorLooks ? 1 : 0;
      if (c.armorMaterials != null) {
         for (Entry<String, ModConfig.ArmorLook> e : c.armorMaterials.entrySet()) {
            ModConfig.ArmorLook l = e.getValue();
            h = h * 31 + Objects.hash(e.getKey(), l.shine, l.shineColor, l.transparency, l.glow);
         }
      }

      if (c.armorDefinitions != null) {
         for (Entry<String, ModConfig.ArmorDefinition> e : c.armorDefinitions.entrySet()) {
            ModConfig.ArmorDefinition d = e.getValue();
            h = h * 31 + Objects.hash(e.getKey(), d.like, d.shine, d.shineColor, d.transparency, d.glow);
         }
      }

      return h;
   }

   private int lookFingerprint() {
      ModConfig c = this.config;
      return Objects.hash(
         System.identityHashCode(c),
         c.fallbackArmorColors,
         c.fallbackArmorColorMode,
         c.armorTrims,
         c.mobs.sheepWool,
         c.mobs.otherMobTint,
         c.mobs.zombieTypes,
         c.randomVariants,
         c.mobs.randomMobs.size(),
         c.mobs.matchMobSize,
         c.wetShine.enabled,
         c.wetShine.strength,
         c.wetShine.color,
         c.metallicArmor.enabled,
         c.metallicArmor.strength,
         armorLookHash(c)
      );
   }

   public static String vanillaPiece(String material, String slot) {
      String pre = PIECE_PREFIX.get(material);
      String piece = PIECE_OF_SLOT.get(slot);
      if (pre == null || piece == null) {
         return null;
      } else {
         return material.equals("turtle") && !slot.equals("head") ? null : "minecraft:" + pre + "_" + piece;
      }
   }

   public ModConfig.ArmorDefinition definitionFor(String itemId) {
      if (this.config.armorDefinitions != null && itemId != null) {
         ModConfig.ArmorDefinition d = this.config.armorDefinitions.get(itemId);
         if (d == null && itemId.startsWith("minecraft:")) {
            d = this.config.armorDefinitions.get(itemId.substring(10));
         }

         if (d == null && !itemId.contains(":")) {
            d = this.config.armorDefinitions.get("minecraft:" + itemId);
         }

         return d;
      } else {
         return null;
      }
   }

   public static boolean isVanilla(String itemId) {
      return isVanillaItem(itemId);
   }

   static boolean isVanillaItem(String itemId) {
      return itemId != null && (itemId.startsWith("minecraft:") || !itemId.contains(":"));
   }

   String ownMaterial(AvatarManager.Worn w) {
      Map<String, ModConfig.ArmorLook> mats = this.config.armorMaterials;
      if (mats != null && !mats.isEmpty()) {
         boolean vanilla = isVanillaItem(w.itemId());
         if (vanilla && w.material() != null && w.material().startsWith("minecraft:")) {
            String k = ModConfig.materialKey(w.material().substring(10));
            if (mats.containsKey(k)) {
               return k;
            }
         }

         if (!vanilla && !this.config.guessModdedArmorLooks) {
            return null;
         }

         String path = w.itemId().contains(":") ? w.itemId().substring(w.itemId().indexOf(58) + 1) : w.itemId();
         path = path.toLowerCase(Locale.ROOT);
         String best = null;

         for (String k : mats.keySet()) {
            String kk = k.toLowerCase(Locale.ROOT);
            if (!kk.isEmpty() && path.contains(kk) && (best == null || kk.length() > best.length())) {
               best = k;
            }
         }

         return best;
      } else {
         return null;
      }
   }

   public String baseMaterial(AvatarManager.Worn w) {
      if (w.baseItem() != null && this.config.armorMaterials != null) {
         String k = null;
         if (w.material() != null && w.material().startsWith("minecraft:")) {
            k = ModConfig.materialKey(w.material().substring(10));
         }

         if (k == null || !this.config.armorMaterials.containsKey(k)) {
            String p = w.baseItem().contains(":") ? w.baseItem().substring(w.baseItem().indexOf(58) + 1) : w.baseItem();
            int u = p.indexOf(95);
            k = u > 0 ? ModConfig.materialKey(p.substring(0, u)) : null;
         }

         return k != null && this.config.armorMaterials.containsKey(k) ? k : null;
      } else {
         return null;
      }
   }

   public AvatarManager.Look lookFor(AvatarManager.Worn w) {
      ModConfig.ArmorDefinition def = this.definitionFor(w.itemId());
      boolean built = false;
      String mat;
      if (def != null) {
         mat = def.like != null && !def.like.equalsIgnoreCase("default") ? ModConfig.materialKey(def.like) : null;
      } else {
         mat = this.ownMaterial(w);
         String base = this.baseMaterial(w);
         if (mat == null && base != null && !base.equals("leather")) {
            mat = base;
            built = true;
         }
      }

      ModConfig.ArmorLook base = mat != null && this.config.armorMaterials != null ? this.config.armorMaterials.get(mat) : null;
      float shine = def != null && def.shine != null ? def.shine : (base != null ? base.shine : 0.0F);
      String col = def != null && def.shineColor != null && !def.shineColor.isBlank() ? def.shineColor : (base != null ? base.shineColor : null);
      float tr = def != null && def.transparency != null ? def.transparency : (base != null ? base.transparency : 0.0F);
      float glow = def != null && def.glow != null ? def.glow : (base != null ? base.glow : 0.0F);
      int c = parseHex(col);
      String likeItem = null;
      String likePalette = null;
      if ((def != null || built) && mat != null) {
         likeItem = vanillaPiece(mat, w.slot());
         String asset = ASSET_OF.get(mat);
         if (asset != null && !mat.equals("leather")) {
            likePalette = "minecraft:textures/entity/equipment/" + ("legs".equals(w.slot()) ? "humanoid_leggings" : "humanoid") + "/" + asset + ".png";
         }
      }

      boolean defined = def != null || isVanillaItem(w.itemId());
      return new AvatarManager.Look(
         mat,
         defined,
         def,
         Math.max(0.0F, Math.min(5.0F, shine)),
         c != -1 ? c : 16777215,
         1.0F - Math.max(0.0F, Math.min(95.0F, tr)) / 100.0F,
         Math.max(0.0F, Math.min(1.0F, glow)),
         likeItem,
         likePalette
      );
   }

   private static String slotOfItem(String itemId) {
      String p = itemId.toLowerCase(Locale.ROOT);
      if (p.contains("helmet") || p.contains("cap") || p.contains("hood") || p.contains("hat")) {
         return "head";
      } else if (p.contains("leggings") || p.contains("pants")) {
         return "legs";
      } else {
         return p.contains("boots") ? "feet" : "chest";
      }
   }

   public float opacityFor(ArmorModel item, String itemId) {
      return this.opacityFor(item, this.lookFor(new AvatarManager.Worn(itemId, slotOfItem(itemId))));
   }

   float opacityFor(ArmorModel item, AvatarManager.Look look) {
      return item.opacity != null ? Math.max(0.05F, Math.min(1.0F, item.opacity)) : Math.max(0.05F, Math.min(1.0F, look.opacity()));
   }

   public int metalTint(ArmorModel item, String itemId) {
      return this.metalTint(item, this.lookFor(new AvatarManager.Worn(itemId, slotOfItem(itemId))));
   }

   int metalTint(ArmorModel item, AvatarManager.Look look) {
      if (item.metallic != null) {
         if (item.metallic.equalsIgnoreCase("none") || item.metallic.equalsIgnoreCase("false")) {
            return -1;
         }

         int c = parseHex(item.metallic);
         if (c != -1) {
            return c;
         }
      }

      ModConfig.Metallic cfg = this.config.metallicArmor;
      return cfg != null && cfg.enabled && !(look.shine() <= 0.0F) ? look.shineColor() : -1;
   }

   float shineLevel(ArmorModel item, AvatarManager.Look look) {
      return look.shine() > 0.0F ? look.shine() : 1.0F;
   }

   static int parseHex(String s) {
      if (s == null) {
         return -1;
      }

      String h = s.trim();
      if (h.startsWith("#")) {
         h = h.substring(1);
      }

      if (h.startsWith("0x") || h.startsWith("0X")) {
         h = h.substring(2);
      }

      if (h.length() != 6) {
         return -1;
      }

      try {
         return Integer.parseInt(h, 16);
      } catch (NumberFormatException e) {
         return -1;
      }
   }

   public synchronized List<String> describe(UUID id, List<AvatarManager.Worn> worn) {
      List<String> out = new ArrayList<>();
      AvatarManager.PlayerState s = this.players.get(id);
      AvatarManager.Subject subject = s != null ? s.subject : AvatarManager.Subject.PLAYER;
      String name = this.avatarFor(id, subject);
      if (name == null) {
         out.add("no avatar assigned");
         return out;
      }

      AvatarPack pack = this.pack(name);
      if (!pack.loaded()) {
         out.add("avatar " + pack.name + " (loading...)");
         return out;
      }

      boolean useWet = this.showingWet(id);
      out.add(
         "avatar "
            + pack.name
            + (s != null && s.variant != null ? " variant " + s.variant : (pack.hasVariants() ? " (default model)" : ""))
            + (useWet ? " (wet)" : "")
            + (s != null && s.zombie ? " (zombie)" : "")
      );
      if (s != null && !s.resolved.isEmpty()) {
         out.addAll(s.resolved);
      } else {
         for (AvatarManager.Worn w : worn) {
            String path = w.itemId().contains(":") ? w.itemId().substring(w.itemId().indexOf(58) + 1) : w.itemId();
            String ns = w.itemId().contains(":") ? w.itemId().substring(0, w.itemId().indexOf(58)) : "minecraft";
            out.add(
               w.slot()
                  + ": "
                  + w.itemId()
                  + " -> no model (looked for armor/"
                  + ns
                  + "__"
                  + path
                  + ".vrm, armor/"
                  + path
                  + ".vrm"
                  + (pack.slotFallback ? ", armor/_" + w.slot() + ".vrm" : "")
                  + ")"
            );
         }
      }

      if (s != null && s.last != null) {
         out.addAll(s.last.bindReports());
      }

      return out;
   }

   public synchronized List<TexturedModel> loadedModels() {
      List<TexturedModel> out = new ArrayList<>();

      for (AvatarPack p : this.packs.values()) {
         out.addAll(p.models());
      }

      return out;
   }

   public record Choice(String avatar, String variant) {
   }

   public record Look(
      String material,
      boolean defined,
      ModConfig.ArmorDefinition definition,
      float shine,
      int shineColor,
      float opacity,
      float glow,
      String likeItem,
      String likePalette
   ) {
   }

   private record Pick(ResourceSet.Resolved res, boolean wet, boolean viaLike, AvatarManager.Look look) {
      Pick(ResourceSet.Resolved res, boolean wet) {
         this(res, wet, false, null);
      }
   }

   public static final class PlayerState {
      public final UUID id;
      public String name = "";
      final WetnessTracker wetness = new WetnessTracker();
      String packName;
      boolean zombie;
      AvatarManager.Subject subject = AvatarManager.Subject.PLAYER;
      long lastSeen = System.nanoTime();
      AvatarRuntime dry;
      AvatarRuntime wet;
      AvatarRuntime last;
      AvatarModel dryModel;
      AvatarModel wetModel;
      String variant;
      Object lastKey;
      final List<String> resolved = new ArrayList<>();

      PlayerState(UUID id) {
         this.id = id;
      }

      public WetnessTracker wetness() {
         return this.wetness;
      }

      public AvatarRuntime lastRuntime() {
         return this.last;
      }

      public AvatarManager.Subject subject() {
         return this.subject;
      }

      public boolean isZombie() {
         return this.zombie;
      }

      public String variant() {
         return this.variant;
      }
   }

   public record Subject(boolean player, String type, int wool) {
      public static final AvatarManager.Subject PLAYER = new AvatarManager.Subject(true, "minecraft:player", -1);

      public static AvatarManager.Subject mob(String type) {
         return new AvatarManager.Subject(false, type == null ? "" : type, -1);
      }

      public AvatarManager.Subject withWool(int rgb) {
         return new AvatarManager.Subject(this.player, this.type, rgb);
      }
   }

   /**
    * @param armorLayers the item's armor textures and
    * @param trimLayers  its trim's, both written as {@link ArmorSkin} describes, or null
    */
   public record Worn(
      String itemId,
      String slot,
      int dye,
      float durability,
      String palette,
      int trim,
      String material,
      String baseItem,
      String armorLayers,
      String trimLayers
   ) {
      public Worn(String itemId, String slot, int dye, float durability, String palette, int trim, String material, String baseItem) {
         this(itemId, slot, dye, durability, palette, trim, material, baseItem, null, null);
      }

      public Worn(String itemId, String slot, int dye, float durability, String palette, int trim, String material) {
         this(itemId, slot, dye, durability, palette, trim, material, null);
      }

      public Worn(String itemId, String slot, int dye, float durability, String palette, int trim) {
         this(itemId, slot, dye, durability, palette, trim, null);
      }

      public Worn(String itemId, String slot, int dye, float durability, String palette) {
         this(itemId, slot, dye, durability, palette, -1);
      }

      public Worn(String itemId, String slot, int dye) {
         this(itemId, slot, dye, -1.0F, null);
      }

      public Worn(String itemId, String slot) {
         this(itemId, slot, -1);
      }
   }
}
