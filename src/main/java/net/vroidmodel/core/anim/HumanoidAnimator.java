package net.vroidmodel.core.anim;

import java.util.Map;
import java.util.Map.Entry;
import net.vroidmodel.core.math.VMath;
import net.vroidmodel.core.skeleton.Skeleton;

public final class HumanoidAnimator {
   public static final float ARM_DOWN_DEG = 72.0F;
   private final Map<String, Integer> hum;
   private final boolean negZ;

   public HumanoidAnimator(Map<String, Integer> humanoidBones, boolean facesNegativeZ) {
      this.hum = humanoidBones;
      this.negZ = facesNegativeZ;
   }

   private void rot(Skeleton s, String bone, float[] q) {
      Integer i = this.hum.get(bone);
      if (i != null) {
         if (this.negZ) {
            q = new float[]{-q[0], q[1], -q[2], q[3]};
         }

         s.rotateLocal(i, q);
      }
   }

   private static float[] rx(float a) {
      return VMath.qrotX(a);
   }

   private static float[] ry(float a) {
      return VMath.qrotY(a);
   }

   private static float[] rz(float a) {
      return VMath.qrotZ(a);
   }

   private static float[] mul(float[] a, float[] b) {
      return VMath.qmul(a, b, new float[4]);
   }

   public void apply(Skeleton s, PoseInput in) {
      float PI = (float) Math.PI;
      float age = in.ageTicks;
      float phase = in.walkPos * 0.6662F;
      float spd = Math.min(1.0F, in.walkSpeed);
      float swim = in.swimAmount;
      float breathe = (float)Math.sin(age * 0.07F) * 0.015F;
      this.rot(s, "chest", rx(-breathe));
      float lean = in.crouching ? 0.38F : 0.0F;
      float attack = in.attackAnim;
      float swingCurve = attack > 0.0F ? (float)Math.sin(Math.sqrt(attack) * (float) Math.PI * 2.0) * 0.22F : 0.0F;
      float twist = in.attackRightArm ? swingCurve : -swingCurve;
      this.rot(s, "spine", mul(ry(-twist), rx(lean * 0.6F)));
      this.rot(s, "upperChest", rx(lean * 0.4F));
      float yaw = (float)Math.toRadians(Math.max(-85.0F, Math.min(85.0F, in.headYawDeg)));
      float pitch = (float)Math.toRadians(Math.max(-80.0F, Math.min(80.0F, in.pitchDeg)));
      if (swim > 0.0F || in.fallFlying) {
         pitch = pitch * (1.0F - Math.max(swim, in.fallFlying ? 1.0F : 0.0F)) - 0.6F * Math.max(swim, in.fallFlying ? 1.0F : 0.0F);
      }

      pitch -= lean;
      this.rot(s, "neck", mul(ry(-yaw * 0.3F), rx(pitch * 0.3F)));
      this.rot(s, "head", mul(ry(-yaw * 0.7F), rx(pitch * 0.7F)));
      float down = (float)Math.toRadians(72.0);
      float sway = (float)Math.sin(age * 0.067F) * 0.03F;
      float armL = (float)Math.cos(phase) * 0.9F * spd;
      float armR = (float)Math.cos(phase + (float) Math.PI) * 0.9F * spd;
      if (in.crouching) {
         armL -= 0.25F;
         armR -= 0.25F;
      }

      float flyOut = 0.0F;
      if (in.fallFlying) {
         armL = 0.35F;
         armR = 0.35F;
         flyOut = 0.5F;
      }

      if (swim > 0.0F) {
         float stroke = (float)Math.sin(age * 0.25F) * 0.5F * swim;
         armL = armL * (1.0F - swim) - stroke;
         armR = armR * (1.0F - swim) + stroke;
      }

      float atkRaise = attack > 0.0F ? (float)Math.sin(Math.sqrt(attack) * (float) Math.PI) * 1.6F : 0.0F;
      float atkIn = attack > 0.0F ? (float)Math.sin(attack * (float) Math.PI) * 0.5F : 0.0F;
      float lUpX = -armL;
      float rUpX = -armR;
      float lUpY = 0.0F;
      float rUpY = 0.0F;
      float lBend = 0.0F;
      float rBend = 0.0F;
      if (in.attackRightArm) {
         rUpX -= atkRaise;
         rUpY = atkIn;
      } else {
         lUpX -= atkRaise;
         lUpY = -atkIn;
      }

      if (in.riding) {
         lUpX -= 0.5F;
         rUpX -= 0.5F;
      }

      boolean twoHanded = isTwoHanded(in.rightArmPose) || isTwoHanded(in.leftArmPose);
      float aim = pitch;
      if (twoHanded) {
         boolean rightLeads = isTwoHanded(in.rightArmPose);
         float fwd = (float) (-Math.PI / 2) + aim;
         rUpX = fwd;
         lUpX = fwd;
         rUpY = rightLeads ? 0.15F : 0.55F;
         lUpY = rightLeads ? -0.55F : -0.15F;
         rUpY -= yaw;
         lUpY -= yaw;
         if (in.rightArmPose.startsWith("CROSSBOW") || in.leftArmPose.startsWith("CROSSBOW")) {
            rBend = 0.6F;
            lBend = 0.6F;
         }
      } else {
         float[] r = armPose(in.rightArmPose, aim, true);
         if (r != null) {
            rUpX = r[0] - (in.attackRightArm ? atkRaise : 0.0F);
            rUpY = r[1];
            rBend = r[2];
         }

         float[] l = armPose(in.leftArmPose, aim, false);
         if (l != null) {
            lUpX = l[0] - (!in.attackRightArm ? atkRaise : 0.0F);
            lUpY = l[1];
            lBend = l[2];
         }
      }

      this.rot(s, "leftUpperArm", mul(ry(lUpY), mul(rx(lUpX), rz(-(down - flyOut) - sway))));
      this.rot(s, "rightUpperArm", mul(ry(rUpY), mul(rx(rUpX), rz(down - flyOut + sway))));
      float elbow = 0.18F + (attack > 0.0F ? 0.3F * (float)Math.sin(attack * (float) Math.PI) : 0.0F);
      this.rot(s, "leftLowerArm", ry(-(elbow + lBend)));
      this.rot(s, "rightLowerArm", ry(elbow + rBend));
      float legL = (float)Math.cos(phase + (float) Math.PI) * 1.2F * spd;
      float legR = (float)Math.cos(phase) * 1.2F * spd;
      float kneeL = Math.max(0.0F, (float)Math.sin(phase + (float) Math.PI)) * 0.9F * spd;
      float kneeR = Math.max(0.0F, (float)Math.sin(phase)) * 0.9F * spd;
      if (swim > 0.0F) {
         float kick = (float)Math.sin(age * 0.45F) * 0.35F * swim;
         legL = legL * (1.0F - swim) + kick;
         legR = legR * (1.0F - swim) - kick;
         kneeL = kneeL * (1.0F - swim) + 0.1F * swim;
         kneeR = kneeR * (1.0F - swim) + 0.1F * swim;
      }

      if (in.crouching) {
         legL -= 0.45F;
         legR -= 0.45F;
         kneeL += 0.7F;
         kneeR += 0.7F;
      }

      if (in.riding) {
         legL = -1.35F;
         legR = -1.35F;
         kneeL = 1.35F;
         kneeR = 1.35F;
         this.rot(s, "leftUpperLeg", mul(rx(legL), rz(-0.15F)));
         this.rot(s, "rightUpperLeg", mul(rx(legR), rz(0.15F)));
      } else {
         this.rot(s, "leftUpperLeg", rx(-legL));
         this.rot(s, "rightUpperLeg", rx(-legR));
      }

      if (in.fallFlying) {
         this.rot(s, "leftUpperLeg", rz(-0.08F));
         this.rot(s, "rightUpperLeg", rz(0.08F));
      }

      this.rot(s, "leftLowerLeg", rx(kneeL));
      this.rot(s, "rightLowerLeg", rx(kneeR));
      this.rot(s, "leftFoot", rx(-kneeL * 0.4F));
      this.rot(s, "rightFoot", rx(-kneeR * 0.4F));
   }

