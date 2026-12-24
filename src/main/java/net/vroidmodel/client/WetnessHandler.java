package net.vroidmodel.client;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.BlockPos.MutableBlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.vroidmodel.config.ModConfig;
import net.vroidmodel.core.AvatarManager;
import net.vroidmodel.core.wet.WetnessTracker;

public final class WetnessHandler {
   private static int scanCooldown;
   private static final Map<UUID, Double> LIGHT = new HashMap<>();
   private static int pruneTimer;

   private WetnessHandler() {
   }

   public static void tick(Minecraft mc) {
      AvatarManager mgr = VRoidModelClient.manager();
      ClientLevel level = mc.level;
      if (mgr != null && level != null && mc.player != null) {
         mgr.setSelf(mc.player.getUUID());
         ModConfig cfg = mgr.config();
         boolean nether = level.dimension() == Level.NETHER;
         boolean scan = --scanCooldown <= 0;
         if (scan) {
            scanCooldown = 10;
         }

         for (AbstractClientPlayer p : level.players()) {
            if (mgr.avatarFor(p.getUUID()) != null) {
               AvatarManager.PlayerState st = mgr.state(p.getUUID());
               st.name = p.getGameProfile().name();
               tickOne(level, p, st, cfg, nether, scan);
            }
         }

         float max = cfg.mobs.maxDistance;

         for (Entity e : level.entitiesForRendering()) {
            if (e instanceof LivingEntity le && !(e instanceof Player) && (!(max > 0.0F) || !(e.distanceToSqr(mc.player) > max * max))) {
               String type = BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).toString();
               if (mgr.avatarForMob(e.getUUID(), type) != null) {
                  tickOne(level, le, mgr.state(e.getUUID()), cfg, nether, scan);
               }
            }
         }

         if (++pruneTimer >= 600) {
            pruneTimer = 0;
            mgr.prune(120.0);
            mgr.unloadUnused(cfg.performance.unloadUnusedAfterSeconds);
            LIGHT.keySet().removeIf(id -> !alive(mgr, id));
         }
      }
   }

   private static boolean alive(AvatarManager mgr, UUID id) {
      for (AvatarManager.PlayerState s : mgr.states()) {
         if (s.id.equals(id)) {
            return true;
         }
      }

      return false;
   }

   private static void tickOne(ClientLevel level, LivingEntity p, AvatarManager.PlayerState st, ModConfig cfg, boolean nether, boolean scan) {
      BlockPos feet = p.blockPosition();
      BlockPos eyes = BlockPos.containing(p.getX(), p.getEyeY(), p.getZ());
      boolean wetNow = p.isInWater() || level.isRainingAt(feet) || level.isRainingAt(eyes);
      if (scan) {
         LIGHT.put(p.getUUID(), st.wetness().isWet() ? scanLight(level, p, cfg) : 0.0);
      }

      double rate = WetnessTracker.lightRate(LIGHT.getOrDefault(p.getUUID(), 0.0), cfg.lightSourceDryingMultiplier);
      st.wetness().tick(wetNow, nether, rate, cfg.dryingTicks(), cfg.instantDryInNether);
   }

   private static double scanLight(ClientLevel level, LivingEntity p, ModConfig cfg) {
      if (p.isOnFire()) {
         return 1.0;
      }

      int r = Math.max(0, Math.min(8, cfg.lightSourceRadius));
      BlockPos c = p.blockPosition();
      MutableBlockPos m = new MutableBlockPos();
      double best = 0.0;

      for (int dx = -r; dx <= r; dx++) {
         for (int dy = -r; dy <= r + 1; dy++) {
            for (int dz = -r; dz <= r; dz++) {
               m.set(c.getX() + dx, c.getY() + dy, c.getZ() + dz);
               int em = level.getBlockState(m).getLightEmission();
               if (em > 0) {
                  double d = Math.sqrt(dx * dx + Math.max(0, Math.abs(dy) - 1) * Math.max(0, Math.abs(dy) - 1) + dz * dz);
                  double falloff = Math.max(0.0, 1.0 - d / (r + 1.0));
                  best = Math.max(best, em / 15.0 * falloff);
               }
            }
         }
      }

      if (cfg.heldLightSourcesCount) {
         for (InteractionHand h : InteractionHand.values()) {
            ItemStack s = p.getItemInHand(h);
            if (s.getItem() instanceof BlockItem bi) {
               int em = bi.getBlock().defaultBlockState().getLightEmission();
               best = Math.max(best, em / 15.0 * 0.85);
            }
         }
      }

      return best;
   }
}
