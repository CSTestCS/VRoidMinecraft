package net.vroidmodel.mixin;

import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.vroidmodel.client.FrameData;
import net.vroidmodel.client.VrmStateAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(EntityRenderState.class)
public abstract class EntityRenderStateMixin implements VrmStateAccess {
   @Unique
   private FrameData vroid$frame;

   @Override
   public FrameData vroid$getFrame() {
      return this.vroid$frame;
   }

   @Override
   public void vroid$setFrame(FrameData data) {
      this.vroid$frame = data;
   }
}