   private static boolean isTwoHanded(String pose) {
      return pose.equals("BOW_AND_ARROW") || pose.equals("CROSSBOW_CHARGE") || pose.equals("CROSSBOW_HOLD");
   }

   private static float[] armPose(String pose, float aim, boolean right) {
      float in = right ? 1.0F : -1.0F;

      return switch (pose) {
         case "ITEM" -> new float[]{-0.35F, 0.05F * in, 0.15F};
         case "BLOCK" -> new float[]{-0.95F, 0.55F * in, 0.6F};
         case "THROW_TRIDENT", "SPEAR" -> new float[]{-2.9F, 0.1F * in, 0.1F};
         case "SPYGLASS" -> new float[]{-1.75F + aim * 0.5F, 0.75F * in, 2.0F};
         case "TOOT_HORN" -> new float[]{-1.5F, 0.75F * in, 1.9F};
         case "BRUSH" -> new float[]{-0.8F, 0.2F * in, 0.5F};
         default -> null;
      };
   }

   private String mapBone(String vrm1Name) {
      if (vrm1Name.contains("Thumb") && !this.hum.containsKey(vrm1Name.substring(0, vrm1Name.indexOf("Thumb")) + "ThumbMetacarpal")) {
         String side = vrm1Name.substring(0, vrm1Name.indexOf("Thumb"));
         if (vrm1Name.endsWith("Metacarpal")) {
            return side + "ThumbProximal";
         }

         if (vrm1Name.endsWith("Proximal")) {
            return side + "ThumbIntermediate";
         }
      }

      return vrm1Name;
   }

