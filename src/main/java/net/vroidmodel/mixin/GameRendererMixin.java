package net.vroidmodel.mixin;

import net.minecraft.client.renderer.GameRenderer;
import net.vroidmodel.client.FrameCounter;
import net.vroidmodel.client.TextureUploader;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {
   @Inject(method = "render", at = @At("HEAD"), require = 0)
   private void vroid$frame(CallbackInfo ci) {
      FrameCounter.frame++;
      TextureUploader.processUploads();
   }
}
