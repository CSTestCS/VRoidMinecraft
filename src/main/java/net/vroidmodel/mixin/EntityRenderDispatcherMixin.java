package net.vroidmodel.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.vroidmodel.client.VrmRenderBridge;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(EntityRenderDispatcher.class)
public abstract class EntityRenderDispatcherMixin {
   @Inject(method = "extractEntity", at = @At("RETURN"))
   private <E extends Entity> void vroid$extractOther(E entity, float partialTick, CallbackInfoReturnable<EntityRenderState> cir) {
      if (entity instanceof LivingEntity living && !(entity instanceof Player)) {
         EntityRenderState state = (EntityRenderState)cir.getReturnValue();
         if (state != null) {
            EntityRenderer<?, ?> r = ((EntityRenderDispatcher)(Object)this).getRenderer(entity);
            if (!(r instanceof LivingEntityRenderer)) {
               VrmRenderBridge.extract(living, state, partialTick);
            }
         }
      }
   }

   @WrapOperation(
      method = "submit",
      at = @At(
         value = "INVOKE",
         target = "Lnet/minecraft/client/renderer/entity/EntityRenderer;submit(Lnet/minecraft/client/renderer/entity/state/EntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V"
      )
   )
   private void vroid$submitOther(
      EntityRenderer<?, ?> renderer,
      EntityRenderState state,
      PoseStack poseStack,
      SubmitNodeCollector collector,
      CameraRenderState camera,
      Operation<Void> original
   ) {
      if (renderer instanceof LivingEntityRenderer || !VrmRenderBridge.submit(state, poseStack, collector, camera)) {
         original.call(new Object[]{renderer, state, poseStack, collector, camera});
      }
   }
}
