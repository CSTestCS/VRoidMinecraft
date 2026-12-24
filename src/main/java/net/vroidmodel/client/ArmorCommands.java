package net.vroidmodel.client;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map.Entry;
import java.util.concurrent.CompletableFuture;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.ClickEvent.SuggestCommand;
import net.minecraft.network.chat.HoverEvent.ShowText;
import net.minecraft.resources.Identifier;
import net.vroidmodel.config.ModConfig;
import net.vroidmodel.core.AvatarManager;

final class ArmorCommands {
   private static final List<String> SLOTS = List.of("head", "chest", "legs", "feet");
   private static final List<String> LEVELS = List.of("shine=", "color=#", "transparency=", "glow=", "matte", "solid");
   private static final SuggestionProvider<Object> DEFINE = (ctx, b) -> {
      String rem = b.getRemaining();
      String[] parts = rem.split(" ", -1);
      String last = parts[parts.length - 1];
      if (parts.length != 1) {
         if (parts.length == 2) {
            List<String> opts = materialNames(true);
            opts.addAll(LEVELS);
            return suggest(b, last, opts);
         } else {
            return suggest(b, last, LEVELS);
         }
      } else {
         List<String> opts = new ArrayList<>(SLOTS);
         LocalPlayer p = Minecraft.getInstance().player;
         if (p != null) {
            for (AvatarManager.Worn w : VrmRenderBridge.wornFor(p)) {
               opts.add(w.itemId());
            }
         }

         return suggest(b, last, opts);
      }
   };
   private static final SuggestionProvider<Object> MATERIAL = (ctx, b) -> {
      String[] parts = b.getRemaining().split(" ", -1);
      String last = parts[parts.length - 1];
      return parts.length == 1 ? suggest(b, last, materialNames(false)) : suggest(b, last, LEVELS);
   };

   private ArmorCommands() {
   }