   public void applyPose(Skeleton s, HumanoidPose pose) {
      for (Entry<String, float[]> e : pose.rot.entrySet()) {
         float[] q = e.getValue();
         if (q[0] != 0.0F || q[1] != 0.0F || q[2] != 0.0F) {
            this.rot(s, this.mapBone(e.getKey()), q);
         }
      }

      Integer hips = this.hum.get("hips");
      if (hips != null) {
         Skeleton.Bone b = s.bones.get(hips);
         float h = Math.max(0.2F, b.restModel[13]);
         float sx = this.negZ ? -1.0F : 1.0F;
         b.localT[0] = b.localT[0] + pose.hips[0] * h * sx;
         b.localT[1] = b.localT[1] + pose.hips[1] * h;
         b.localT[2] = b.localT[2] + pose.hips[2] * h * sx;
      }
   }

   public float[] rootMatrix(PoseInput in, float scale, float hipHeight, AnimationController.Placement pl, float avatarHeight) {
      float yawDeg = in.bodyYawDeg;
      boolean bed = in.sleeping && (in.bedDirX != 0.0F || in.bedDirZ != 0.0F);
      if (bed) {
         yawDeg = (float)Math.toDegrees(Math.atan2(in.bedDirX, -in.bedDirZ));
      }

      float[] q = VMath.qrotY((float)Math.toRadians(-yawDeg));
      float[] t = new float[]{0.0F, 0.0F, 0.0F};
      float hipsPosed = hipHeight * (1.0F + pl.hipsOffsetY) * scale;
      float[] pitchM = VMath.identity();
      if (in.sleeping) {
         float len = avatarHeight * scale * 0.88F;
         if (bed) {
            t[0] = -in.bedDirX * len;
            t[2] = -in.bedDirZ * len;
         }

         float[] r = VMath.trs(new float[]{0.0F, 0.12F, 0.0F}, VMath.qrotX((float)Math.toRadians(-90.0)), new float[]{1.0F, 1.0F, 1.0F}, new float[16]);
         System.arraycopy(r, 0, pitchM, 0, 16);
      } else if (pl.horizontal > 0.001F) {
         float h = Math.min(1.0F, pl.horizontal);
         float pitch = (float)Math.toRadians(Math.max(-80.0F, Math.min(80.0F, in.pitchDeg)) * h);
         float target = 0.3F + 0.05F * scale;
         float drop = (hipsPosed - target) * h;
         float[] r = VMath.trs(new float[]{0.0F, hipsPosed - drop, 0.0F}, VMath.qrotX(pitch), new float[]{1.0F, 1.0F, 1.0F}, new float[16]);
         float[] back = VMath.trs(new float[]{0.0F, -hipsPosed, 0.0F}, VMath.QUAT_IDENTITY, new float[]{1.0F, 1.0F, 1.0F}, new float[16]);
         VMath.mul(r, back, pitchM);
      }

      if (!in.sleeping && pl.seated > 0.001F) {
         float target = 0.7F * Math.max(0.6F, Math.min(1.3F, avatarHeight * scale / 1.75F));
         pitchM[13] += (target - hipsPosed) * Math.min(1.0F, pl.seated);
      }

      if (in.crouching && !in.riding && !in.sleeping) {
         pitchM[13] += 0.125F;
      }

      float[] base = VMath.trs(t, q, new float[]{1.0F, 1.0F, 1.0F}, new float[16]);
      float[] flip = this.negZ ? VMath.qrotY((float) Math.PI) : VMath.QUAT_IDENTITY;
      float[] sm = VMath.trs(new float[]{0.0F, 0.0F, 0.0F}, flip, new float[]{scale, scale, scale}, new float[16]);
      float[] tmp = VMath.mul(base, pitchM, new float[16]);
      return VMath.mul(tmp, sm, new float[16]);
   }

