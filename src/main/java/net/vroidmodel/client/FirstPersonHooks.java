package net.vroidmodel.client;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.vroidmodel.config.ModConfig;
import net.vroidmodel.core.AvatarManager;

public final class FirstPersonHooks {
   private FirstPersonHooks() {
   }

   private static boolean selfHasAvatar() {
      Minecraft mc = Minecraft.getInstance();
      AvatarManager mgr = VRoidModelClient.manager();
      return mc.player != null && mgr != null && mgr.config().enabled && mgr.avatarFor(mc.player.getUUID()) != null;
   }

   private static ModConfig cfg() {
      return VRoidModelClient.manager().config();
   }

   public static float cameraDistanceFactor() {
      AvatarManager mgr = VRoidModelClient.manager();
      if (mgr == null) {
         return 1.0F;
      }

      float d = mgr.config().thirdPersonDistance;
      return d > 0.0F ? d / 4.0F : 1.0F;
   }

   public static boolean renderBodyInFirstPerson(Entity cameraEntity) {
      Minecraft mc = Minecraft.getInstance();
      return cameraEntity != null && cameraEntity == mc.player && mc.options.getCameraType().isFirstPerson() && cfg().firstPerson.showBody && selfHasAvatar();
   }

   public static boolean isFirstPersonSelf(Entity e) {
      return renderBodyInFirstPerson(e);
   }

   public static boolean hideFirstPersonArm() {
      return cfg().firstPerson.hideHand && selfHasAvatar();
   }

   public static boolean avatarHoldsItems() {
      ModConfig.FirstPerson fp = cfg().firstPerson;
      return fp.showBody && fp.avatarHoldsItems && cfg().heldItems.enabled;
   }

   public static boolean hideFirstPersonItems() {
      return (cfg().firstPerson.hideHeldItems || avatarHoldsItems()) && selfHasAvatar();
   }
}
