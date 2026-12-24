package net.vroidmodel.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Map.Entry;
import net.vroidmodel.core.AvatarRuntime;
import net.vroidmodel.core.anim.AnimationSpeeds;
import net.vroidmodel.core.anim.SocketSettings;
import net.vroidmodel.core.physics.PhysicsSettings;

public final class ModConfig {
   private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
   public boolean enabled = true;
   public List<String> avatars = new ArrayList<>();
   public String selfAvatar = "";
   public String defaultOtherAvatar = "";
   public boolean randomizeUnassignedPlayers = false;
   public List<String> randomAvatarPool = new ArrayList<>();
   public boolean randomVariants = true;
   public ModConfig.Mobs mobs = new ModConfig.Mobs();
   public ModConfig.Wind wind = new ModConfig.Wind();
   public boolean fitArmorToAvatar = true;
   public float armorFitClearance = 3.0F;
   public ModConfig.Social social = new ModConfig.Social();
   public Map<String, Boolean> emoteLoop = new LinkedHashMap<>();
   public List<String> groundedEmotes = new ArrayList<>(
      List.of("sit", "seated", "lie", "lying", "lay", "laying", "sleep", "rest", "kneel", "nap", "crouch", "squat", "floor", "ground")
   );
   public Map<String, Float> translucentArmor;
   public Map<String, ModConfig.ArmorLook> armorMaterials = defaultArmorMaterials();
   public static final float MAX_SHINE = 5.0F;
   public static final List<String> VANILLA_ARMOR = List.of("leather", "chainmail", "iron", "copper", "gold", "diamond", "netherite", "turtle");
   public Map<String, ModConfig.ArmorDefinition> armorDefinitions = new LinkedHashMap<>();
   public boolean guessModdedArmorLooks = false;
   public ModConfig.Performance performance = new ModConfig.Performance();
   public ModConfig.WetShine wetShine = new ModConfig.WetShine();
   public boolean fallbackArmorColors = true;
   /** "texture" paints the Minecraft armor onto the model, "tint" and "recolor" only take over its colours. */
   public String fallbackArmorColorMode = "texture";
   public boolean armorTrims = true;
   public Map<String, ModConfig.Assignment> players = new LinkedHashMap<>();
   public float scale = 1.0F;
   public boolean animationClips = true;
   public AnimationSpeeds animationSpeeds = new AnimationSpeeds();
   public float thirdPersonDistance = 4.0F;
   public ModConfig.FirstPerson firstPerson = new ModConfig.FirstPerson();
   public boolean smoothNormals = true;
   public float smoothingAngle = 120.0F;
   public ModConfig.Metallic metallicArmor = new ModConfig.Metallic();
   public boolean autoBlink = true;
   public boolean wetVariantEnabled = false;
   public int dryingTimeSeconds = 120;
   public int configVersion = 3;
   static final int CURRENT_VERSION = 3;
   public int lightSourceRadius = 4;
   public float lightSourceDryingMultiplier = 4.0F;
   public boolean heldLightSourcesCount = true;
   public boolean instantDryInNether = true;
   public ModConfig.Expressions expressions = new ModConfig.Expressions();
   public PhysicsSettings physics = new PhysicsSettings();
   public SocketSettings heldItems = new SocketSettings();
   public transient String loadError;
   private static volatile int REVISION;

   public boolean loops(String emoteName, boolean fileDefault) {
      if (emoteName == null) {
         return fileDefault;
      }

      Boolean b = this.emoteLoop.get(emoteName.toLowerCase(Locale.ROOT));
      return b != null ? b : fileDefault;
   }

   public boolean grounded(String emoteName) {
      if (emoteName == null) {
         return false;
      }

      String n = " " + emoteName.toLowerCase(Locale.ROOT).replace('_', ' ').replace('-', ' ') + " ";

      for (String w : this.groundedEmotes) {
         if (w != null && !w.isBlank() && n.contains(" " + w.toLowerCase(Locale.ROOT).trim())) {
            return true;
         }
      }

      return false;
   }