   static LiteralArgumentBuilder<Object> build() {
      return (LiteralArgumentBuilder<Object>)((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)Cmd.literal(
                           "armor"
                        )
                        .executes(c -> scan(Cmd.src(c))))
                     .then(Cmd.literal("scan").executes(c -> scan(Cmd.src(c)))))
                  .then(Cmd.literal("materials").executes(c -> materials(Cmd.src(c)))))
               .then(
                  Cmd.literal("define")
                     .then(
                        Cmd.argument("spec", StringArgumentType.greedyString())
                           .suggests(Cmd.suggestions(DEFINE))
                           .executes(c -> define(Cmd.src(c), StringArgumentType.getString(c, "spec")))
                     )
               ))
            .then(Cmd.literal("clear").then(Cmd.argument("item", StringArgumentType.greedyString()).suggests(Cmd.suggestions((ctx, b) -> {
               List<String> all = new ArrayList<>(SLOTS);
               all.addAll(manager().config().armorDefinitions.keySet());
               return suggest(b, b.getRemaining(), all);
            })).executes(c -> clear(Cmd.src(c), StringArgumentType.getString(c, "item").trim())))))
         .then(
            Cmd.literal("material")
               .then(
                  Cmd.argument("spec", StringArgumentType.greedyString())
                     .suggests(Cmd.suggestions(MATERIAL))
                     .executes(c -> material(Cmd.src(c), StringArgumentType.getString(c, "spec")))
               )
         );
   }

   private static AvatarManager manager() {
      return VRoidModelClient.manager();
   }

   private static CompletableFuture<Suggestions> suggest(SuggestionsBuilder b, String token, List<String> options) {
      int start = b.getStart() + b.getRemaining().length() - token.length();
      SuggestionsBuilder sb = b.createOffset(start);
      String t = token.toLowerCase(Locale.ROOT);

      for (String o : options) {
         if (o.toLowerCase(Locale.ROOT).startsWith(t)) {
            sb.suggest(o);
         }
      }

      return sb.buildFuture();
   }

   private static List<String> materialNames(boolean withDefault) {
      List<String> out = new ArrayList<>();
      if (withDefault) {
         out.add("default");
      }

      out.addAll(manager().config().armorMaterials.keySet());
      return out;
   }

   private static int scan(Cmd.Source src) {
      LocalPlayer p = Minecraft.getInstance().player;
      if (p == null) {
         return 0;
      }

      AvatarManager mgr = manager();
      List<AvatarManager.Worn> worn = VrmRenderBridge.wornFor(p);
      if (worn.isEmpty()) {
         src.sendFeedback(Component.literal("[VRoid] You're not wearing any armor."));
         return 1;
      }

      int undefined = 0;

      for (AvatarManager.Worn w : worn) {
         AvatarManager.Look look = mgr.lookFor(w);
         String model = mgr.describeModel(p.getUUID(), w);
         MutableComponent line = Component.literal("[VRoid] " + w.slot() + ": " + w.itemId() + " - ");
         if (look.definition() != null) {
            line.append(Component.literal("defined").withStyle(ChatFormatting.GREEN))
               .append(Component.literal(" (" + (look.material() != null ? "like " + look.material() : "default fallback") + "; " + levels(look) + ")"));
         } else if (look.defined()) {
            line.append(Component.literal("vanilla").withStyle(ChatFormatting.GREEN))
               .append(Component.literal(look.material() != null ? " (" + look.material() + " set; " + levels(look) + ")" : " (no material)"));
         } else {
            undefined++;
            String base = mgr.baseMaterial(w);
            String how = w.baseItem() != null && base != null && base.equals(look.material())
               ? " (built on " + w.baseItem() + ": acts like " + base + " until defined; " + levels(look) + ")"
               : (
                  look.material() != null
                     ? " (guessed from its name: " + look.material() + "; " + levels(look) + ")"
                     : (
                        w.baseItem() != null
                           ? " (built on " + w.baseItem() + ": slot fallback, plain look until defined)"
                           : " (plain: no shine, solid, no glow)"
                     )
               );
            line.append(Component.literal("UNDEFINED").withStyle(ChatFormatting.GOLD)).append(Component.literal(how));
         }

         src.sendFeedback(line);
         src.sendFeedback(Component.literal("[VRoid]   model: " + model).withStyle(ChatFormatting.GRAY));
         if (!AvatarManager.isVanilla(w.itemId())) {
            String current = look.definition() == null ? null : (look.material() != null ? look.material() : "default");
            MutableComponent opts = Component.literal("[VRoid]   treat as: ");
            List<String> choices = new ArrayList<>();
            choices.add("default");

            for (String m : ModConfig.VANILLA_ARMOR) {
               if (!choices.contains(m)) {
                  choices.add(m);
               }
            }

            for (String m : manager().config().armorMaterials.keySet()) {
               if (!choices.contains(m)) {
                  choices.add(m);
               }
            }

            for (String m : choices) {
               opts.append(option(w.slot(), m, m.equals(current))).append(Component.literal(" "));
            }

            if (current != null) {
               opts.append(
                  Component.literal("[clear]")
                     .withStyle(
                        st -> st.withColor(ChatFormatting.RED)
                           .withClickEvent(new SuggestCommand("/vroid armor clear " + w.itemId()))
                           .withHoverEvent(new ShowText(Component.literal("Forget this definition (back to the slot fallback, plain look), then Enter")))
                     )
               );
            }

            src.sendFeedback(opts);
         } else if (look.material() != null) {
            String m = look.material();
            String cmd = String.format(
               Locale.ROOT,
               "/vroid armor material %s shine=%s transparency=%s glow=%s",
               m,
               num(look.shine()),
               num(Math.round((1.0F - look.opacity()) * 100.0F)),
               num(look.glow())
            );
            src.sendFeedback(
               Component.literal("[VRoid]   ")
                  .append(
                     Component.literal("[adjust the " + m + " set]")
                        .withStyle(
                           st -> st.withColor(ChatFormatting.AQUA)
                              .withClickEvent(new SuggestCommand(cmd))
                              .withHoverEvent(
                                 new ShowText(Component.literal("Change shine (0-" + num(5.0F) + "), transparency and glow for every " + m + " piece"))
                              )
                        )
                  )
            );
         }
      }

      src.sendFeedback(
         Component.literal(
            undefined == 0
               ? "[VRoid] All worn armor is defined (click an option above to change one)."
               : "[VRoid] "
                  + undefined
                  + " undefined piece(s). Click an option above, or: /vroid armor define <slot> <material|default> [shine=0..5] [color=#hex] [transparency=0..95] [glow=0..1]"
         )
      );
      return 1;
   }

   private static MutableComponent option(String slot, String m, boolean current) {
      String cmd = "/vroid armor define " + slot + " " + m + " ";
      return Component.literal(current ? "[" + m + " ✔]" : "[" + m + "]")
         .withStyle(
            st -> st.withColor(current ? ChatFormatting.GREEN : ChatFormatting.AQUA)
               .withClickEvent(new SuggestCommand(cmd))
               .withHoverEvent(
                  new ShowText(
                     Component.literal(
                        m.equals("default")
                           ? "Use the slot fallback model (_" + slot + ".vrm), no set look. Add shine=, transparency=, glow= to taste, then Enter."
                           : "Use the " + m + " armor model and look. Add shine=, transparency=, glow= to override, then Enter."
                     )
                  )
               )
         );
   }

   private static String levels(AvatarManager.Look l) {
      return String.format(
         Locale.ROOT,
         "shine %s%s, %s%% see-through, glow %s",
         num(l.shine()),
         l.shine() > 0.0F ? String.format(" #%06X", l.shineColor()) : "",
         num(Math.round((1.0F - l.opacity()) * 100.0F)),
         num(l.glow())
      );
   }

   private static String num(float v) {
      return Math.abs(v - Math.rint(v)) < 0.005F ? String.valueOf((int)Math.rint(v)) : String.format(Locale.ROOT, "%.2f", v).replaceAll("0+$", "");
   }

   private static String itemOf(Cmd.Source src, String token) {
      String t = token.toLowerCase(Locale.ROOT);
      if (!SLOTS.contains(t)) {
         return t.contains(":") ? t : "minecraft:" + t;
      }

      LocalPlayer p = Minecraft.getInstance().player;
      if (p != null) {
         for (AvatarManager.Worn w : VrmRenderBridge.wornFor(p)) {
            if (w.slot().equals(t)) {
               return w.itemId();
            }
         }
      }

      src.sendError(Component.literal("[VRoid] You're not wearing anything in the " + t + " slot"));
      return null;
   }

   private static int define(Cmd.Source src, String spec) {
      String[] parts = spec.trim().split("\\s+");
      if (parts.length != 0 && !parts[0].isEmpty()) {
         String item = itemOf(src, parts[0]);
         if (item == null) {
            return 0;
         }

         ModConfig cfg = manager().config();
         ModConfig.ArmorDefinition old = cfg.armorDefinitions.get(item);
         ModConfig.ArmorDefinition d = new ModConfig.ArmorDefinition(old != null ? old.like : "default");
         if (old != null) {
            d.shine = old.shine;
            d.shineColor = old.shineColor;
            d.transparency = old.transparency;
            d.glow = old.glow;
         }

         int i = 1;
         if (parts.length > 1 && !parts[1].contains("=") && !parts[1].equalsIgnoreCase("matte") && !parts[1].equalsIgnoreCase("solid")) {
            String like = ModConfig.materialKey(parts[1]);
            if (!like.equals("default") && !cfg.armorMaterials.containsKey(like)) {
               src.sendError(Component.literal("[VRoid] Unknown material '" + parts[1] + "' (" + String.join(", ", materialNames(true)) + ")"));
               return 0;
            }

            d.like = like;
            i = 2;
         }

         ArmorCommands.Levels lv = new ArmorCommands.Levels(d.shine, d.shineColor, d.transparency, d.glow);
         String err = lv.parse(parts, i, true);
         if (err != null) {
            src.sendError(Component.literal("[VRoid] " + err));
            return 0;
         }

         d.shine = lv.shine;
         d.shineColor = lv.color;
         d.transparency = lv.transparency;
         d.glow = lv.glow;
         cfg.armorDefinitions.put(item, d);
         VRoidModelClient.saveConfig();
         AvatarManager.Look look = manager().lookFor(new AvatarManager.Worn(item, slotFor(item)));
         src.sendFeedback(
            Component.literal(
               "[VRoid] "
                  + item
                  + " now "
                  + (d.like.equals("default") ? "uses the default slot fallback" : "acts like " + d.like + " armor")
                  + " ("
                  + levels(look)
                  + ")"
            )
         );
         if (BuiltInRegistries.ITEM.getOptional(Identifier.tryParse(item)).isEmpty()) {
            src.sendFeedback(Component.literal("[VRoid] Note: " + item + " is not a known item right now (is the mod installed?). Saved anyway."));
         }

         return 1;
      } else {
         return usage(src);
      }
   }

   private static String slotFor(String item) {
      LocalPlayer p = Minecraft.getInstance().player;
      if (p != null) {
         for (AvatarManager.Worn w : VrmRenderBridge.wornFor(p)) {
            if (w.itemId().equals(item)) {
               return w.slot();
            }
         }
      }

      String t = item.toLowerCase(Locale.ROOT);
      if (t.contains("helmet") || t.contains("hood") || t.contains("cap") || t.contains("hat")) {
         return "head";
      } else if (t.contains("leggings") || t.contains("pants")) {
         return "legs";
      } else {
         return t.contains("boots") ? "feet" : "chest";
      }
   }

   private static int clear(Cmd.Source src, String token) {
      String item = itemOf(src, token);
      if (item == null) {
         return 0;
      } else {
         ModConfig cfg = manager().config();
         if (cfg.armorDefinitions.remove(item) == null && cfg.armorDefinitions.remove(token) == null) {
            src.sendError(Component.literal("[VRoid] " + item + " has no definition"));
            return 0;
         } else {
            VRoidModelClient.saveConfig();
            src.sendFeedback(Component.literal("[VRoid] Definition of " + item + " removed"));
            return 1;
         }
      }
   }

   private static int usage(Cmd.Source src) {
      src.sendError(
         Component.literal("[VRoid] Usage: /vroid armor define <slot|item> [<material>|default] [shine=0..5] [color=#hex] [transparency=0..95] [glow=0..1]")
      );
      return 0;
   }

   private static int materials(Cmd.Source src) {
      ModConfig cfg = manager().config();

      for (Entry<String, ModConfig.ArmorLook> e : cfg.armorMaterials.entrySet()) {
         ModConfig.ArmorLook l = e.getValue();
         src.sendFeedback(
            Component.literal(
               String.format(
                  Locale.ROOT,
                  "[VRoid] %s: shine %s%s, %s%% see-through, glow %s%s",
                  e.getKey(),
                  num(l.shine),
                  l.shine > 0.0F ? " " + l.shineColor : "",
                  num(l.transparency),
                  num(l.glow),
                  ModConfig.VANILLA_ARMOR.contains(e.getKey()) ? "" : " (custom)"
               )
            )
         );
      }

      if (!cfg.armorDefinitions.isEmpty()) {
         src.sendFeedback(Component.literal("[VRoid] defined items: " + String.join(", ", cfg.armorDefinitions.keySet())));
      }

      src.sendFeedback(Component.literal("[VRoid] Change one: /vroid armor material <name> [shine=0..5] [color=#hex] [transparency=0..95] [glow=0..1]"));
      return 1;
   }

   private static int material(Cmd.Source src, String spec) {
      String[] parts = spec.trim().split("\\s+");
      if (parts.length != 0 && !parts[0].isEmpty()) {
         ModConfig cfg = manager().config();
         String key = ModConfig.materialKey(parts[0]);
         if (key.equals("default")) {
            src.sendError(Component.literal("[VRoid] 'default' is not a material"));
            return 0;
         }

         ModConfig.ArmorLook l = cfg.armorMaterials.get(key);
         boolean created = l == null;
         if (created) {
            l = new ModConfig.ArmorLook();
         }

         ArmorCommands.Levels lv = new ArmorCommands.Levels(l.shine, l.shineColor, l.transparency, l.glow);
         String err = lv.parse(parts, 1, false);
         if (err != null) {
            src.sendError(Component.literal("[VRoid] " + err));
            return 0;
         } else {
            l.shine = lv.shine != null ? lv.shine : 0.0F;
            l.shineColor = lv.color != null ? lv.color : "#FFFFFF";
            l.transparency = lv.transparency != null ? lv.transparency : 0.0F;
            l.glow = lv.glow != null ? lv.glow : 0.0F;
            cfg.armorMaterials.put(key, l);
            VRoidModelClient.saveConfig();
            src.sendFeedback(
               Component.literal(
                  String.format(
                     Locale.ROOT,
                     "[VRoid] %s%s: shine %s%s, %s%% see-through, glow %s",
                     key,
                     created ? " (new material)" : "",
                     num(l.shine),
                     l.shine > 0.0F ? " " + l.shineColor : "",
                     num(l.transparency),
                     num(l.glow)
                  )
               )
            );
            return 1;
         }
      } else {
         return materials(src);
      }
   }

   private static final class Levels {
      Float shine;
      Float transparency;
      Float glow;
      String color;

      Levels(Float shine, String color, Float transparency, Float glow) {
         this.shine = shine;
         this.color = color;
         this.transparency = transparency;
         this.glow = glow;
      }

      String parse(String[] parts, int from, boolean allowInherit) {
         for (int i = from; i < parts.length; i++) {
            String a = parts[i];
            String al = a.toLowerCase(Locale.ROOT);
            if (!al.isEmpty()) {
               if (al.equals("matte")) {
                  this.shine = 0.0F;
               } else if (al.equals("solid")) {
                  this.transparency = 0.0F;
               } else {
                  int eq = al.indexOf(61);
                  if (eq < 0) {
                     return "Not understood: " + a + " (shine=0..5, color=#hex, transparency=0..95, glow=0..1, matte, solid)";
                  }

                  String k = al.substring(0, eq);
                  String v = a.substring(eq + 1).trim();
                  boolean inherit = v.equalsIgnoreCase("inherit") || v.equals("-");
                  if (inherit && !allowInherit) {
                     return "'inherit' only works for /vroid armor define";
                  }

                  try {
                     switch (k) {
                        case "shine":
                        case "metal":
                        case "metallic":
                           this.shine = inherit ? null : range(Float.parseFloat(v), 0.0F, 5.0F);
                           break;
                        case "color":
                        case "colour":
                        case "shinecolor":
                           if (inherit) {
                              this.color = null;
                           } else {
                              String h = v.startsWith("#") ? v.substring(1) : v;
                              if (!h.matches("[0-9A-Fa-f]{6}")) {
                                 return "Colour must look like #E6EBF0";
                              }

                              this.color = "#" + h.toUpperCase(Locale.ROOT);
                           }
                           break;
                        case "transparency":
                        case "transparent":
                        case "t":
                           this.transparency = inherit ? null : range(Float.parseFloat(v.endsWith("%") ? v.substring(0, v.length() - 1) : v), 0.0F, 95.0F);
                           break;
                        case "opacity":
                           this.transparency = inherit ? null : range((1.0F - Float.parseFloat(v)) * 100.0F, 0.0F, 95.0F);
                           break;
                        case "glow":
                           this.glow = inherit ? null : range(Float.parseFloat(v), 0.0F, 1.0F);
                           break;
                        default:
                           return "Unknown setting: " + k + " (shine, color, transparency, glow)";
                     }
                  } catch (NumberFormatException e) {
                     return "Not a number: " + a;
                  }
               }
            }
         }

         return null;
      }

      private static float range(float v, float lo, float hi) {
         if (!Float.isNaN(v) && !(v < lo) && !(v > hi)) {
            return v;
         } else {
            throw new NumberFormatException();
         }
      }
   }
}
