package net.vroidmodel.mixin;

import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundSource;
import net.vroidmodel.client.social.MusicTracker;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(SoundManager.class)
public abstract class SoundManagerMixin {
   @Inject(method = "play(Lnet/minecraft/client/resources/sounds/SoundInstance;)Lnet/minecraft/client/sounds/SoundEngine$PlayResult;", at = @At("HEAD"))
   private void vroid$onPlay(SoundInstance sound, CallbackInfoReturnable<?> cir) {
      try {
         MusicTracker.onPlay(sound);
      } catch (RuntimeException var4) {
      }
   }

   @Inject(method = "stop(Lnet/minecraft/client/resources/sounds/SoundInstance;)V", at = @At("HEAD"))
   private void vroid$onStop(SoundInstance sound, CallbackInfo ci) {
      try {
         MusicTracker.onStop(sound);
      } catch (RuntimeException var4) {
      }
   }

   @Inject(method = "stop(Lnet/minecraft/resources/Identifier;Lnet/minecraft/sounds/SoundSource;)V", at = @At("HEAD"))
   private void vroid$onStopNamed(Identifier id, SoundSource source, CallbackInfo ci) {
      try {
         MusicTracker.onStop(id, source);
      } catch (RuntimeException var5) {
      }
   }

   @Inject(method = "stop()V", at = @At("HEAD"))
   private void vroid$onStopAll(CallbackInfo ci) {
      try {
         MusicTracker.clear();
      } catch (RuntimeException var3) {
      }
   }
}