   public static Map<String, ModConfig.ArmorLook> defaultArmorMaterials() {
      Map<String, ModConfig.ArmorLook> m = new LinkedHashMap<>();
      m.put("leather", new ModConfig.ArmorLook(0.0F, "#FFFFFF", 0.0F, 0.0F));
      m.put("chainmail", new ModConfig.ArmorLook(0.0F, "#D0D6DC", 30.0F, 0.0F));
      m.put("iron", new ModConfig.ArmorLook(1.0F, "#E6EBF0", 0.0F, 0.0F));
      m.put("copper", new ModConfig.ArmorLook(1.0F, "#F0A27A", 0.0F, 0.0F));
      m.put("gold", new ModConfig.ArmorLook(1.0F, "#FFE27A", 0.0F, 0.0F));
      m.put("diamond", new ModConfig.ArmorLook(1.0F, "#B8FFF8", 35.0F, 0.0F));
      m.put("netherite", new ModConfig.ArmorLook(0.0F, "#9A8F94", 0.0F, 0.0F));
      m.put("turtle", new ModConfig.ArmorLook(0.0F, "#9BE8A0", 0.0F, 0.0F));
      return m;
   }

   public static Map<String, Float> defaultTranslucentArmor() {
      Map<String, Float> m = new LinkedHashMap<>();
      m.put("diamond", 0.65F);
      m.put("chainmail", 0.7F);
      return m;
   }

   public static ModConfig load(Path file) {
      try {
         if (Files.isRegularFile(file)) {
            String text = Files.readString(file, StandardCharsets.UTF_8);
            if (!text.isEmpty() && text.charAt(0) == '\ufeff') {
               text = text.substring(1);
            }

            ModConfig c = (ModConfig)GSON.fromJson(text, ModConfig.class);
            if (c != null) {
               try {
                  JsonObject root = JsonParser.parseString(text).getAsJsonObject();
                  if (!root.has("armorMaterials")) {
                     c.migrateArmorLooks();
                  }

                  if (!root.has("configVersion")) {
                     c.configVersion = 1;
                  }
               } catch (Exception var4) {
               }

               if (c.configVersion < 2 && c.dryingTimeSeconds == 480) {
                  c.dryingTimeSeconds = 120;
               }

               if (c.configVersion < 3 && "tint".equalsIgnoreCase(c.fallbackArmorColorMode)) {
                  // "tint" was the old default, so it's in every config file; "texture" replaces it.
                  c.fallbackArmorColorMode = "texture";
               }

               c.configVersion = CURRENT_VERSION;
               c.fillDefaults();
               c.save(file);
               return c;
            }
         }
      } catch (Exception e) {
         System.err.println("[vroidmodel] Failed to read " + file + ": " + e);
         ModConfig c = new ModConfig();
         c.loadError = "config.json has an error and was ignored (defaults used): " + e.getMessage();
         return c;
      }

      ModConfig c = new ModConfig();
      c.save(file);
      return c;
   }

   /** Whether armor without a model of its own gets the Minecraft armor painted on. */
   public boolean paintsFallbackArmor() {
      return !"tint".equalsIgnoreCase(this.fallbackArmorColorMode) && !"recolor".equalsIgnoreCase(this.fallbackArmorColorMode);
   }

   void migrateArmorLooks() {
      Map<String, ModConfig.ArmorLook> m = defaultArmorMaterials();
      if (this.metallicArmor != null && this.metallicArmor.materials != null) {
         for (ModConfig.ArmorLook l : m.values()) {
            l.shine = 0.0F;
         }

         for (Entry<String, String> e : this.metallicArmor.materials.entrySet()) {
            String k = materialKey(e.getKey());
            ModConfig.ArmorLook l = m.computeIfAbsent(k, x -> new ModConfig.ArmorLook());
            l.shine = 1.0F;
            if (e.getValue() != null && !e.getValue().isBlank()) {
               l.shineColor = e.getValue();
            }
         }
      }

      if (this.translucentArmor != null) {
         for (ModConfig.ArmorLook l : m.values()) {
            l.transparency = 0.0F;
         }

         for (Entry<String, Float> e : this.translucentArmor.entrySet()) {
            if (e.getValue() != null) {
               ModConfig.ArmorLook l = m.computeIfAbsent(materialKey(e.getKey()), x -> new ModConfig.ArmorLook());
               l.transparency = Math.max(0.0F, Math.min(95.0F, Math.round((1.0F - e.getValue()) * 1000.0F) / 10.0F));
            }
         }
      }

      this.armorMaterials = m;
      this.translucentArmor = null;
      if (this.metallicArmor != null) {
         this.metallicArmor.materials = null;
      }
   }

