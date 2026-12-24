package net.vroidmodel.client;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.vroidmodel.core.AvatarManager;
import net.vroidmodel.core.anim.PoseInput;

public final class FrameData {
   public final PoseInput pose = new PoseInput();
   public final List<AvatarManager.Worn> worn = new ArrayList<>(4);
   public boolean invisible;
   public UUID id;
   public String name = "";
   public boolean firstPerson;
   public AvatarManager.Subject subject = AvatarManager.Subject.PLAYER;
   public float renderScale = 1.0F;
   public float mobHeight;
   public float mobSizeMultiplier = 1.0F;
}
