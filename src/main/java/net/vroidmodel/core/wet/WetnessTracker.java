package net.vroidmodel.core.wet;

public final class WetnessTracker {
   private boolean wet;
   private double dryProgress;
   private double lastRate = 1.0;

   public boolean isWet() {
      return this.wet;
   }

   public double dryProgressTicks() {
      return this.dryProgress;
   }

   public double lastRate() {
      return this.lastRate;
   }

   public boolean tick(boolean inWaterOrRain, boolean inNether, double lightRate, double dryingTicks, boolean instantNetherDry) {
      boolean before = this.wet;
      if (inWaterOrRain) {
         this.wet = true;
         this.dryProgress = 0.0;
         this.lastRate = 0.0;
         return before != this.wet;
      }

      if (!this.wet) {
         this.lastRate = 1.0;
         return false;
      }

      if (inNether && instantNetherDry) {
         this.wet = false;
         this.dryProgress = 0.0;
         return true;
      }

      this.lastRate = Math.max(1.0, lightRate);
      this.dryProgress = this.dryProgress + this.lastRate;
      if (this.dryProgress >= dryingTicks) {
         this.wet = false;
         this.dryProgress = 0.0;
      }

      return before != this.wet;
   }

   public double secondsRemaining(double dryingTicks) {
      if (!this.wet) {
         return 0.0;
      }

      double rate = this.lastRate <= 0.0 ? 1.0 : this.lastRate;
      return Math.max(0.0, (dryingTicks - this.dryProgress) / rate / 20.0);
   }

   public void set(boolean wet) {
      this.wet = wet;
      this.dryProgress = 0.0;
   }

   public static double lightRate(double strength, double maxMultiplier) {
      strength = Math.max(0.0, Math.min(1.0, strength));
      return 1.0 + strength * Math.max(0.0, maxMultiplier - 1.0);
   }
}
