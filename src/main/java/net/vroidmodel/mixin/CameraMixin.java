package net.vroidmodel.mixin;

import net.minecraft.client.Camera;
import net.vroidmodel.client.FirstPersonHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(Camera.class)
public abstract class CameraMixin {
   @ModifyVariable(method = "getMaxZoom", at = @At("HEAD"), argsOnly = true)
   private float vroid$distance(float distance) {
      return distance * FirstPersonHooks.cameraDistanceFactor();
   }
}
