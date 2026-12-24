package net.vroidmodel.core.anim;

public final class SocketSettings {
   public boolean enabled = true;
   public float scale = 1.0F;
   public boolean scaleWithAvatar = true;
   public SocketSettings.Hand right = new SocketSettings.Hand();
   public SocketSettings.Hand left = new SocketSettings.Hand();

   public static final class Hand {
      public String bone = "";
      public float[] offset = new float[]{0.0F, 0.0F, 0.0F};
      public float[] rotation = new float[]{0.0F, 0.0F, 0.0F};
   }
}
