package net.vroidmodel.mixin;

import net.minecraft.client.renderer.FirstPersonHandsAndItemsRenderer;
import net.vroidmodel.client.FirstPersonHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(FirstPersonHandsAndItemsRenderer.class)
public abstract class FirstPersonHandsMixin {
   @Inject(method = {"submitPlayerArm", "submitPlayerHand", "submitMapHand"}, at = @At("HEAD"), cancellable = true)
   private void vroid$hideArm(CallbackInfo ci) {
      if (FirstPersonHooks.hideFirstPersonArm()) {
         ci.cancel();
      }
   }

   @Inject(method = "submitHandsWithItems", at = @At("HEAD"), cancellable = true)
   private void vroid$hideItems(CallbackInfo ci) {
      if (FirstPersonHooks.hideFirstPersonItems()) {
         ci.cancel();
      }
   }
}
