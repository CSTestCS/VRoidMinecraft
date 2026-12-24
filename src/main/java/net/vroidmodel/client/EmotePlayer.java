package net.vroidmodel.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.vroidmodel.core.AvatarManager;
import net.vroidmodel.core.AvatarPack;
import net.vroidmodel.core.anim.EmoteSet;

public final class EmotePlayer {
   private static String current;
   private static long startNanos;
   private static double startX;
   private static double startZ;

   private EmotePlayer() {
   }

   public static EmoteSet available() {
      AvatarManager mgr = VRoidModelClient.manager();
      Minecraft mc = Minecraft.getInstance();
      if (mgr != null && mc.player != null) {
         AvatarPack p = mgr.pack(mgr.avatarFor(mc.player.getUUID()));
         if (p != null && p.emotes != null) {
            return p.emotes;
         }
      }

      return VRoidModelClient.sharedEmotes();
   }

   public static void play(String name) {
      Minecraft mc = Minecraft.getInstance();
      EmoteSet.Emote e = available().get(name);
      if (e != null && mc.player != null) {
         current = e.name();
         startNanos = System.nanoTime();
         startX = mc.player.getX();
         startZ = mc.player.getZ();
         mc.player.sendOverlayMessage(Component.literal("[VRoid] Emote: " + e.name() + (loops(e) ? " (move to stop)" : "")));
      }
   }

   public static void stop() {
      current = null;
   }

   public static String current() {
      return current;
   }

   public static EmoteSet.Emote active() {
      if (current == null) {
         return null;
      }

      Minecraft mc = Minecraft.getInstance();
      LocalPlayer p = mc.player;
      EmoteSet.Emote e = available().get(current);
      if (p != null && e != null) {
         double moved = Math.hypot(p.getX() - startX, p.getZ() - startZ);
         boolean interrupted = moved > 0.15
            || !p.onGround()
            || p.isPassenger()
            || p.isSwimming()
            || p.isFallFlying()
            || p.isSleeping()
            || p.isSwinging()
            || p.isUsingItem()
            || p.isCrouching()
            || p.hurtTime > 0;
         if (!interrupted && (loops(e) || !(seconds() > e.clip().duration() + 0.05F))) {
            return e;
         }

         current = null;
         return null;
      } else {
         current = null;
         return null;
      }
   }

   public static boolean loops(EmoteSet.Emote e) {
      AvatarManager mgr = VRoidModelClient.manager();
      return mgr != null ? mgr.config().loops(e.name(), e.loop()) : e.loop();
   }

   public static float clipTime(EmoteSet.Emote e, float seconds, boolean loop) {
      float d = Math.max(0.001F, e.clip().duration());
      if (loop) {
         float t = seconds % d;
         return t < 0.0F ? t + d : t;
      } else {
         return Math.max(0.0F, Math.min(seconds, d - 0.001F));
      }
   }

   public static float seconds() {
      return (float)(System.nanoTime() - startNanos) / 1.0E9F;
   }
}
