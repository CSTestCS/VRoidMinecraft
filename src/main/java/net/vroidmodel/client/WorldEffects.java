package net.vroidmodel.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.levelgen.Heightmap.Types;
import net.minecraft.world.level.material.FluidState;
import net.vroidmodel.config.ModConfig;
import net.vroidmodel.core.anim.PoseInput;
import net.vroidmodel.core.physics.SpringBoneSystem;

public final class WorldEffects {
   private WorldEffects() {
   }

   public static void install() {
      SpringBoneSystem.water = (x, y, z) -> {
         ClientLevel level = Minecraft.getInstance().level;
         if (level == null) {
            return false;
         }

         BlockPos pos = BlockPos.containing(x, y, z);
         FluidState fs = level.getFluidState(pos);
         return !fs.isEmpty() && fs.is(FluidTags.WATER) ? y < pos.getY() + Math.max(0.1F, fs.getHeight(level, pos)) : false;
      };
   }

   public static void wind(PoseInput p, ModConfig cfg, float partialTick) {
      p.windX = p.windY = p.windZ = 0.0F;
      ModConfig.Wind w = cfg.wind;
      ClientLevel level = Minecraft.getInstance().level;
      if (w != null && w.enabled && level != null && level.dimensionType().hasSkyLight()) {
         int bx = (int)Math.floor(p.x);
         int bz = (int)Math.floor(p.z);
         boolean open = p.y + 1.0 >= level.getHeight(Types.MOTION_BLOCKING, bx, bz);
         float storm = level.getThunderLevel(partialTick);
         if (w.rainIsStormy) {
            storm = Math.max(storm, level.getRainLevel(partialTick));
         }

         if (!open) {
            storm = 0.0F;
         }

         float strength = p.y > w.gentleAboveY && open ? w.gentleStrength : 0.0F;
         strength += (w.stormStrength - strength) * storm;
         if (!(strength <= 0.0F)) {
            double t = ((float)level.getGameTime() + partialTick) / 20.0;
            double dir = Math.sin(t * 0.021) * 2.2 + Math.sin(t * 0.0057 + 1.3) * 1.4;
            double gust = 0.65 + 0.25 * Math.sin(t * 0.73) + 0.18 * Math.sin(t * 1.91 + 0.7) * (0.6 + storm);
            float k = (float)(strength * Math.max(0.2, gust));
            p.windX = (float)Math.cos(dir) * k;
            p.windZ = (float)Math.sin(dir) * k;
            p.windY = 0.08F * k;
         }
      }
   }
}