   public static String materialKey(String s) {
      String k = s == null ? "" : s.trim().toLowerCase(Locale.ROOT);
      if (k.equals("golden")) {
         return "gold";
      } else if (k.equals("turtle_scute") || k.equals("scute")) {
         return "turtle";
      } else {
         return k.equals("chain") ? "chainmail" : k;
      }
   }

   private void fillDefaults() {
      if (this.avatars == null) {
         this.avatars = new ArrayList<>();
      }

      if (this.players == null) {
         this.players = new LinkedHashMap<>();
      }

      if (this.selfAvatar == null) {
         this.selfAvatar = "";
      }

      if (this.defaultOtherAvatar == null) {
         this.defaultOtherAvatar = "";
      }

      if (this.physics == null) {
         this.physics = new PhysicsSettings();
      }

      if (this.expressions == null) {
         this.expressions = new ModConfig.Expressions();
      }

      if (this.expressions.priority == null || this.expressions.priority.isEmpty()) {
         this.expressions.priority = new ArrayList<>(List.of("sad", "closed", "angry", "smiling"));
      }

      this.expressions.priority.replaceAll(r -> !r.equalsIgnoreCase("happy") && !r.equalsIgnoreCase("smile") ? r : "smiling");
      if (this.expressions.happySaturation != null) {
         this.expressions.smilingSaturation = this.expressions.happySaturation;
         this.expressions.happySaturation = null;
      }

      if (this.expressions.names == null) {
         this.expressions.names = AvatarRuntime.defaultExpressionNames();
      }

      for (Entry<String, List<String>> e : AvatarRuntime.defaultExpressionNames().entrySet()) {
         List<String> cur = this.expressions.names.get(e.getKey());
         if (cur == null || cur.isEmpty()) {
            this.expressions.names.put(e.getKey(), e.getValue());
         }
      }

      List<String> sm = this.expressions.names.get("smiling");
      if (sm != null && sm.size() == 1 && sm.get(0).equalsIgnoreCase("happy")) {
         this.expressions.names.put("smiling", new ArrayList<>(List.of("smiling")));
      }

      if (this.heldItems == null) {
         this.heldItems = new SocketSettings();
      }

      if (this.animationSpeeds == null) {
         this.animationSpeeds = new AnimationSpeeds();
      }

      this.animationSpeeds.fillDefaults();
      if (this.firstPerson == null) {
         this.firstPerson = new ModConfig.FirstPerson();
      }

      if (this.metallicArmor == null) {
         this.metallicArmor = new ModConfig.Metallic();
      }

      if (this.randomAvatarPool == null) {
         this.randomAvatarPool = new ArrayList<>();
      }

      if (this.mobs == null) {
         this.mobs = new ModConfig.Mobs();
      }

      if (this.mobs.zombieTypes == null) {
         this.mobs.zombieTypes = ModConfig.Mobs.defaultZombieTypes();
      }

      if (this.mobs.assigned != null && this.mobs.assigned.isEmpty()) {
         this.mobs.assigned = null;
      }

      if (this.mobs.otherMobTint == null) {
         this.mobs.otherMobTint = "";
      }

      if (this.mobs.randomMobs == null) {
         this.mobs.randomMobs = new LinkedHashMap<>();
      }

      this.mobs.randomMobs.values().removeIf(Objects::isNull);

      for (ModConfig.RandomMob r : this.mobs.randomMobs.values()) {
         if (r.tint == null) {
            r.tint = "";
         }

         if (r.metallic == null) {
            r.metallic = "";
         }

         if (r.scale <= 0.0F) {
            r.scale = 1.0F;
         }
      }

      if (this.mobs.mobSizeScale <= 0.0F) {
         this.mobs.mobSizeScale = 1.0F;
      }

      if (this.wind == null) {
         this.wind = new ModConfig.Wind();
      }

      if (this.wetShine == null) {
         this.wetShine = new ModConfig.WetShine();
      }

      if (this.social == null) {
         this.social = new ModConfig.Social();
      }

      if (this.metallicArmor != null) {
         this.metallicArmor.strength = Math.max(0.0F, Math.min(5.0F, this.metallicArmor.strength));
      }

      if (this.wetShine != null) {
         this.wetShine.strength = Math.max(0.0F, Math.min(5.0F, this.wetShine.strength));
      }

      this.armorFitClearance = Math.max(0.0F, Math.min(30.0F, this.armorFitClearance));
      if (this.emoteLoop == null) {
         this.emoteLoop = new LinkedHashMap<>();
      }

      if (this.groundedEmotes == null) {
         this.groundedEmotes = new ArrayList<>();
      }

      if (this.social.emoteNames == null) {
         this.social.emoteNames = new LinkedHashMap<>();
      }

      this.social.emoteNames.values().removeIf(Objects::isNull);
      this.social.chatterFrequency = Math.max(0.0F, Math.min(10.0F, this.social.chatterFrequency));
      if (this.social.range <= 0.0F) {
         this.social.range = 32.0F;
      }

      if (this.social.bubbleDistance <= 0.0F) {
         this.social.bubbleDistance = 24.0F;
      }

      if (this.social.bubbleSeconds <= 0.0F) {
         this.social.bubbleSeconds = 2.5F;
      }

      if (this.armorMaterials == null) {
         this.armorMaterials = defaultArmorMaterials();
      }

      this.armorMaterials.values().removeIf(Objects::isNull);

      for (ModConfig.ArmorLook l : this.armorMaterials.values()) {
         if (l.shineColor == null || l.shineColor.isBlank()) {
            l.shineColor = "#FFFFFF";
         }

         l.shine = Math.max(0.0F, Math.min(5.0F, l.shine));
         l.transparency = Math.max(0.0F, Math.min(95.0F, Math.round(l.transparency * 100.0F) / 100.0F));
         l.glow = Math.max(0.0F, Math.min(1.0F, l.glow));
      }

      if (this.armorDefinitions == null) {
         this.armorDefinitions = new LinkedHashMap<>();
      }

      this.armorDefinitions.values().removeIf(Objects::isNull);

      for (ModConfig.ArmorDefinition d : this.armorDefinitions.values()) {
         if (d.like == null || d.like.isBlank()) {
            d.like = "default";
         }
      }

      if (this.performance == null) {
         this.performance = new ModConfig.Performance();
      }

      if (this.fallbackArmorColorMode == null || this.fallbackArmorColorMode.isBlank()) {
         this.fallbackArmorColorMode = "texture";
      }

      if (this.thirdPersonDistance <= 0.0F) {
         this.thirdPersonDistance = 4.0F;
      }

      if (this.heldItems.right == null) {
         this.heldItems.right = new SocketSettings.Hand();
      }

      if (this.heldItems.left == null) {
         this.heldItems.left = new SocketSettings.Hand();
      }
   }

