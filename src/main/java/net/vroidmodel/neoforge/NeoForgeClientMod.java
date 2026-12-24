package net.vroidmodel.neoforge;

import com.mojang.brigadier.CommandDispatcher;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.function.Consumer;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.KeyMapping.Category;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.vroidmodel.client.VRoidModelClient;

@Mod(value = "vroidmodel", dist = Dist.CLIENT)
public final class NeoForgeClientMod {
   private static final String CLIENT_EVENT = "net.neoforged.neoforge.client.event.";
   private static final String PLAYER_EVENT = "net.neoforged.neoforge.event.entity.player.";
   private static final Object FAILED = new Object();

   public NeoForgeClientMod(IEventBus modBus) {
      VRoidModelClient.init(configDir());
      Object gameBus = gameBus();
      listen(modBus, "net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent", e -> {
         Category cat = new Category(Identifier.fromNamespaceAndPath("vroidmodel", "main"));
         if (call(e, "registerCategory", new Class[]{Category.class}, cat) != FAILED) {
            VRoidModelClient.useKeyCategory(cat);
         }

         for (KeyMapping k : VRoidModelClient.keyMappings()) {
            call(e, "register", new Class[]{KeyMapping.class}, k);
         }
      });
      listen(gameBus, "net.neoforged.neoforge.client.event.ClientTickEvent$Post", e -> VRoidModelClient.onEndTick(Minecraft.getInstance()));
      listen(gameBus, "net.neoforged.neoforge.client.event.RegisterClientCommandsEvent", e -> {
         if (call(e, "getDispatcher", new Class[0]) instanceof CommandDispatcher<?> dispatcher) {
            registerCommands(dispatcher);
         }
      });
      listen(gameBus, "net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent$LoggingIn", e -> VRoidModelClient.onJoin());
      listen(gameBus, "net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent$LoggingOut", e -> VRoidModelClient.onDisconnect());
      listen(gameBus, "net.neoforged.neoforge.event.entity.player.AttackEntityEvent", e -> {
         if (call(e, "getEntity", new Class[0]) instanceof Player p && call(e, "getTarget", new Class[0]) instanceof Entity t) {
            VRoidModelClient.onAttack(p, t);
         }
      });
      listen(
         gameBus,
         "net.neoforged.neoforge.event.entity.player.PlayerInteractEvent$EntityInteract",
         e -> {
            if (call(e, "getEntity", new Class[0]) instanceof Player p
               && call(e, "getTarget", new Class[0]) instanceof Entity t
               && call(e, "getHand", new Class[0]) instanceof InteractionHand h) {
               VRoidModelClient.onUseEntity(p, h, t);
            }
         }
      );
   }

   private static void registerCommands(CommandDispatcher dispatcher) {
      dispatcher.register(VRoidModelClient.commands());
   }

   private static Path configDir() {
      try {
         Class<?> paths = Class.forName("net.neoforged.fml.loading.FMLPaths");
         Object configDir = paths.getField("CONFIGDIR").get(null);
         if (paths.getMethod("get").invoke(configDir) instanceof Path path) {
            return path;
         }
      } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
         VRoidModelClient.LOGGER.warn("[vroidmodel] NeoForge config folder not found, using ./config ({})", e.toString());
      }

      return Path.of("config");
   }

   private static Object gameBus() {
      try {
         return Class.forName("net.neoforged.neoforge.common.NeoForge").getField("EVENT_BUS").get(null);
      } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
         VRoidModelClient.LOGGER.error("[vroidmodel] NeoForge event bus not found: commands, keys and characters won't work ({})", e.toString());
         return null;
      }
   }

   private static void listen(Object bus, String eventClass, Consumer<Object> listener) {
      if (bus != null) {
         try {
            Class<?> type = Class.forName(eventClass, false, NeoForgeClientMod.class.getClassLoader());
            Method add = findMethod(bus.getClass(), "addListener", Class.class, Consumer.class);
            Consumer<Object> safe = ex -> {
               try {
                  listener.accept(ex);
               } catch (RuntimeException exx) {
                  VRoidModelClient.LOGGER.error("[vroidmodel] error handling {}", eventClass, exx);
               }
            };
            add.invoke(bus, type, safe);
         } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            VRoidModelClient.LOGGER.warn("[vroidmodel] couldn't listen to {} on this NeoForge version: {}", eventClass, e.toString());
         }
      }
   }

   private static Method findMethod(Class<?> c, String name, Class<?>... params) throws NoSuchMethodException {
      try {
         return c.getMethod(name, params);
      } catch (NoSuchMethodException e) {
         for (Class<?> i : c.getInterfaces()) {
            try {
               return i.getMethod(name, params);
            } catch (NoSuchMethodException var9) {
            }
         }

         throw e;
      }
   }

   private static Object call(Object target, String name, Class<?>[] params, Object... args) {
      try {
         Method m = target.getClass().getMethod(name, params);
         return m.invoke(target, args);
      } catch (NoSuchMethodException e) {
         return FAILED;
      } catch (ReflectiveOperationException | RuntimeException e) {
         VRoidModelClient.LOGGER.warn("[vroidmodel] {}.{} failed: {}", new Object[]{target.getClass().getSimpleName(), name, e.toString()});
         return FAILED;
      }
   }
}
