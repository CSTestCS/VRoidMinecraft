package net.vroidmodel.client.compat;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.JsonOps;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.WeakHashMap;
import java.util.Map.Entry;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.RegistryOps;
import net.minecraft.world.item.ItemStack;
import net.vroidmodel.client.VRoidModelClient;

public final class RunicSurvivalCompat {
   private static final Identifier EQUIPMENT = Identifier.fromNamespaceAndPath("runic_survival", "equipment");
   private static final Identifier MATERIAL = Identifier.fromNamespaceAndPath("runic_survival", "material");
   private static final Identifier PART = Identifier.fromNamespaceAndPath("runic_survival", "part");
   private static final String[] ROLES = new String[]{"core", "structure", "padding", "binding", "coating", "frame", "edge"};
   private static volatile boolean looked;
   private static DataComponentType<?> equipmentType;
   private static DataComponentType<?> materialType;
   private static final Map<Object, RunicSurvivalCompat.Identity> CACHE = Collections.synchronizedMap(new WeakHashMap<>());
   private static volatile boolean reflectionBroken;
   private static volatile boolean warned;

   private RunicSurvivalCompat() {
   }

   private static void lookUp() {
      if (!looked) {
         looked = true;
         equipmentType = (DataComponentType<?>)BuiltInRegistries.DATA_COMPONENT_TYPE.getOptional(EQUIPMENT).orElse(null);
         materialType = (DataComponentType<?>)BuiltInRegistries.DATA_COMPONENT_TYPE.getOptional(MATERIAL).orElse(null);
         if (equipmentType != null) {
            VRoidModelClient.LOGGER.info("[vroidmodel] Runic Survival found: its modular armor gets its own identity");
         }
      }
   }

   public static boolean present() {
      lookUp();
      return equipmentType != null;
   }

   public static RunicSurvivalCompat.Identity identify(ItemStack stack, String slotPiece) {
      lookUp();
      if (equipmentType != null && !stack.isEmpty()) {
         Object data = stack.get(equipmentType);
         if (data == null) {
            return null;
         }

         RunicSurvivalCompat.Identity cached = CACHE.get(data);
         if (cached != null) {
            return cached;
         }

         RunicSurvivalCompat.Identity id = compute(stack, data, slotPiece);
         CACHE.put(data, id);
         return id;
      } else {
         return null;
      }
   }

   private static RunicSurvivalCompat.Identity compute(ItemStack stack, Object data, String slotPiece) {
      String name = null;
      int color = -1;
      if (!reflectionBroken) {
         try {
            Class<?> tint = Class.forName("dev.runicsurvival.client.MaterialTint");
            Class<?> matClass = Class.forName("dev.runicsurvival.equipment.Material");
            Class<?> math = Class.forName("dev.runicsurvival.equipment.MaterialMath");
            Method material = tint.getMethod("material", ItemStack.class, String.class);
            Object m = null;

            for (String role : ROLES) {
               m = material.invoke(null, stack, role);
               if (m != null) {
                  break;
               }
            }

            if (m == null) {
               m = Class.forName("dev.runicsurvival.equipment.Equipment").getMethod("material", ItemStack.class).invoke(null, stack);
            }

            if (m != null) {
               name = (String)math.getMethod("name", matClass).invoke(null, m);
               Object profile = math.getMethod("evaluate", matClass).invoke(null, m);
               if (profile.getClass().getMethod("color").invoke(profile) instanceof Integer i) {
                  color = i & 16777215;
               }
            }
         } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            reflectionBroken = true;
            if (!warned) {
               warned = true;
               VRoidModelClient.LOGGER.info("[vroidmodel] Runic Survival classes not usable ({}), reading its item data instead", e.toString());
            }
         }
      }

      if (name == null || name.isBlank()) {
         name = nameFromData(stack, data);
      }