   public static int revision() {
      return REVISION;
   }

   public static void touch() {
      REVISION++;
   }

   public void save(Path file) {
      REVISION++;
      if (this.loadError == null) {
         try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, GSON.toJson(this), StandardCharsets.UTF_8);
         } catch (IOException e) {
            System.err.println("[vroidmodel] Failed to write " + file + ": " + e);
         }
      }
   }

   public double dryingTicks() {
      return Math.max(1, this.dryingTimeSeconds) * 20.0;
   }

   public static final class ArmorDefinition {
      public String like = "default";
      public Float shine;
      public String shineColor;
      public Float transparency;
      public Float glow;

      public ArmorDefinition() {
      }

      public ArmorDefinition(String like) {
         this.like = like;
      }
   }

   public static final class ArmorLook {
      public float shine = 0.0F;
      public String shineColor = "#FFFFFF";
      public float transparency = 0.0F;
      public float glow = 0.0F;

      public ArmorLook() {
      }

      public ArmorLook(float shine, String shineColor, float transparency, float glow) {
         this.shine = shine;
         this.shineColor = shineColor;
         this.transparency = transparency;
         this.glow = glow;
      }
   }

   public static final class Assignment {
      public String name = "";
      public String avatar = "";
      public String variant;

      public Assignment() {
      }

      public Assignment(String name, String avatar) {
         this.name = name;
         this.avatar = avatar;
      }

      public Assignment(String name, String avatar, String variant) {
         this(name, avatar);
         this.variant = variant != null && !variant.isEmpty() ? variant : null;
      }
   }

   public static final class Expressions {
      public boolean enabled = true;
      public float smilingSaturation = 10.0F;
      public Float happySaturation;
      public List<String> priority = new ArrayList<>(List.of("sad", "closed", "angry", "smiling"));
      public Map<String, List<String>> names = AvatarRuntime.defaultExpressionNames();
   }

   public static final class FirstPerson {
      public boolean showBody = true;
      public boolean hideHand = true;
      public boolean avatarHoldsItems = true;
      public float holdArmRaise = 65.0F;
      public boolean hideHeldItems = false;
      public float bodyOffset = 0.15F;
   }

   public static final class Metallic {
      public boolean enabled = true;
      public float strength = 1.0F;
      public Map<String, String> materials;

      public static Map<String, String> defaults() {
         Map<String, String> m = new LinkedHashMap<>();
         m.put("copper", "#F0A27A");
         m.put("iron", "#E6EBF0");
         m.put("golden", "#FFE27A");
         m.put("diamond", "#B8FFF8");
         return m;
      }
   }

   public static final class MobAssignment {
      public String type = "";
      public String avatar = "";
      public String variant;

      public MobAssignment() {
      }

      public MobAssignment(String type, String avatar) {
         this.type = type;
         this.avatar = avatar;
      }

      public MobAssignment(String type, String avatar, String variant) {
         this(type, avatar);
         this.variant = variant != null && !variant.isEmpty() ? variant : null;
      }
   }

   public static final class Mobs {
      public boolean enabled = true;
      public float zombieChance = 0.1F;
      public Map<String, String> zombieTypes = defaultZombieTypes();
      public boolean zombieArmsForward = true;
      public boolean sheepWool = true;
      public Map<String, ModConfig.RandomMob> randomMobs = new LinkedHashMap<>();
      public String otherMobTint = "";
      public boolean matchMobSize = true;
      public float mobSizeScale = 1.0F;
      public float maxDistance = 64.0F;
      public Map<String, ModConfig.MobAssignment> assigned;

      public static Map<String, String> defaultZombieTypes() {
         Map<String, String> m = new LinkedHashMap<>();
         m.put("minecraft:zombie", "#8FCB7A");
         m.put("minecraft:husk", "#A9C27A");
         m.put("minecraft:zombie_villager", "#8FCB7A");
         m.put("minecraft:drowned", "#6FC9C0");
         return m;
      }
   }

   public static final class Performance {
      public float reducedRateDistance = 24.0F;
      public float physicsDistance = 48.0F;
      public int maxTextureSize = 1024;
      public float unloadUnusedAfterSeconds = 180.0F;
      public float farRateDistance = 48.0F;
      public float shineDistance = 40.0F;
   }

   public static final class RandomMob {
      public float chance = 0.1F;
      public String tint = "";
      public boolean zombieStyle = false;
      public float scale = 1.0F;
      public String metallic = "";
      public float glow = 0.0F;

      public RandomMob() {
      }

      public RandomMob(float chance, String tint, boolean zombieStyle) {
         this.chance = chance;
         this.tint = tint == null ? "" : tint;
         this.zombieStyle = zombieStyle;
      }
   }

   public static final class Social {
      public boolean enabled = true;
      public boolean chatter = true;
      public float chatterFrequency = 1.0F;
      public float range = 32.0F;
      public float bubbleDistance = 24.0F;
      public float bubbleSeconds = 2.5F;
      public boolean showInChat = false;
      public boolean reactions = true;
      public boolean emotes = true;
      public Map<String, List<String>> emoteNames = new LinkedHashMap<>();
      public boolean danceToMusic = true;
      public boolean idleEmotes = true;
   }

   public static final class WetShine {
      public boolean enabled = true;
      public float strength = 0.7F;
      public String color = "#FFFFFF";
   }

   public static final class Wind {
      public boolean enabled = true;
      public int gentleAboveY = 70;
      public float gentleStrength = 0.35F;
      public float stormStrength = 1.5F;
      public boolean rainIsStormy = false;
   }
}