   public float[] rootMatrix(PoseInput in, float scale, float hipHeight) {
      float[] q = VMath.qrotY((float)Math.toRadians(-in.bodyYawDeg));
      float[] t = new float[]{0.0F, 0.0F, 0.0F};
      float pitchDeg = 0.0F;
      float lieAmount = 0.0F;
      if (in.sleeping) {
         pitchDeg = -90.0F;
         lieAmount = 1.0F;
      } else if (in.fallFlying) {
         pitchDeg = 90.0F + in.pitchDeg;
         lieAmount = 1.0F;
      } else if (in.swimAmount > 0.0F) {
         pitchDeg = in.swimAmount * (in.inWater ? 90.0F + in.pitchDeg : 90.0F);
         lieAmount = in.swimAmount;
      }

      float[] full = new float[16];
      float[] base = VMath.trs(t, q, new float[]{1.0F, 1.0F, 1.0F}, new float[16]);
      float[] pitchM = VMath.identity();
      if (pitchDeg != 0.0F) {
         float pivot = in.sleeping ? 0.0F : hipHeight * scale;
         float[] pq = VMath.qrotX((float)Math.toRadians(pitchDeg));
         float drop = in.sleeping ? -0.2F : (pivot - 0.35F) * lieAmount;
         float[] r = VMath.trs(new float[]{0.0F, pivot - drop, 0.0F}, pq, new float[]{1.0F, 1.0F, 1.0F}, new float[16]);
         float[] back = VMath.trs(new float[]{0.0F, -pivot, 0.0F}, VMath.QUAT_IDENTITY, new float[]{1.0F, 1.0F, 1.0F}, new float[16]);
         VMath.mul(r, back, pitchM);
      }

      float[] flip = this.negZ ? VMath.qrotY((float) Math.PI) : VMath.QUAT_IDENTITY;
      float[] sm = VMath.trs(new float[]{0.0F, 0.0F, 0.0F}, flip, new float[]{scale, scale, scale}, new float[16]);
      float[] tmp = VMath.mul(base, pitchM, new float[16]);
      return VMath.mul(tmp, sm, full);
   }
}