      if (name != null && !name.isBlank()) {
         String slug = slug(name);
         if (slug.isEmpty()) {
            return null;
         }

         String piece = slotPiece != null ? slotPiece : "armor";
         return new RunicSurvivalCompat.Identity("runic_survival:" + slug + "_" + piece, slug, color);
      } else {
         return null;
      }
   }

   public static String slug(String name) {
      String s = name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "_");
      return s.replaceAll("^_+|_+$", "");
   }

   private static String nameFromData(ItemStack stack, Object data) {
      try {
         Codec codec = equipmentType.codec();
         if (codec == null) {
            return null;
         }

         Minecraft mc = Minecraft.getInstance();
         DynamicOps<JsonElement> ops = (DynamicOps<JsonElement>)(mc.level != null
            ? RegistryOps.create(JsonOps.INSTANCE, mc.level.registryAccess())
            : JsonOps.INSTANCE);
         JsonElement json = (JsonElement)codec.encodeStart(ops, data).result().orElse(null);
         Map<String, Double> sum = new TreeMap<>();
         double[] carbon = new double[]{0.0};
         if (json != null) {
            collect(json, sum, carbon);
         }

         if (sum.isEmpty() && materialType != null && stack.get(materialType) != null) {
            Codec mcodec = materialType.codec();
            JsonElement mj = mcodec == null ? null : (JsonElement)mcodec.encodeStart(ops, stack.get(materialType)).result().orElse(null);
            if (mj != null) {
               collect(mj, sum, carbon);
            }
         }

         return sum.isEmpty() ? null : nameOf(sum, carbon[0]);
      } catch (RuntimeException e) {
         return null;
      }
   }

   private static void collect(JsonElement e, Map<String, Double> sum, double[] carbon) {
      if (e.isJsonArray()) {
         for (JsonElement x : e.getAsJsonArray()) {
            collect(x, sum, carbon);
         }
      } else if (e.isJsonObject()) {
         JsonObject o = e.getAsJsonObject();
         if (o.has("ingredients") && o.get("ingredients").isJsonObject()) {
            JsonObject ing = o.getAsJsonObject("ingredients");
            double total = 0.0;

            for (Entry<String, JsonElement> en : ing.entrySet()) {
               if (en.getValue().isJsonPrimitive()) {
                  total += en.getValue().getAsDouble();
               }
            }

            if (total > 0.0) {
               for (Entry<String, JsonElement> en : ing.entrySet()) {
                  if (en.getValue().isJsonPrimitive()) {
                     sum.merge(en.getKey(), en.getValue().getAsDouble() / total, Double::sum);
                  }
               }
            }

            if (o.has("carbon") && o.get("carbon").isJsonPrimitive()) {
               carbon[0] = Math.max(carbon[0], o.get("carbon").getAsDouble());
            }
         }

         for (Entry<String, JsonElement> en : o.entrySet()) {
            if (!en.getKey().equals("ingredients")) {
               collect(en.getValue(), sum, carbon);
            }
         }
      }
   }

   public static String nameOf(Map<String, Double> mix, double carbon) {
      double total = 0.0;

      for (double v : mix.values()) {
         total += v;
      }

      if (total <= 0.0) {
         return null;
      }

      String top = null;
      double best = -1.0;

      for (Entry<String, Double> en : mix.entrySet()) {
         if (en.getValue() > best) {
            best = en.getValue();
            top = en.getKey();
         }
      }

      double share = best / total;
      double copper = frac(mix, "copper_ingot", total);
      double tin = frac(mix, "tin_ingot", total);
      double zinc = frac(mix, "zinc_ingot", total);
      if (copper > 0.0 && tin > 0.0 && copper + tin >= 0.95) {
         return "bronze";
      }

      if (copper > 0.0 && zinc > 0.0 && copper + zinc >= 0.95) {
         return "brass";
      }

      if (share >= 0.95) {
         String p = top.contains(":") ? top.substring(top.indexOf(58) + 1) : top;
         if (p.equals("iron_ingot") && carbon > 0.0) {
            return carbon >= 0.85 ? "high_carbon_steel" : "steel";
         } else {
            return p.replace("_ingot", "");
         }
      } else {
         StringBuilder b = new StringBuilder();
         int n = 0;

         for (Entry<String, Double> en : mix.entrySet()) {
            if (n++ == 3) {
               break;
            }

            String p = en.getKey().contains(":") ? en.getKey().substring(en.getKey().indexOf(58) + 1) : en.getKey();
            if (b.length() > 0) {
               b.append('_');
            }

            b.append(p.replace("_ingot", ""));
         }

         return b + "_composite";
      }
   }

   private static double frac(Map<String, Double> mix, String suffix, double total) {
      double s = 0.0;

      for (Entry<String, Double> en : mix.entrySet()) {
         if (en.getKey().endsWith(suffix)) {
            s += en.getValue();
         }
      }

      return s / total;
   }

   public record Identity(String itemId, String material, int color) {
   }
}
