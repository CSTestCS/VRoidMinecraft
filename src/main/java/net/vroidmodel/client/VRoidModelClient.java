package net.vroidmodel.client;

import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.Map.Entry;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.KeyMapping.Category;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.storage.LevelResource;
import net.vroidmodel.client.social.SocialEngine;
import net.vroidmodel.client.social.TalkScreen;
import net.vroidmodel.config.ModConfig;
import net.vroidmodel.core.AvatarManager;
import net.vroidmodel.core.AvatarPack;
import net.vroidmodel.core.AvatarRuntime;
import net.vroidmodel.core.ResourceSet;
import net.vroidmodel.core.WorldMobStore;
import net.vroidmodel.core.anim.AnimationLibrary;
import net.vroidmodel.core.anim.AnimationSpeeds;
import net.vroidmodel.core.anim.EmoteSet;
import net.vroidmodel.core.gltf.NormalSmoother;
import net.vroidmodel.core.item.PaletteMap;
import net.vroidmodel.core.social.Persona;
import net.vroidmodel.core.social.SocialState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class VRoidModelClient {
   public static final Logger LOGGER = LoggerFactory.getLogger("vroidmodel");
   private static final AvatarManager MANAGER = new AvatarManager();
   private static volatile boolean loading;
   private static volatile boolean pendingProblems;
   private static volatile List<String> lastErrors = List.of();
   private static volatile EmoteSet sharedEmotes = new EmoteSet();
   private static KeyMapping emoteKey;
   private static KeyMapping talkKey;
   private static volatile Path configRoot = Path.of("config");
   private static volatile boolean started;
   private static Category category;
   private static final SuggestionProvider<Object> AVATARS = (ctx, b) -> {
      for (AvatarPack p : MANAGER.packs()) {
         b.suggest(p.name.contains(" ") ? "\"" + p.name + "\"" : p.name);
      }

      b.suggest("none");
      return b.buildFuture();
   };
   private static final SuggestionProvider<Object> PLAYERS = (ctx, b) -> {
      ClientPacketListener conn = Minecraft.getInstance().getConnection();
      if (conn != null) {
         for (PlayerInfo info : conn.getOnlinePlayers()) {
            b.suggest(info.getProfile().name());
         }
      }

      return b.buildFuture();
   };
   private static final SuggestionProvider<Object> MOB_AVATARS = (ctx, b) -> {
      b.suggest("random");
      b.suggest("none");

      for (AvatarPack p : MANAGER.packs()) {
         if (p.usable()) {
            b.suggest(p.name.contains(" ") ? "\"" + p.name + "\"" : p.name);
         }
      }

      return b.buildFuture();
   };
   private static final SuggestionProvider<Object> ENTITY_TYPES = (ctx, b) -> {
      String rem = b.getRemaining().toLowerCase(Locale.ROOT);
      if (rem.contains(" ")) {
         return b.buildFuture();
      }

      Set<String> namespaces = new TreeSet<>();
      if ("this".startsWith(rem)) {
         b.suggest("this");
      }

      for (Identifier key : BuiltInRegistries.ENTITY_TYPE.keySet()) {
         String k = key.toString();
         namespaces.add(key.getNamespace());
         if (!k.equals("minecraft:player") && (k.startsWith(rem) || key.getPath().startsWith(rem))) {
            b.suggest(k);
         }
      }

      for (String ns : namespaces) {
         if ((ns + ":*").startsWith(rem)) {
            b.suggest(ns + ":*");
         }
      }

      return b.buildFuture();
   };

   public static AvatarManager manager() {
      return MANAGER;
   }

   public static EmoteSet sharedEmotes() {
      return sharedEmotes;
   }

   public static Path dir() {
      return configRoot.resolve("vroidmodel");
   }

   private static Path configFile() {
      return dir().resolve("config.json");
   }

   private static void openTalk(Consumer<Component> feedback) {
      Minecraft mc = Minecraft.getInstance();
      if (mc.player != null && mc.level != null) {
         if (!MANAGER.config().social.enabled) {
            feedback.accept(Component.literal("[VRoid] Conversations are turned off (social.enabled)"));
         } else {
            LivingEntity who = null;
            if (mc.crosshairPickEntity instanceof LivingEntity le && SocialEngine.isCharacter(le)) {
               who = le;
            }

            if (who == null) {
               double best = 36.0;

               for (Entity e : mc.level.entitiesForRendering()) {
                  if (e instanceof LivingEntity le && SocialEngine.isCharacter(le)) {
                     double d = e.distanceToSqr(mc.player);
                     if (d < best) {
                        best = d;
                        who = le;
                     }
                  }
               }
            }

            if (who == null) {
               feedback.accept(Component.literal("Nobody to talk to - look at a mob with a character model"));
            } else if (!SocialEngine.isFriendly(who)) {
               feedback.accept(Component.literal(SocialEngine.persona(who).name() + " is too angry to talk right now"));
            } else if (who.distanceToSqr(mc.player) > 64.0) {
               feedback.accept(Component.literal("Get closer to talk"));
            } else {
               mc.setScreenAndShow(new TalkScreen(who));
            }
         }
      }
   }

   private static void characterInfo(Cmd.Source src) {
      LivingEntity e = nearestMob();
      if (e != null && SocialEngine.isCharacter(e)) {
         Persona p = SocialEngine.persona(e);
         SocialState s = SocialEngine.state(e);
         Minecraft mc = Minecraft.getInstance();
         String pid = mc.player != null ? mc.player.getUUID().toString() : "";
         src.sendFeedback(
            Component.literal(
               "[VRoid] "
                  + p.name()
                  + " ("
                  + describeMob(e)
                  + "): "
                  + p.archetype().id
                  + ", feeling "
                  + SocialEngine.moodOf(e).id()
                  + (SocialEngine.isFriendly(e) ? "" : ", hostile right now")
            )
         );
         src.sendFeedback(
            Component.literal(
               "[VRoid] likes "
                  + p.favorite()
                  + ", "
                  + p.hobby()
                  + ", loves "
                  + p.likedBiome()
                  + ", dislikes "
                  + p.dislikedBiome()
                  + (p.likesRain() ? ", enjoys rain" : ", dislikes rain")
            )
         );
         src.sendFeedback(
            Component.literal(
               "[VRoid] likes you: " + s.affinityOf(pid) + " / 100, knows " + (s.known.isEmpty() ? "nobody" : String.join(", ", s.known.values()))
            )
         );
         int from = Math.max(0, s.memories.size() - 5);

         for (int i = from; i < s.memories.size(); i++) {
            SocialState.Memory m = s.memories.get(i);
            src.sendFeedback(
               Component.literal(
                  "[VRoid]   day "
                     + m.day
                     + ": "
                     + m.kind.replace('_', ' ')
                     + (m.whoName.isEmpty() ? "" : " - " + m.whoName)
                     + (m.what.isEmpty() ? "" : " (" + m.what + ")")
               )
            );
         }
      } else {
         src.sendError(Component.literal("[VRoid] Look at a mob with a character model"));
      }
   }

   private static void chatNow(Cmd.Source src) {
      Minecraft mc = Minecraft.getInstance();
      if (mc.player != null && mc.level != null) {
         List<LivingEntity> near = new ArrayList<>();

         for (Entity e : mc.level.entitiesForRendering()) {
            if (e instanceof LivingEntity le && SocialEngine.canTalk(le) && e.distanceToSqr(mc.player) < 1024.0) {
               near.add(le);
            }
         }

         near.sort(Comparator.comparingDouble(ex -> ex.distanceToSqr(mc.player)));
         if (near.size() < 2) {
            src.sendError(Component.literal("[VRoid] Need two friendly characters nearby"));
         } else {
            SocialEngine.startConversation(near.get(0), near.get(1), System.nanoTime());
         }
      }
   }

   static void saveConfig() {
      MANAGER.config().save(configFile());
   }

   public static void init(Path configDir) {
      if (configDir != null) {
         configRoot = configDir;
      }

      prepareFolders();
      WorldEffects.install();
      TextureUploader.installPaletteSource();
      TextureUploader.installRequester();
      AvatarPack.ON_UNLOAD = models -> Minecraft.getInstance().execute(() -> TextureUploader.release(models));
      AvatarPack.ON_LOADED = p -> {
         if (!p.errors.isEmpty()) {
            List<String> errs = List.copyOf(p.errors);
            Minecraft.getInstance().execute(() -> {
               LocalPlayer pl = Minecraft.getInstance().player;

               for (String e : errs) {
                  LOGGER.warn("[vroidmodel] {}", e);
                  if (pl != null) {
                     pl.sendSystemMessage(Component.literal("[VRoid] error: " + e));
                  }
               }
            });
         }
      };
      MANAGER.onLegacyMigrated = () -> MANAGER.config().save(configFile());
   }

   public static void onClientStarted() {
      if (!started) {
         started = true;
         reload(msg -> LOGGER.info("[vroidmodel] {}", msg));
      }
   }

   public static synchronized List<KeyMapping> keyMappings() {
      if (emoteKey == null) {
         Category keys = keyCategory();
         emoteKey = new KeyMapping("key.vroidmodel.emotes", 5, keys);
         talkKey = new KeyMapping("key.vroidmodel.talk", 10, keys);
      }

      return List.of(emoteKey, talkKey);
   }

   public static synchronized Category keyCategory() {
      if (category == null) {
         category = Category.register(Identifier.fromNamespaceAndPath("vroidmodel", "main"));
      }

      return category;
   }

   public static synchronized void useKeyCategory(Category c) {
      if (category == null) {
         category = c;
      }
   }

   public static void onEndTick(Minecraft mc) {
      if (!started && mc.isGameLoadFinished()) {
         onClientStarted();
      }

      WetnessHandler.tick(mc);
      if (talkKey != null) {
         while (talkKey.consumeClick()) {
            if (mc.gui.screen() == null && mc.player != null) {
               openTalk(mc.player::sendOverlayMessage);
            }
         }
      }

      SocialEngine.tick(mc);
      if (emoteKey != null) {
         while (emoteKey.consumeClick()) {
            if (mc.gui.screen() == null && mc.player != null) {
               mc.setScreenAndShow(new EmoteScreen());
            }
         }
      }

      if (FrameCounter.frame == 0L) {
         TextureUploader.processUploads();
      }

      if (pendingProblems && mc.player != null) {
         pendingProblems = false;

         for (String e : lastErrors) {
            mc.player.sendSystemMessage(Component.literal("[VRoid] error: " + e));
         }
      }
   }

   public static void onAttack(Player player, Entity target) {
      if (player == Minecraft.getInstance().player && player.level().isClientSide()) {
         SocialEngine.onPlayerAttack(target);
      }
   }

   public static void onUseEntity(Player player, InteractionHand hand, Entity target) {
      if (player == Minecraft.getInstance().player && player.level().isClientSide()) {
         SocialEngine.onPlayerUse(target, player.getItemInHand(hand));
      }
   }

   public static void onJoin() {
      Minecraft.getInstance().execute(VRoidModelClient::openWorldFile);
   }

   public static void onDisconnect() {
      MANAGER.setWorld(null);
      SocialEngine.closeWorld();
   }

   public static LiteralArgumentBuilder<Object> commands() {
      return (LiteralArgumentBuilder<Object>)((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)Cmd.literal(
                                                                                    "vroid"
                                                                                 )
                                                                                 .then(Cmd.literal("reload").executes(c -> {
                                                                                    Cmd.Source src = Cmd.src(c);
                                                                                    reload(msg -> src.sendFeedback(Component.literal("[VRoid] " + msg)));
                                                                                    return 1;
                                                                                 })))
                                                                              .then(Cmd.literal("list").executes(c -> {
                                                                                 list(Cmd.src(c));
                                                                                 return 1;
                                                                              })))
                                                                           .then(
                                                                              Cmd.literal("set")
                                                                                 .then(
                                                                                    ((RequiredArgumentBuilder)Cmd.argument(
                                                                                             "avatar", StringArgumentType.string()
                                                                                          )
                                                                                          .suggests(Cmd.suggestions(AVATARS))
                                                                                          .executes(
                                                                                             c -> assign(c, StringArgumentType.getString(c, "avatar"), null)
                                                                                          ))
                                                                                       .then(
                                                                                          Cmd.argument("player", StringArgumentType.word())
                                                                                             .suggests(Cmd.suggestions(PLAYERS))
                                                                                             .executes(
                                                                                                c -> assign(
                                                                                                   c,
                                                                                                   StringArgumentType.getString(c, "avatar"),
                                                                                                   StringArgumentType.getString(c, "player")
                                                                                                )
                                                                                             )
                                                                                       )
                                                                                 )
                                                                           ))
                                                                        .then(
                                                                           ((LiteralArgumentBuilder)Cmd.literal("clear").executes(c -> clear(c, null)))
                                                                              .then(
                                                                                 Cmd.argument("player", StringArgumentType.word())
                                                                                    .suggests(Cmd.suggestions(PLAYERS))
                                                                                    .executes(c -> clear(c, StringArgumentType.getString(c, "player")))
                                                                              )
                                                                        ))
                                                                     .then(
                                                                        Cmd.literal("add")
                                                                           .then(Cmd.argument("folder", StringArgumentType.greedyString()).executes(c -> {
                                                                              String folder = StringArgumentType.getString(c, "folder").trim();
                                                                              ModConfig cfg = MANAGER.config();
                                                                              if (!cfg.avatars.contains(folder)) {
                                                                                 cfg.avatars.add(folder);
                                                                              }

                                                                              cfg.save(configFile());
                                                                              Cmd.Source src = Cmd.src(c);
                                                                              reload(msg -> src.sendFeedback(Component.literal("[VRoid] " + msg)));
                                                                              return 1;
                                                                           }))
                                                                     ))
                                                                  .then(((LiteralArgumentBuilder)Cmd.literal("status").executes(c -> {
                                                                     status(Cmd.src(c), null);
                                                                     return 1;
                                                                  })).then(Cmd.argument("player", StringArgumentType.word()).suggests(Cmd.suggestions(PLAYERS)).executes(c -> {
                                                                     status(Cmd.src(c), StringArgumentType.getString(c, "player"));
                                                                     return 1;
                                                                  }))))
                                                               .then(
                                                                  ((LiteralArgumentBuilder)Cmd.literal("mob")
                                                                        .then(Cmd.literal("clear").executes(c -> mobClear(Cmd.src(c)))))
                                                                     .then(
                                                                        ((RequiredArgumentBuilder)Cmd.argument("avatar", StringArgumentType.string())
                                                                              .suggests(Cmd.suggestions(MOB_AVATARS))
                                                                              .executes(c -> mob(Cmd.src(c), StringArgumentType.getString(c, "avatar"), null)))
                                                                           .then(
                                                                              Cmd.argument("variant", StringArgumentType.string())
                                                                                 .suggests(Cmd.suggestions(
                                                                                    (ctx, b) -> suggestVariants(
                                                                                       MANAGER.pack(StringArgumentType.getString(ctx, "avatar")), b
                                                                                    )
                                                                                 ))
                                                                                 .executes(
                                                                                    c -> mob(
                                                                                       Cmd.src(c),
                                                                                       StringArgumentType.getString(c, "avatar"),
                                                                                       StringArgumentType.getString(c, "variant")
                                                                                    )
                                                                                 )
                                                                           )
                                                                     )
                                                               ))
                                                            .then(ArmorCommands.build()))
                                                         .then(Cmd.literal("talk").executes(c -> {
                                                            Minecraft.getInstance().execute(() -> openTalk(msg -> Cmd.src(c).sendFeedback(msg)));
                                                            return 1;
                                                         })))
                                                      .then(Cmd.literal("character").executes(c -> {
                                                         characterInfo(Cmd.src(c));
                                                         return 1;
                                                      })))
                                                   .then(Cmd.literal("rename").then(Cmd.argument("name", StringArgumentType.greedyString()).executes(c -> {
                                                      LivingEntity e = nearestMob();
                                                      if (e != null && SocialEngine.isCharacter(e)) {
                                                         String n = StringArgumentType.getString(c, "name").trim();
                                                         SocialEngine.state(e).name = n.equalsIgnoreCase("reset") ? null : n;
                                                         SocialEngine.store().markDirty();
                                                         Cmd.src(c)
                                                            .sendFeedback(
                                                               Component.literal(
                                                                  "[VRoid] They're now called " + SocialEngine.persona(e).name() + " (only for you)"
                                                               )
                                                            );
                                                         return 1;
                                                      } else {
                                                         Cmd.src(c).sendError(Component.literal("[VRoid] Look at a mob with a character model"));
                                                         return 0;
                                                      }
                                                   }))))
                                                .then(
                                                   ((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)Cmd.literal("chatter")
                                                               .executes(
                                                                  c -> {
                                                                     ModConfig.Social s = MANAGER.config().social;
                                                                     Cmd.src(c)
                                                                        .sendFeedback(
                                                                           Component.literal(
                                                                              "[VRoid] Conversations "
                                                                                 + (s.enabled ? "on" : "off")
                                                                                 + ", chatter "
                                                                                 + (s.chatter ? "on" : "off")
                                                                                 + " (x"
                                                                                 + s.chatterFrequency
                                                                                 + "), "
                                                                                 + SocialEngine.nearbyCount()
                                                                                 + " characters nearby, "
                                                                                 + SocialEngine.dialogue().lineCount()
                                                                                 + " lines"
                                                                           )
                                                                        );
                                                                     return 1;
                                                                  }
                                                               ))
                                                            .then(
                                                               Cmd.argument("on", BoolArgumentType.bool())
                                                                  .executes(
                                                                     c -> {
                                                                        MANAGER.config().social.chatter = BoolArgumentType.getBool(c, "on");
                                                                        saveConfig();
                                                                        Cmd.src(c)
                                                                           .sendFeedback(
                                                                              Component.literal(
                                                                                 "[VRoid] Characters "
                                                                                    + (
                                                                                       MANAGER.config().social.chatter
                                                                                          ? "chat with each other"
                                                                                          : "no longer chat with each other"
                                                                                    )
                                                                              )
                                                                           );
                                                                        return 1;
                                                                     }
                                                                  )
                                                            ))
                                                         .then(
                                                            Cmd.literal("frequency")
                                                               .then(Cmd.argument("times", FloatArgumentType.floatArg(0.0F, 10.0F)).executes(c -> {
                                                                  MANAGER.config().social.chatterFrequency = FloatArgumentType.getFloat(c, "times");
                                                                  saveConfig();
                                                                  Cmd.src(c)
                                                                     .sendFeedback(
                                                                        Component.literal(
                                                                           "[VRoid] Chatter frequency x" + MANAGER.config().social.chatterFrequency
                                                                        )
                                                                     );
                                                                  return 1;
                                                               }))
                                                         ))
                                                      .then(Cmd.literal("now").executes(c -> {
                                                         chatNow(Cmd.src(c));
                                                         return 1;
                                                      }))
                                                ))
                                             .then(
                                                ((LiteralArgumentBuilder)Cmd.literal("fitarmor").executes(c -> {
                                                      Cmd.src(c)
                                                         .sendFeedback(
                                                            Component.literal("[VRoid] Armor fitting is " + (MANAGER.config().fitArmorToAvatar ? "on" : "off"))
                                                         );
                                                      return 1;
                                                   }))
                                                   .then(
                                                      Cmd.argument("on", BoolArgumentType.bool())
                                                         .executes(
                                                            c -> {
                                                               MANAGER.config().fitArmorToAvatar = BoolArgumentType.getBool(c, "on");
                                                               saveConfig();
                                                               Cmd.src(c)
                                                                  .sendFeedback(
                                                                     Component.literal(
                                                                        "[VRoid] Armor "
                                                                           + (
                                                                              MANAGER.config().fitArmorToAvatar
                                                                                 ? "is fitted to each avatar's proportions"
                                                                                 : "keeps the proportions it was made with"
                                                                           )
                                                                     )
                                                                  );
                                                               return 1;
                                                            }
                                                         )
                                                   )
                                             ))
                                          .then(
                                             Cmd.literal("variant")
                                                .then(
                                                   ((RequiredArgumentBuilder)Cmd.argument("variant", StringArgumentType.string()).suggests(Cmd.suggestions((ctx, b) -> {
                                                         Minecraft mc = Minecraft.getInstance();
                                                         return suggestVariants(
                                                            mc.player == null ? null : MANAGER.pack(MANAGER.avatarFor(mc.player.getUUID())), b
                                                         );
                                                      })).executes(c -> variant(c, StringArgumentType.getString(c, "variant"), null)))
                                                      .then(
                                                         Cmd.argument("player", StringArgumentType.word())
                                                            .suggests(Cmd.suggestions(PLAYERS))
                                                            .executes(
                                                               c -> variant(
                                                                  c, StringArgumentType.getString(c, "variant"), StringArgumentType.getString(c, "player")
                                                               )
                                                            )
                                                      )
                                                )
                                          ))
                                       .then(
                                          ((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)Cmd.literal(
                                                            "mobs"
                                                         )
                                                         .executes(c -> {
                                                            mobsList(Cmd.src(c));
                                                            return 1;
                                                         }))
                                                      .then(Cmd.literal("list").executes(c -> {
                                                         mobsList(Cmd.src(c));
                                                         return 1;
                                                      })))
                                                   .then(
                                                      Cmd.literal("matchsize")
                                                         .then(
                                                            Cmd.argument("on", BoolArgumentType.bool())
                                                               .executes(
                                                                  c -> {
                                                                     MANAGER.config().mobs.matchMobSize = BoolArgumentType.getBool(c, "on");
                                                                     MANAGER.config().save(configFile());
                                                                     Cmd.src(c)
                                                                        .sendFeedback(
                                                                           Component.literal(
                                                                              "[VRoid] Mob avatars "
                                                                                 + (
                                                                                    MANAGER.config().mobs.matchMobSize
                                                                                       ? "are sized to match their mob (gear included)"
                                                                                       : "keep the avatar's own size"
                                                                                 )
                                                                           )
                                                                        );
                                                                     return 1;
                                                                  }
                                                               )
                                                         )
                                                   ))
                                                .then(
                                                   Cmd.literal("add")
                                                      .then(
                                                         Cmd.argument("spec", StringArgumentType.greedyString())
                                                            .suggests(Cmd.suggestions(ENTITY_TYPES))
                                                            .executes(c -> mobsAdd(Cmd.src(c), StringArgumentType.getString(c, "spec")))
                                                      )
                                                ))
                                             .then(Cmd.literal("remove").then(Cmd.argument("type", StringArgumentType.greedyString()).suggests(Cmd.suggestions((ctx, b) -> {
                                                for (String k : MANAGER.config().mobs.randomMobs.keySet()) {
                                                   if (k.startsWith(b.getRemaining())) {
                                                      b.suggest(k);
                                                   }
                                                }

                                                return b.buildFuture();
                                             })).executes(c -> mobsRemove(Cmd.src(c), StringArgumentType.getString(c, "type").trim()))))
                                       ))
                                    .then(
                                       ((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)Cmd.literal("emote").executes(c -> {
                                                Minecraft.getInstance().execute(() -> Minecraft.getInstance().setScreenAndShow(new EmoteScreen()));
                                                return 1;
                                             })).then(Cmd.literal("stop").executes(c -> {
                                                EmotePlayer.stop();
                                                return 1;
                                             })))
                                             .then(
                                                Cmd.literal("loop")
                                                   .then(
                                                      Cmd.argument("on", BoolArgumentType.bool())
                                                         .then(
                                                            Cmd.argument("name", StringArgumentType.greedyString())
                                                               .suggests(Cmd.suggestions((ctx, b) -> {
                                                                  for (String n : EmotePlayer.available().names()) {
                                                                     b.suggest(n);
                                                                  }

                                                                  return b.buildFuture();
                                                               }))
                                                               .executes(
                                                                  c -> {
                                                                     String n = StringArgumentType.getString(c, "name");
                                                                     EmoteSet.Emote em = EmotePlayer.available().get(n);
                                                                     if (em == null) {
                                                                        Cmd.src(c).sendError(Component.literal("[VRoid] No emote called " + n));
                                                                        return 0;
                                                                     }

                                                                     boolean on = BoolArgumentType.getBool(c, "on");
                                                                     String key = em.name().toLowerCase(Locale.ROOT);
                                                                     if (on == em.loop()) {
                                                                        MANAGER.config().emoteLoop.remove(key);
                                                                     } else {
                                                                        MANAGER.config().emoteLoop.put(key, on);
                                                                     }

                                                                     saveConfig();
                                                                     Cmd.src(c)
                                                                        .sendFeedback(
                                                                           Component.literal(
                                                                              "[VRoid] "
                                                                                 + em.name()
                                                                                 + (on ? " repeats until cancelled" : " plays once")
                                                                                 + " (for you and for characters)"
                                                                           )
                                                                        );
                                                                     return 1;
                                                                  }
                                                               )
                                                         )
                                                   )
                                             ))
                                          .then(Cmd.argument("name", StringArgumentType.greedyString()).suggests(Cmd.suggestions((ctx, b) -> {
                                             for (String n : EmotePlayer.available().names()) {
                                                b.suggest(n);
                                             }

                                             return b.buildFuture();
                                          })).executes(c -> {
                                             String n = StringArgumentType.getString(c, "name");
                                             if (EmotePlayer.available().get(n) == null) {
                                                Cmd.src(c).sendError(Component.literal("[VRoid] No emote called " + n));
                                                return 0;
                                             } else {
                                                EmotePlayer.play(n);
                                                return 1;
                                             }
                                          }))
                                    ))
                                 .then(
                                    Cmd.literal("randomplayers")
                                       .then(
                                          Cmd.argument("on", BoolArgumentType.bool())
                                             .executes(
                                                c -> {
                                                   MANAGER.config().randomizeUnassignedPlayers = BoolArgumentType.getBool(c, "on");
                                                   MANAGER.config().save(configFile());
                                                   Cmd.src(c)
                                                      .sendFeedback(
                                                         Component.literal(
                                                            "[VRoid] Random avatars for unassigned players "
                                                               + (MANAGER.config().randomizeUnassignedPlayers ? "on" : "off")
                                                         )
                                                      );
                                                   return 1;
                                                }
                                             )
                                       )
                                 ))
                              .then(
                                 Cmd.literal("zombies")
                                    .then(
                                       Cmd.argument("percent", FloatArgumentType.floatArg(0.0F, 100.0F))
                                          .executes(
                                             c -> {
                                                MANAGER.config().mobs.zombieChance = FloatArgumentType.getFloat(c, "percent") / 100.0F;
                                                MANAGER.config().save(configFile());
                                                Cmd.src(c)
                                                   .sendFeedback(
                                                      Component.literal(
                                                         String.format(
                                                            "[VRoid] %.0f%% of zombies appear as random avatars", MANAGER.config().mobs.zombieChance * 100.0F
                                                         )
                                                      )
                                                   );
                                                return 1;
                                             }
                                          )
                                    )
                              ))
                           .then(((LiteralArgumentBuilder)Cmd.literal("items").executes(c -> {
                              items(Cmd.src(c), null);
                              return 1;
                           })).then(Cmd.argument("player", StringArgumentType.word()).suggests(Cmd.suggestions(PLAYERS)).executes(c -> {
                              items(Cmd.src(c), StringArgumentType.getString(c, "player"));
                              return 1;
                           }))))
                        .then(Cmd.literal("camera").then(Cmd.argument("distance", FloatArgumentType.floatArg(0.5F, 64.0F)).executes(c -> {
                           MANAGER.config().thirdPersonDistance = FloatArgumentType.getFloat(c, "distance");
                           MANAGER.config().save(configFile());
                           Cmd.src(c)
                              .sendFeedback(Component.literal("[VRoid] Third-person camera distance: " + MANAGER.config().thirdPersonDistance + " blocks"));
                           return 1;
                        }))))
                     .then(
                        ((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)Cmd.literal("firstperson")
                                       .then(Cmd.literal("body").then(Cmd.argument("on", BoolArgumentType.bool()).executes(c -> {
                                          MANAGER.config().firstPerson.showBody = BoolArgumentType.getBool(c, "on");
                                          MANAGER.config().save(configFile());
                                          Cmd.src(c)
                                             .sendFeedback(
                                                Component.literal("[VRoid] First-person body " + (MANAGER.config().firstPerson.showBody ? "shown" : "hidden"))
                                             );
                                          return 1;
                                       }))))
                                    .then(Cmd.literal("hand").then(Cmd.argument("hidden", BoolArgumentType.bool()).executes(c -> {
                                       MANAGER.config().firstPerson.hideHand = BoolArgumentType.getBool(c, "hidden");
                                       MANAGER.config().save(configFile());
                                       Cmd.src(c)
                                          .sendFeedback(
                                             Component.literal("[VRoid] First-person arm " + (MANAGER.config().firstPerson.hideHand ? "hidden" : "shown"))
                                          );
                                       return 1;
                                    }))))
                                 .then(
                                    Cmd.literal("items")
                                       .then(
                                          Cmd.argument("inAvatarHands", BoolArgumentType.bool())
                                             .executes(
                                                c -> {
                                                   MANAGER.config().firstPerson.avatarHoldsItems = BoolArgumentType.getBool(c, "inAvatarHands");
                                                   MANAGER.config().save(configFile());
                                                   Cmd.src(c)
                                                      .sendFeedback(
                                                         Component.literal(
                                                            "[VRoid] First-person items "
                                                               + (
                                                                  MANAGER.config().firstPerson.avatarHoldsItems
                                                                     ? "held by the avatar's hands"
                                                                     : "drawn the vanilla way"
                                                               )
                                                         )
                                                      );
                                                   return 1;
                                                }
                                             )
                                       )
                                 ))
                              .then(
                                 Cmd.literal("raise")
                                    .then(
                                       Cmd.argument("degrees", FloatArgumentType.floatArg(0.0F, 160.0F))
                                          .executes(
                                             c -> {
                                                MANAGER.config().firstPerson.holdArmRaise = FloatArgumentType.getFloat(c, "degrees");
                                                MANAGER.config().save(configFile());
                                                Cmd.src(c)
                                                   .sendFeedback(
                                                      Component.literal(
                                                         "[VRoid] First-person holding arm raised " + MANAGER.config().firstPerson.holdArmRaise + " degrees"
                                                      )
                                                   );
                                                return 1;
                                             }
                                          )
                                    )
                              ))
                           .then(Cmd.literal("offset").then(Cmd.argument("blocks", FloatArgumentType.floatArg(-1.0F, 2.0F)).executes(c -> {
                              MANAGER.config().firstPerson.bodyOffset = FloatArgumentType.getFloat(c, "blocks");
                              MANAGER.config().save(configFile());
                              Cmd.src(c).sendFeedback(Component.literal("[VRoid] First-person body offset: " + MANAGER.config().firstPerson.bodyOffset));
                              return 1;
                           })))
                     ))
                  .then(((LiteralArgumentBuilder)Cmd.literal("speed").executes(c -> {
                     AnimationSpeeds sp = MANAGER.config().animationSpeeds;
                     Cmd.src(c).sendFeedback(Component.literal("[VRoid] global x" + sp.global + ", " + sp.clips));
                     return 1;
                  })).then(Cmd.argument("animation", StringArgumentType.word()).suggests(Cmd.suggestions((ctx, b) -> {
                     b.suggest("global");

                     for (String n : MANAGER.config().animationSpeeds.clips.keySet()) {
                        b.suggest(n);
                     }

                     return b.buildFuture();
                  })).then(Cmd.argument("multiplier", FloatArgumentType.floatArg(0.0F, 10.0F)).executes(c -> {
                     String a = StringArgumentType.getString(c, "animation");
                     float m = FloatArgumentType.getFloat(c, "multiplier");
                     AnimationSpeeds sp = MANAGER.config().animationSpeeds;
                     if (a.equalsIgnoreCase("global")) {
                        sp.global = m;
                     } else {
                        String key = a;

                        for (String n : sp.clips.keySet()) {
                           if (n.equalsIgnoreCase(a)) {
                              key = n;
                           }
                        }

                        sp.clips.put(key, m);
                     }

                     MANAGER.config().save(configFile());
                     Cmd.src(c).sendFeedback(Component.literal("[VRoid] " + a + " playback x" + m));
                     return 1;
                  })))))
               .then(Cmd.literal("toggle").executes(c -> {
                  ModConfig cfg = MANAGER.config();
                  cfg.enabled = !cfg.enabled;
                  cfg.save(configFile());
                  Cmd.src(c).sendFeedback(Component.literal("[VRoid] Avatars " + (cfg.enabled ? "enabled" : "disabled")));
                  return 1;
               })))
            .then(Cmd.literal("wetvariant").then(Cmd.argument("enabled", BoolArgumentType.bool()).executes(c -> {
               ModConfig cfg = MANAGER.config();
               cfg.wetVariantEnabled = BoolArgumentType.getBool(c, "enabled");
               cfg.save(configFile());
               Cmd.src(c).sendFeedback(Component.literal("[VRoid] Wet variant " + (cfg.wetVariantEnabled ? "enabled" : "disabled")));
               return 1;
            }))))
         .then(
            Cmd.literal("setwet")
               .then(
                  ((RequiredArgumentBuilder)Cmd.argument("wet", BoolArgumentType.bool()).executes(c -> setWet(c, null)))
                     .then(
                        Cmd.argument("player", StringArgumentType.word()).suggests(Cmd.suggestions(PLAYERS)).executes(c -> setWet(c, StringArgumentType.getString(c, "player")))
                     )
               )
         );
   }

   private static Object[] resolvePlayer(String name) {
      Minecraft mc = Minecraft.getInstance();
      if (name == null) {
         return mc.player == null ? null : new Object[]{mc.player.getUUID(), mc.player.getGameProfile().name()};
      }

      ClientPacketListener conn = mc.getConnection();
      PlayerInfo info = conn == null ? null : conn.getPlayerInfoIgnoreCase(name);
      if (info != null) {
         return new Object[]{info.getProfile().id(), info.getProfile().name()};
      }

      for (Entry<String, ModConfig.Assignment> e : MANAGER.config().players.entrySet()) {
         if (e.getValue().name.equalsIgnoreCase(name)) {
            return new Object[]{UUID.fromString(e.getKey()), e.getValue().name};
         }
      }

      return null;
   }

   private static int assign(CommandContext<Object> c, String avatar, String player) {
      Object[] who = resolvePlayer(player);
      if (who == null) {
         Cmd.src(c).sendError(Component.literal("[VRoid] Unknown player " + player));
         return 0;
      } else {
         boolean none = avatar.equalsIgnoreCase("none") || avatar.equalsIgnoreCase("vanilla");
         AvatarPack pack = MANAGER.pack(avatar);
         if (none || pack != null && pack.usable()) {
            ModConfig cfg = MANAGER.config();
            cfg.players.put(who[0].toString(), new ModConfig.Assignment((String)who[1], none ? "none" : pack.name));
            cfg.save(configFile());
            Cmd.src(c).sendFeedback(Component.literal("[VRoid] " + who[1] + " now appears as " + (none ? "their normal skin" : pack.name) + " (only for you)"));
            return 1;
         } else {
            Cmd.src(c).sendError(Component.literal("[VRoid] No usable avatar '" + avatar + "'. Use /vroid list."));
            return 0;
         }
      }
   }

   private static int clear(CommandContext<Object> c, String player) {
      Object[] who = resolvePlayer(player);
      if (who == null) {
         Cmd.src(c).sendError(Component.literal("[VRoid] Unknown player " + player));
         return 0;
      } else {
         MANAGER.config().players.remove(who[0].toString());
         MANAGER.config().save(configFile());
         String now = MANAGER.avatarFor((UUID)who[0]);
         Cmd.src(c).sendFeedback(Component.literal("[VRoid] Cleared " + who[1] + " (now: " + (now == null ? "normal skin" : now) + ")"));
         return 1;
      }
   }

   private static int setWet(CommandContext<Object> c, String player) {
      Object[] who = resolvePlayer(player);
      if (who == null) {
         Cmd.src(c).sendError(Component.literal("[VRoid] Unknown player " + player));
         return 0;
      } else {
         boolean wet = BoolArgumentType.getBool(c, "wet");
         MANAGER.state((UUID)who[0]).wetness().set(wet);
         Cmd.src(c).sendFeedback(Component.literal("[VRoid] " + who[1] + " wet state forced to " + wet));
         return 1;
      }
   }

   private static void list(Cmd.Source src) {
      List<AvatarPack> packs = MANAGER.packs();
      if (packs.isEmpty()) {
         src.sendFeedback(Component.literal("[VRoid] No avatars. Put a folder with avatar.vrm in " + dir().resolve("avatars") + " and run /vroid reload."));
      }

      for (AvatarPack p : packs) {
         ResourceSet drySet = p.dry;
         ResourceSet wetSet = p.wet;
         if (p.hasVariants()) {
            src.sendFeedback(
               Component.literal(
                  "[VRoid] "
                     + p.name
                     + " variants: "
                     + String.join(", ", p.variantIds)
                     + (p.wetVariantIds.isEmpty() ? "" : " (wet: " + String.join(", ", p.wetVariantIds) + ")")
               )
            );
         }

         if (drySet == null) {
            src.sendFeedback(
               Component.literal(
                  "[VRoid] " + p.name + (p.usable() ? " (not loaded - loads when first shown)" : " (NO AVATAR MODEL)") + (p.hasWet() ? ", has wet/" : "")
               )
            );
         } else {
            int dry = drySet.armor.size();
            int wet = wetSet == null ? 0 : wetSet.armor.size();
            src.sendFeedback(
               Component.literal(
                  "[VRoid] "
                     + p.name
                     + (p.usable() ? "" : " (NO AVATAR MODEL)")
                     + ": "
                     + dry
                     + " armor"
                     + (
                        p.hasWet()
                           ? (wetSet != null ? ", wet: " + (wetSet.avatar != null ? "avatar + " : "") + wet + " armor" : ", has wet/ (not loaded yet)")
                           : ""
                     )
               )
            );
         }
      }

      Minecraft mc = Minecraft.getInstance();
      if (mc.player != null) {
         src.sendFeedback(Component.literal("[VRoid] you: " + orSkin(MANAGER.avatarFor(mc.player.getUUID()))));
      }

      for (Entry<String, ModConfig.Assignment> e : MANAGER.config().players.entrySet()) {
         if (mc.player == null || !e.getKey().equals(mc.player.getUUID().toString())) {
            src.sendFeedback(
               Component.literal(
                  "[VRoid] " + e.getValue().name + ": " + e.getValue().avatar + (e.getValue().variant != null ? " (variant " + e.getValue().variant + ")" : "")
               )
            );
         }
      }
   }

   private static String orSkin(String s) {
      return s == null ? "normal skin" : s;
   }

   private static void status(Cmd.Source src, String player) {
      Object[] who = resolvePlayer(player);
      if (who == null) {
         src.sendError(Component.literal("[VRoid] Unknown player " + player));
      } else {
         UUID id = (UUID)who[0];
         ModConfig cfg = MANAGER.config();
         String avatar = MANAGER.avatarFor(id);
         AvatarPack p = MANAGER.pack(avatar);
         String variant = p != null && p.hasVariants() ? MANAGER.variantFor(id, AvatarManager.Subject.PLAYER) : null;
         src.sendFeedback(
            Component.literal(
               "[VRoid] "
                  + who[1]
                  + ": "
                  + orSkin(avatar)
                  + (p != null && p.hasVariants() ? (variant != null ? " variant " + variant : " (default model)") : "")
                  + (cfg.enabled ? "" : " (mod disabled)")
            )
         );
         if (p != null) {
            src.sendFeedback(
               Component.literal(
                  "[VRoid] wet variant " + (cfg.wetVariantEnabled ? "enabled" : "disabled") + (p.hasWet() ? "" : " (this avatar has no wet/ folder)")
               )
            );
            AvatarManager.PlayerState st = MANAGER.state(id);
            if (st.wetness().isWet()) {
               double secs = st.wetness().secondsRemaining(cfg.dryingTicks());
               src.sendFeedback(
                  Component.literal(String.format("[VRoid] Wet. Dry in ~%d:%02d (rate x%.2f)", (int)secs / 60, (int)secs % 60, st.wetness().lastRate()))
               );
            } else {
               src.sendFeedback(Component.literal("[VRoid] Dry."));
            }

            AvatarRuntime rt = st.lastRuntime();
            if (rt != null) {
               String picked = rt.pickedExpression();
               String used = rt.currentExpression();
               String msg = "[VRoid] expression: " + picked + (used.equals(picked) ? "" : " -> uses \"" + used + "\"");
               if (!picked.equals("neutral") && used.equals("neutral")) {
                  msg = msg + " (model has no matching expression; it has " + rt.expressionNames() + ", see expressions.names in config.json)";
               }

               src.sendFeedback(Component.literal(msg));
            }
         }

         if (cfg.loadError != null) {
            src.sendFeedback(Component.literal("[VRoid] error: " + cfg.loadError));
         }

         for (String e : lastErrors) {
            src.sendFeedback(Component.literal("[VRoid] error: " + e));
         }
      }
   }

   private static void openWorldFile() {
      Minecraft mc = Minecraft.getInstance();
      IntegratedServer server = mc.getSingleplayerServer();
      String file;
      String name;
      if (server != null) {
         Path root = server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize();
         String folder = root.getFileName() != null ? root.getFileName().toString() : server.getWorldData().getLevelName();
         file = WorldMobStore.fileNameFor(true, folder);
         name = server.getWorldData().getLevelName() + " (singleplayer: " + folder + ")";
      } else {
         ServerData sd = mc.getCurrentServer();
         String ip = sd != null && sd.ip != null ? sd.ip : "unknown";
         file = WorldMobStore.fileNameFor(false, ip);
         name = (sd != null && sd.name != null ? sd.name + " " : "") + "(" + ip + ")";
      }

      WorldMobStore store = WorldMobStore.open(dir().resolve("worlds"), file, name);
      if (store.loadError != null) {
         LOGGER.warn("[vroidmodel] {}", store.loadError);
         if (mc.player != null) {
            mc.player.sendSystemMessage(Component.literal("[VRoid] error: " + store.loadError));
         }
      }

      MANAGER.setWorld(store);
      SocialEngine.openWorld(dir().resolve("worlds"), file, name);
      LOGGER.info("[vroidmodel] mob avatars for {}: worlds/{} ({} mobs)", new Object[]{name, file, store.size()});
   }

   private static LivingEntity nearestMob() {
      Minecraft mc = Minecraft.getInstance();
      if (mc.player != null && mc.level != null) {
         if (mc.crosshairPickEntity instanceof LivingEntity le && !(le instanceof Player)) {
            return le;
         } else {
            LivingEntity best = null;
            double bestD = 1024.0;

            for (Entity e : mc.level.entitiesForRendering()) {
               if (e instanceof LivingEntity le && !(e instanceof Player) && e.isAlive()) {
                  double d = e.distanceToSqr(mc.player);
                  if (d < bestD) {
                     bestD = d;
                     best = le;
                  }
               }
            }

            return best;
         }
      } else {
         return null;
      }
   }

   private static String describeMob(LivingEntity e) {
      return e.getName().getString() + " (" + BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()) + ")";
   }

   private static int mob(Cmd.Source src, String avatar, String variant) {
      LivingEntity e = nearestMob();
      if (e == null) {
         src.sendError(Component.literal("[VRoid] No mob within 32 blocks"));
         return 0;
      }

      String type = BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).toString();
      if (variant != null && !variant.equalsIgnoreCase("random") && !variant.equalsIgnoreCase("default")) {
         AvatarPack p = MANAGER.pack(avatar);
         String id = p == null ? null : p.variantId(variant);
         if (id == null) {
            src.sendError(
               Component.literal(
                  "[VRoid] "
                     + avatar
                     + " has no variant '"
                     + variant
                     + "'"
                     + (p != null && p.hasVariants() ? " (it has: " + String.join(", ", p.variantIds) + ")" : "")
               )
            );
            return 0;
         }

         variant = id;
      }

      String chosen = MANAGER.assignMob(e.getUUID(), type, avatar, variant);
      if (chosen == null) {
         src.sendError(Component.literal("[VRoid] Unknown avatar: " + avatar + " (see /vroid list)"));
         return 0;
      } else {
         src.sendFeedback(
            Component.literal(
               "[VRoid] "
                  + describeMob(e)
                  + (
                     chosen.equals("none")
                        ? " now shows its normal model (only for you)"
                        : " now appears as " + chosen + (variant != null ? " (variant " + variant + ")" : "") + " (only for you)"
                  )
            )
         );
         return 1;
      }
   }

   private static CompletableFuture<Suggestions> suggestVariants(AvatarPack p, SuggestionsBuilder b) {
      String rem = b.getRemaining().toLowerCase(Locale.ROOT);
      List<String> all = new ArrayList<>(List.of("default", "random"));
      if (p != null) {
         all.addAll(p.variantIds);
      }

      for (String v : all) {
         String shown = v.matches("[0-9A-Za-z_.+-]+") ? v : "\"" + v + "\"";
         if (shown.toLowerCase(Locale.ROOT).startsWith(rem)) {
            b.suggest(shown);
         }
      }

      return b.buildFuture();
   }

   private static int variant(CommandContext<Object> c, String variant, String player) {
      Object[] who = resolvePlayer(player);
      if (who == null) {
         Cmd.src(c).sendError(Component.literal("[VRoid] Unknown player " + player));
         return 0;
      }

      UUID id = (UUID)who[0];
      String avatar = MANAGER.avatarFor(id);
      AvatarPack p = MANAGER.pack(avatar);
      if (p == null) {
         Cmd.src(c).sendError(Component.literal("[VRoid] " + who[1] + " has no avatar (use /vroid set first)"));
         return 0;
      }

      String stored;
      if (variant.equalsIgnoreCase("default")) {
         stored = null;
      } else if (variant.equalsIgnoreCase("random")) {
         stored = "random";
      } else {
         stored = p.variantId(variant);
         if (stored == null) {
            Cmd.src(c)
               .sendError(
                  Component.literal(
                     "[VRoid] "
                        + p.name
                        + " has no variant '"
                        + variant
                        + "'"
                        + (p.hasVariants() ? " (it has: " + String.join(", ", p.variantIds) + ")" : " (add avatar~<name>.vrm files to its folder)")
                  )
               );
            return 0;
         }
      }

      ModConfig cfg = MANAGER.config();
      ModConfig.Assignment old = cfg.players.get(id.toString());
      String keep = old != null && old.avatar != null && !old.avatar.isEmpty() ? old.avatar : p.name;
      cfg.players.put(id.toString(), new ModConfig.Assignment((String)who[1], keep, stored));
      cfg.save(configFile());
      Cmd.src(c)
         .sendFeedback(
            Component.literal(
               "[VRoid] "
                  + who[1]
                  + " now uses "
                  + p.name
                  + " "
                  + (stored == null ? "(default model)" : (stored.equals("random") ? "with a random variant" : "variant " + stored))
                  + " (only for you)"
            )
         );
      return 1;
   }

   private static void mobsList(Cmd.Source src) {
      ModConfig.Mobs m = MANAGER.config().mobs;
      src.sendFeedback(Component.literal(String.format("[VRoid] zombies (%.0f%%): %s", m.zombieChance * 100.0F, String.join(", ", m.zombieTypes.keySet()))));
      if (m.randomMobs.isEmpty()) {
         src.sendFeedback(
            Component.literal(
               "[VRoid] No other mob types. Add one with /vroid mobs add <type|this> [percent] [#tint] [zombie] [metal[=#hex]] [glow[=0..1]] [size=x]"
            )
         );
      }

      for (Entry<String, ModConfig.RandomMob> e : m.randomMobs.entrySet()) {
         ModConfig.RandomMob r = e.getValue();
         src.sendFeedback(Component.literal(String.format("[VRoid] %s: %s%%%s", e.getKey(), trimNum(r.chance * 100.0F), describeRule(r))));
      }

      src.sendFeedback(
         Component.literal(
            "[VRoid] Mob avatars "
               + (m.matchMobSize ? "match each mob's size" : "keep the avatar's own size")
               + (m.mobSizeScale != 1.0F ? " (x" + trimNum(m.mobSizeScale) + ")" : "")
         )
      );
   }

   private static String describeRule(ModConfig.RandomMob r) {
      return (r.tint.isBlank() ? "" : ", tint " + r.tint)
         + (r.zombieStyle ? ", zombie style" : "")
         + (r.metallic.isBlank() ? "" : ", metallic " + r.metallic)
         + (r.glow > 0.0F ? ", glow " + trimNum(r.glow) : "")
         + (r.scale != 1.0F ? ", size x" + trimNum(r.scale) : "");
   }

   private static String trimNum(float v) {
      return v == Math.rint(v) ? String.valueOf((int)v) : String.format(Locale.ROOT, "%.2f", v);
   }

   private static int mobsAdd(Cmd.Source src, String spec) {
      String[] parts = spec.trim().split("\\s+");
      if (parts.length != 0 && !parts[0].isEmpty()) {
         String type = parts[0].toLowerCase(Locale.ROOT);
         if (type.equals("this")) {
            LivingEntity e = nearestMob();
            if (e == null) {
               src.sendError(Component.literal("[VRoid] No mob within 32 blocks"));
               return 0;
            }

            type = BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).toString();
         } else if (!type.contains(":") && !type.contains("*")) {
            type = "minecraft:" + type;
         }

         if (type.equals("minecraft:player")) {
            src.sendError(Component.literal("[VRoid] Players are set with /vroid set or /vroid randomplayers"));
            return 0;
         }

         ModConfig.Mobs m = MANAGER.config().mobs;
         ModConfig.RandomMob old = m.randomMobs.get(type);
         float chance = old != null ? old.chance : (m.zombieChance > 0.0F ? m.zombieChance : 0.1F);
         String tint = old != null ? old.tint : "";
         boolean zombieStyle = old != null && old.zombieStyle;
         float size = old != null ? old.scale : 1.0F;
         float glow = old != null ? old.glow : 0.0F;
         String metal = old != null ? old.metallic : "";

         for (int i = 1; i < parts.length; i++) {
            String a = parts[i];
            String al = a.toLowerCase(Locale.ROOT);

            try {
               label180: {
                  if (!al.equals("metal") && !al.equals("metallic")) {
                     if (!al.startsWith("metal=") && !al.startsWith("metallic=")) {
                        if (al.equals("nometal")) {
                           metal = "";
                           continue;
                        }

                        if (!al.equals("glow") && !al.equals("glowing")) {
                           if (al.startsWith("glow=")) {
                              glow = Math.max(0.0F, Math.min(1.0F, Float.parseFloat(a.substring(5))));
                              continue;
                           }

                           if (al.equals("noglow")) {
                              glow = 0.0F;
                              continue;
                           }

                           if (!al.startsWith("size=") && !al.startsWith("scale=")) {
                              break label180;
                           }

                           size = Float.parseFloat(a.substring(a.indexOf(61) + 1));
                           if (!(size <= 0.01F) && !(size > 100.0F)) {
                              continue;
                           }

                           throw new NumberFormatException();
                        }

                        glow = 1.0F;
                        continue;
                     }

                     String hx = a.substring(a.indexOf(61) + 1);
                     if (!hx.matches("#?[0-9A-Fa-f]{6}")) {
                        throw new NumberFormatException();
                     }

                     metal = (hx.startsWith("#") ? hx : "#" + hx).toUpperCase(Locale.ROOT);
                     continue;
                  }

                  metal = "#E6EBF0";
                  continue;
               }
            } catch (NumberFormatException ex) {
               src.sendError(Component.literal("[VRoid] Not understood: " + a + " (metal=#RRGGBB, glow=0..1, size=0.01..100)"));
               return 0;
            }

            if (a.startsWith("#")) {
               if (!a.matches("#[0-9A-Fa-f]{6}")) {
                  src.sendError(Component.literal("[VRoid] Tint must look like #A0C080"));
                  return 0;
               }

               tint = a.toUpperCase(Locale.ROOT);
            } else if (a.equalsIgnoreCase("zombie")) {
               zombieStyle = true;
            } else if (a.equalsIgnoreCase("normal")) {
               zombieStyle = false;
            } else if (a.equalsIgnoreCase("notint")) {
               tint = "";
            } else {
               try {
                  float pct = Float.parseFloat(a.endsWith("%") ? a.substring(0, a.length() - 1) : a);
                  if (pct < 0.0F || pct > 100.0F) {
                     throw new NumberFormatException();
                  }

                  chance = pct / 100.0F;
               } catch (NumberFormatException ex) {
                  src.sendError(
                     Component.literal("[VRoid] Not understood: " + a + " (expected a percent 0-100, #tint, zombie, normal, metal[=#hex], glow[=0..1], size=x)")
                  );
                  return 0;
               }
            }
         }

         boolean known = type.contains("*") || BuiltInRegistries.ENTITY_TYPE.containsKey(Identifier.tryParse(type));
         ModConfig.RandomMob rule = new ModConfig.RandomMob(chance, tint, zombieStyle);
         rule.scale = size;
         rule.glow = glow;
         rule.metallic = metal;
         m.randomMobs.put(type, rule);
         MANAGER.config().save(configFile());
         src.sendFeedback(
            Component.literal(
               String.format("[VRoid] %s%% of %s now appear as random avatars%s (only for you)", trimNum(chance * 100.0F), type, describeRule(rule))
            )
         );
         if (!known) {
            src.sendFeedback(Component.literal("[VRoid] Note: " + type + " is not a known entity type right now (is the mod installed?). Saved anyway."));
         }

         if (MANAGER.packs().isEmpty()) {
            src.sendFeedback(Component.literal("[VRoid] Note: no avatars are loaded yet."));
         }

         return 1;
      } else {
         src.sendError(Component.literal("[VRoid] Usage: /vroid mobs add <type|this> [percent] [#tint] [zombie] [metal[=#hex]] [glow[=0..1]] [size=x]"));
         return 0;
      }
   }

   private static int mobsRemove(Cmd.Source src, String type) {
      ModConfig.Mobs m = MANAGER.config().mobs;
      String key = null;

      for (String k : m.randomMobs.keySet()) {
         if (k.equalsIgnoreCase(type) || k.equalsIgnoreCase("minecraft:" + type)) {
            key = k;
         }
      }

      if (key == null) {
         src.sendError(Component.literal("[VRoid] " + type + " is not in the list (see /vroid mobs)"));
         return 0;
      } else {
         m.randomMobs.remove(key);
         MANAGER.config().save(configFile());
         src.sendFeedback(
            Component.literal("[VRoid] " + key + " no longer appears as random avatars" + (MANAGER.isZombieType(key) ? " beyond the zombie chance" : ""))
         );
         return 1;
      }
   }

   private static int mobClear(Cmd.Source src) {
      LivingEntity e = nearestMob();
      if (e == null) {
         src.sendError(Component.literal("[VRoid] No mob within 32 blocks"));
         return 0;
      } else {
         boolean had = MANAGER.clearMob(e.getUUID());
         src.sendFeedback(
            Component.literal(
               "[VRoid] "
                  + describeMob(e)
                  + (had ? ": assignment removed" : ": had no assignment")
                  + (
                     MANAGER.randomByType(e.getUUID(), BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).toString())
                        ? " (its type rolls random avatars, so it keeps one)"
                        : ""
                  )
            )
         );
         return 1;
      }
   }

   private static void items(Cmd.Source src, String player) {
      Object[] who = resolvePlayer(player);
      if (who == null) {
         src.sendError(Component.literal("[VRoid] Unknown player " + player));
      } else {
         UUID id = (UUID)who[0];
         List<AvatarManager.Worn> worn = VrmRenderBridge.LAST_WORN.getOrDefault(id, List.of());

         for (String line : MANAGER.describe(id, worn)) {
            src.sendFeedback(Component.literal("[VRoid] " + line));
         }

         if (worn.isEmpty()) {
            src.sendFeedback(Component.literal("[VRoid] No armor seen yet (the player must be rendered, e.g. third person for yourself)."));
         }

         AvatarPack p = MANAGER.pack(MANAGER.avatarFor(id));
         if (p != null && p.dry != null) {
            src.sendFeedback(
               Component.literal(
                  "[VRoid] armor files: "
                     + String.join(", ", p.dry.armor.keySet())
                     + (p.wet != null ? " | wet: " + String.join(", ", p.wet.armor.keySet()) : "")
               )
            );
         }
      }
   }

   public static void reload(Consumer<String> feedback) {
      if (loading) {
         feedback.accept("Already loading...");
      } else {
         loading = true;
         Thread t = new Thread(
            () -> {
               try {
                  Path dir = dir();
                  ModConfig cfg = ModConfig.load(configFile());
                  discoverAvatars(cfg, dir);
                  NormalSmoother.angleDeg = cfg.smoothNormals ? cfg.smoothingAngle : 0.0F;
                  PaletteMap.recolor = "recolor".equalsIgnoreCase(cfg.fallbackArmorColorMode);
                  TextureUploader.maxSize = cfg.performance.maxTextureSize > 0 ? cfg.performance.maxTextureSize : 16384;
                  List<AvatarPack> packs = new ArrayList<>();
                  List<String> errors = new ArrayList<>();
                  if (cfg.loadError != null) {
                     errors.add(cfg.loadError);
                  }

                  AnimationLibrary baseAnims = AnimationLibrary.builtin().loadFolder(dir.resolve("animations"));
                  errors.addAll(baseAnims.errors);
                  errors.addAll(baseAnims.notes);
                  List<String> animInfo = new ArrayList<>();
                  AnimationLibrary zombieBase = new AnimationLibrary().loadFolder(dir.resolve("zombie_overrides"));
                  errors.addAll(zombieBase.errors);
                  errors.addAll(zombieBase.notes);
                  if (!zombieBase.overrides.isEmpty()) {
                     animInfo.add("zombie animation overrides: " + String.join(", ", zombieBase.overrides.keySet()));
                  }

                  Map<String, AnimationLibrary> mobBase = loadMobOverrides(dir.resolve("mob_overrides"), errors, animInfo, "");
                  errors.addAll(SocialEngine.loadDialogue(dir.resolve("dialogue")));
                  EmoteSet emoteBase = new EmoteSet().loadFolder(dir.resolve("emotes"));
                  errors.addAll(emoteBase.errors);
                  sharedEmotes = emoteBase;
                  if (emoteBase.size() > 0) {
                     animInfo.add(emoteBase.size() + " emote(s): " + String.join(", ", emoteBase.names()));
                  }

                  for (String entry : cfg.avatars) {
                     Path folder = resolveFolder(dir, entry);
                     if (folder == null) {
                        errors.add("avatar folder not found: " + entry);
                     } else {
                        AvatarPack p = AvatarPack.scan(folder.getFileName().toString(), folder);

                        try {
                           if (!Files.isDirectory(folder.resolve("animations"))) {
                              Files.createDirectories(folder.resolve("overrides"));
                           }
                        } catch (IOException var20) {
                        }

                        Set<String> before = new HashSet<>(baseAnims.overrides.keySet());
                        p.animations = baseAnims.copy().loadFolder(folder.resolve("animations")).loadFolder(folder.resolve("overrides"));
                        errors.addAll(p.animations.errors);
                        errors.addAll(p.animations.notes);
                        AnimationLibrary zOwn = new AnimationLibrary().loadFolder(folder.resolve("zombie_overrides"));
                        errors.addAll(zOwn.errors);
                        p.zombieAnimations = p.animations.copy().putAll(zombieBase).putAll(zOwn);
                        p.mobOverridesShared = mobBase;
                        p.mobOverridesOwn = loadMobOverrides(folder.resolve("mob_overrides"), errors, animInfo, p.name + " ");
                        if (p.hasVariants()) {
                           animInfo.add(
                              p.name
                                 + " base-model variants: "
                                 + String.join(", ", p.variantIds)
                                 + (p.wetVariantIds.isEmpty() ? "" : " (wet: " + String.join(", ", p.wetVariantIds) + ")")
                           );
                        }

                        EmoteSet ownEmotes = new EmoteSet().loadFolder(folder.resolve("emotes"));
                        errors.addAll(ownEmotes.errors);
                        p.emotes = emoteBase.copy().putAll(ownEmotes);
                        if (ownEmotes.size() > 0) {
                           animInfo.add(p.name + " emotes: " + String.join(", ", ownEmotes.names()));
                        }

                        if (!zOwn.overrides.isEmpty()) {
                           animInfo.add(p.name + " zombie animation overrides: " + String.join(", ", zOwn.overrides.keySet()));
                        }

                        List<String> own = new ArrayList<>();

                        for (Entry<String, String> e : p.animations.overrides.entrySet()) {
                           if (!before.contains(e.getKey()) || !e.getValue().equals(baseAnims.overrides.get(e.getKey()))) {
                              own.add(e.getKey());
                           }
                        }

                        if (!own.isEmpty()) {
                           animInfo.add(p.name + " animation overrides: " + String.join(", ", own));
                        }

                        packs.add(p);
                        errors.addAll(p.errors);
                     }
                  }

                  Minecraft.getInstance()
                     .execute(
                        () -> {
                           try {
                              boolean hadLegacy = cfg.mobs.assigned != null;
                              TextureUploader.releaseAll();
                              MANAGER.install(cfg, packs);
                              int moved = MANAGER.moveLegacyMobs(
                                 WorldMobStore.open(dir.resolve("worlds"), "_from_old_config.json", "(mobs from config.json, moved to their world when seen)")
                              );
                              if (hadLegacy) {
                                 cfg.save(configFile());
                              }

                              if (moved > 0) {
                                 feedback.accept(moved + " mob avatar(s) moved out of config.json; each is saved to its world's file when seen");
                              }

                              int usable = 0;

                              for (AvatarPack px : packs) {
                                 if (px.usable()) {
                                    usable++;
                                 }
                              }

                              feedback.accept(
                                 packs.isEmpty()
                                    ? "No avatars: create " + dir.resolve("avatars").resolve("<Name>").resolve("avatar.vrm") + " then /vroid reload"
                                    : "Loaded " + usable + " avatar(s): " + String.join(", ", packs.stream().map(pxx -> pxx.name).toList())
                              );

                              for (String info : animInfo) {
                                 feedback.accept(info);
                              }

                              for (String ex : errors) {
                                 feedback.accept("Error: " + ex);
                              }

                              lastErrors = errors;
                              pendingProblems = !errors.isEmpty();
                           } catch (Exception ex) {
                              LOGGER.error("[vroidmodel] install failed", ex);
                              feedback.accept("Install failed: " + ex);
                           } finally {
                              loading = false;
                           }
                        }
                     );
               } catch (Throwable e) {
                  LOGGER.error("[vroidmodel] load failed", e);
                  loading = false;
                  Minecraft.getInstance().execute(() -> feedback.accept("Load failed: " + e));
               }
            },
            "VRoid avatar loader"
         );
         t.setDaemon(true);
         t.start();
      }
   }

   private static Path resolveFolder(Path dir, String entry) {
      for (Path p : new Path[]{dir.resolve("avatars").resolve(entry), dir.resolve(entry), Path.of(entry)}) {
         if (Files.isDirectory(p)) {
            return p.normalize();
         }
      }

      return null;
   }

   private static void discoverAvatars(ModConfig cfg, Path dir) {
      if (cfg.avatars.isEmpty()) {
         Path avatars = dir.resolve("avatars");

         try {
            Files.createDirectories(avatars);
            Path legacy = dir.resolve("avatar.vrm");
            Path def = avatars.resolve("default");
            if (Files.isRegularFile(legacy) && !Files.exists(def)) {
               Files.createDirectories(def.resolve("armor"));
               Files.copy(legacy, def.resolve("avatar.vrm"), StandardCopyOption.REPLACE_EXISTING);
               Path legacyWet = dir.resolve("wet").resolve("avatar.vrm");
               if (Files.isRegularFile(legacyWet)) {
                  Files.createDirectories(def.resolve("wet").resolve("armor"));
                  Files.copy(legacyWet, def.resolve("wet").resolve("avatar.vrm"), StandardCopyOption.REPLACE_EXISTING);
               }

               LOGGER.info("[vroidmodel] copied your old avatar into {}", def);
            }

            try (DirectoryStream<Path> ds = Files.newDirectoryStream(avatars)) {
               for (Path p : ds) {
                  if (Files.isDirectory(p)) {
                     cfg.avatars.add(p.getFileName().toString());
                  }
               }
            }

            Collections.sort(cfg.avatars);
            if (!cfg.avatars.isEmpty()) {
               cfg.save(configFile());
            }
         } catch (IOException e) {
            LOGGER.warn("[vroidmodel] avatar discovery failed: {}", e.toString());
         }
      }
   }

   private static Map<String, AnimationLibrary> loadMobOverrides(Path root, List<String> errors, List<String> info, String who) {
      Map<String, AnimationLibrary> out = new HashMap<>();
      if (!Files.isDirectory(root)) {
         return out;
      }

      try (DirectoryStream<Path> ds = Files.newDirectoryStream(root)) {
         for (Path sub : ds) {
            if (Files.isDirectory(sub)) {
               AnimationLibrary lib = new AnimationLibrary().loadFolder(sub);
               errors.addAll(lib.errors);
               if (!lib.overrides.isEmpty()) {
                  String key = sub.getFileName().toString().toLowerCase(Locale.ROOT).replace(':', '_');
                  out.put(key, lib);
                  info.add(who + "mob animation overrides for " + key + ": " + String.join(", ", lib.overrides.keySet()));
               }
            }
         }
      } catch (IOException e) {
         errors.add(root + ": " + e.getMessage());
      }

      return out;
   }

   private static void prepareFolders() {
      Path dir = dir();

      try {
         Files.createDirectories(dir.resolve("avatars"));
         Files.createDirectories(dir.resolve("animations"));
         Files.createDirectories(dir.resolve("zombie_overrides"));
         Files.createDirectories(dir.resolve("mob_overrides"));
         Files.createDirectories(dir.resolve("emotes"));
         Files.createDirectories(dir.resolve("dialogue"));
         copyResource("my_lines.json.example", dir.resolve("dialogue").resolve("my_lines.json.example"));
         Files.deleteIfExists(dir.resolve("README.txt"));
         copyResource("README.txt", dir.resolve("README.txt"));
         copyResource("avatar.json.example", dir.resolve("avatars").resolve("avatar.json.example"));
      } catch (IOException e) {
         LOGGER.warn("[vroidmodel] could not create {}: {}", dir, e.toString());
      }
   }

   private static void copyResource(String name, Path target) throws IOException {
      if (!Files.exists(target)) {
         try (InputStream in = VRoidModelClient.class.getResourceAsStream("/assets/vroidmodel/defaults/" + name)) {
            if (in != null) {
               Files.copy(in, target);
            }
         }
      }
   }
}
