package net.vroidmodel.core.anim;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Map.Entry;
import net.vroidmodel.core.math.VMath;

public final class HumanoidPose {
   public static final String[] BODY = new String[]{
      "hips",
      "spine",
      "chest",
      "upperChest",
      "neck",
      "head",
      "leftShoulder",
      "leftUpperArm",
      "leftLowerArm",
      "leftHand",
      "rightShoulder",
      "rightUpperArm",
      "rightLowerArm",
      "rightHand",
      "leftUpperLeg",
      "leftLowerLeg",
      "leftFoot",
      "leftToes",
      "rightUpperLeg",
      "rightLowerLeg",
      "rightFoot",
      "rightToes"
   };
   public static final String[] FINGERS;
   public static final Set<String> UPPER;
   public final Map<String, float[]> rot = new HashMap<>();
   public final float[] hips = new float[3];

   public HumanoidPose() {
      this.reset();
   }

   public HumanoidPose reset() {
      for (String b : BODY) {
         this.rot.put(b, new float[]{0.0F, 0.0F, 0.0F, 1.0F});
      }

      for (String b : FINGERS) {
         this.rot.put(b, new float[]{0.0F, 0.0F, 0.0F, 1.0F});
      }

      this.hips[0] = this.hips[1] = this.hips[2] = 0.0F;
      return this;
   }

   public float[] get(String bone) {
      return this.rot.computeIfAbsent(bone, k -> new float[]{0.0F, 0.0F, 0.0F, 1.0F});
   }

   public void set(String bone, float[] q) {
      System.arraycopy(q, 0, this.get(bone), 0, 4);
   }

   public HumanoidPose copyFrom(HumanoidPose o) {
      for (Entry<String, float[]> e : o.rot.entrySet()) {
         this.set(e.getKey(), e.getValue());
      }

      System.arraycopy(o.hips, 0, this.hips, 0, 3);
      return this;
   }

   public HumanoidPose sample(AnimationClip c, float t) {
      float[] tmp = new float[4];

      for (String b : this.rot.keySet()) {
         if (c.sample(b, t, tmp)) {
            this.set(b, tmp);
         }
      }

      c.sampleHips(t, this.hips);
      return this;
   }

   public HumanoidPose blend(HumanoidPose o, float w, Set<String> only, boolean includeHips) {
      if (w <= 0.0F) {
         return this;
      }

      w = Math.min(1.0F, w);
      float[] out = new float[4];

      for (Entry<String, float[]> e : o.rot.entrySet()) {
         if (only == null || only.contains(e.getKey())) {
            float[] a = this.get(e.getKey());
            VMath.qslerp(a, e.getValue(), w, out);
            System.arraycopy(out, 0, a, 0, 4);
         }
      }

      if (includeHips) {
         for (int i = 0; i < 3; i++) {
            this.hips[i] = this.hips[i] + (o.hips[i] - this.hips[i]) * w;
         }
      }

      return this;
   }

   public HumanoidPose mirrored() {
      HumanoidPose m = new HumanoidPose();

      for (Entry<String, float[]> e : this.rot.entrySet()) {
         String k = e.getKey();
         String mk = k.startsWith("left") ? "right" + k.substring(4) : (k.startsWith("right") ? "left" + k.substring(5) : k);
         float[] q = e.getValue();
         m.set(mk, new float[]{q[0], -q[1], -q[2], q[3]});
      }

      m.hips[0] = -this.hips[0];
      m.hips[1] = this.hips[1];
      m.hips[2] = this.hips[2];
      return m;
   }

   public void preRotate(String bone, float[] q) {
      float[] a = this.get(bone);
      VMath.qmul(q, a, a);
      VMath.qnormalize(a);
   }

   public void postRotate(String bone, float[] q) {
      float[] a = this.get(bone);
      VMath.qmul(a, q, a);
      VMath.qnormalize(a);
   }

   static {
      List<String> f = new ArrayList<>();

      for (String side : new String[]{"left", "right"}) {
         for (String n : new String[]{
            "ThumbMetacarpal",
            "ThumbProximal",
            "ThumbDistal",
            "IndexProximal",
            "IndexIntermediate",
            "IndexDistal",
            "MiddleProximal",
            "MiddleIntermediate",
            "MiddleDistal",
            "RingProximal",
            "RingIntermediate",
            "RingDistal",
            "LittleProximal",
            "LittleIntermediate",
            "LittleDistal"
         }) {
            f.add(side + n);
         }
      }

      FINGERS = f.toArray(new String[0]);
      UPPER = new HashSet<>(
         List.of(
            "spine",
            "chest",
            "upperChest",
            "neck",
            "head",
            "leftShoulder",
            "leftUpperArm",
            "leftLowerArm",
            "leftHand",
            "rightShoulder",
            "rightUpperArm",
            "rightLowerArm",
            "rightHand"
         )
      );

      for (String fx : FINGERS) {
         UPPER.add(fx);
      }
   }
}
