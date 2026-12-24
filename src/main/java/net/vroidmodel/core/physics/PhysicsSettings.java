package net.vroidmodel.core.physics;

public final class PhysicsSettings {
   public boolean enabled = true;
   public boolean autoDetectSpringBones = true;
   public boolean generateLegColliders = true;
   public boolean generateHeadColliders = true;
   public float movementInfluence = 0.6F;
   public int stepsPerSecond = 60;
   public float resetDistance = 4.0F;
   public boolean windEffects = true;
   public float waterBuoyancy = 0.55F;
   public float waterDrag = 0.35F;
   /**
    * How far (degrees) a bust bone may swing. The bones are only a few centimetres long and share their vertices with
    * the ribcage, so an unlimited swing (they reached 80 degrees when running or falling) tears the chest of the body,
    * the clothes and the armor open. 0 = rigid.
    */
   public float bustMaxAngle = 10.0F;
   public PhysicsSettings.Category hair = new PhysicsSettings.Category(0.85F, 0.12F, 0.45F, 0.02F);
   public PhysicsSettings.Category cloth = new PhysicsSettings.Category(1.3F, 0.25F, 0.55F, 0.025F);
   public PhysicsSettings.Category bust = new PhysicsSettings.Category(3.0F, 0.0F, 0.75F, 0.0F);
   public PhysicsSettings.Category other = new PhysicsSettings.Category(1.0F, 0.1F, 0.5F, 0.02F);

   public PhysicsSettings.Category get(String category) {
      return switch (category) {
         case "hair" -> this.hair;
         case "cloth" -> this.cloth;
         case "bust" -> this.bust;
         default -> this.other;
      };
   }

   public static final class Category {
      public float stiffnessMultiplier = 1.0F;
      public float gravityMultiplier = 1.0F;
      public float dragMultiplier = 1.0F;
      public float windMultiplier = 1.0F;
      public float defaultStiffness;
      public float defaultGravity;
      public float defaultDrag;
      public float defaultHitRadius;

      public Category() {
      }

      public Category(float s, float g, float d, float r) {
         this.defaultStiffness = s;
         this.defaultGravity = g;
         this.defaultDrag = d;
         this.defaultHitRadius = r;
      }
   }
}
