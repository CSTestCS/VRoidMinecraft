package net.vroidmodel.core.anim;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.Map.Entry;
import net.vroidmodel.core.math.VMath;

public final class AnimationController {
   private static final float PI = (float) Math.PI;
   private final AnimationLibrary lib;
   private final Map<String, Float> weights = new LinkedHashMap<>();
   private final Map<String, Float> times = new HashMap<>();
   private float phase;
   private float sFwd;
   private float sLeft;
   private float sVy;
   private float sSprint;
   private float airTime;
   private float climbPhase;
   private float blockW;
   private float eatW;
   private float useW;
   private float fpHoldR;
   private float fpHoldL;
   private float zombieW;
   private float jumpAir = -10.0F;
   private float emoteW;
   private float lastEmoteTime;
   private AnimationClip lastEmote;
   private boolean launchedUp;
   private String lastUse = "EMPTY";
   private final HumanoidPose out = new HumanoidPose();
   private final HumanoidPose tmp = new HumanoidPose();
   private final HumanoidPose tmp2 = new HumanoidPose();
   private final HumanoidPose partPose = new HumanoidPose();
   public final AnimationController.Placement placement = new AnimationController.Placement();
   private String state = "stand";
   private AnimationSpeeds speeds = new AnimationSpeeds();

   public float emoteWeight() {
      return this.emoteW;
   }

   public AnimationController(AnimationLibrary lib) {
      this.lib = lib;
      this.weights.put("stand", 1.0F);
   }

   public String state() {
      return this.state;
   }

   public boolean usable() {
      return this.lib != null && this.lib.has("idle") && this.lib.has("walk");
   }

   private float time(String k) {
      return this.times.getOrDefault(k, 0.0F);
   }

   private void advance(String k, float dt) {
      this.times.put(k, this.time(k) + dt * this.speeds.of(AnimationSpeeds.clipOf(k)));
   }

   public void setSpeeds(AnimationSpeeds s) {
      if (s != null) {
         this.speeds = s;
      }
   }

   private static float clamp(float v, float lo, float hi) {
      return Math.max(lo, Math.min(hi, v));
   }

   private static float approach(float cur, float target, float rate, float dt) {
      float k = 1.0F - (float)Math.exp(-rate * dt);
      return cur + (target - cur) * k;
   }

   public HumanoidPose update(PoseInput in, float dt, float hipsHeightM) {
      dt = clamp(dt, 0.0F, 0.1F);
      this.sFwd = approach(this.sFwd, in.moveForward, 12.0F, dt);
      this.sLeft = approach(this.sLeft, in.moveLeft, 12.0F, dt);
      this.sVy = approach(this.sVy, in.verticalSpeed, 10.0F, dt);
      this.sSprint = approach(this.sSprint, in.sprinting ? 1.0F : 0.0F, 6.0F, dt);
      this.airTime = !in.onGround && !in.inWater && !in.climbing ? this.airTime + dt : 0.0F;
      if (this.airTime == 0.0F) {
         this.jumpAir = -10.0F;
         this.launchedUp = false;
      } else if (this.airTime <= dt + 1.0E-4F) {
         this.launchedUp = in.verticalSpeed > 1.5F;
         this.jumpAir = this.launchedUp ? 0.0F : -10.0F;
      }

      this.state = this.pickState(in);
      this.weights.putIfAbsent(this.state, 0.0F);
      float fade = this.state.equals("sleep") ? 20.0F : 1.2F / Math.max(0.02F, this.speeds.crossfadeSeconds);
      float total = 0.0F;

      for (Entry<String, Float> e : this.weights.entrySet()) {
         float w = approach(e.getValue(), e.getKey().equals(this.state) ? 1.0F : 0.0F, fade, dt);
         e.setValue(w);
         total += w;
      }

      this.weights.entrySet().removeIf(e -> e.getValue() < 0.002F && !e.getKey().equals(this.state));
      this.out.reset();
      float acc = 0.0F;
      this.placement.horizontal = 0.0F;
      this.placement.seated = 0.0F;

      for (Entry<String, Float> e : this.weights.entrySet()) {
         float w = e.getValue() / Math.max(total, 1.0E-4F);
         if (!(w <= 0.0F)) {
            this.statePose(e.getKey(), in, dt, hipsHeightM, this.tmp);
            acc += w;
            if (acc <= w + 1.0E-6F) {
               this.out.copyFrom(this.tmp);
            } else {
               this.out.blend(this.tmp, w / acc, null, true);
            }

            if (e.getKey().equals("swim") || e.getKey().equals("fly")) {
               this.placement.horizontal += w;
            }

            if (e.getKey().equals("sit") || e.getKey().equals("ride")) {
               this.placement.seated += w;
            }
         }
      }

      this.emoteW = approach(this.emoteW, in.emote != null ? 1.0F : 0.0F, 8.0F, dt);
      if (in.emote != null) {
         this.lastEmote = in.emote;
      }

      if (in.emote != null) {
         this.lastEmoteTime = in.emoteTime;
      }

      if (this.emoteW > 0.002F && this.lastEmote != null) {
         HumanoidPose e = this.tmp2.reset().sample(this.lastEmote, this.lastEmoteTime);
         this.out.blend(e, this.emoteW, null, true);
      }

      if (this.emoteW < 0.5F) {
         this.overlays(in, dt);
      }

      float hy = in.headYawDeg;
      float hp = in.pitchDeg;
      in.headYawDeg = in.headYawDeg * (1.0F - this.emoteW);
      in.pitchDeg = in.pitchDeg * (1.0F - this.emoteW);
      this.headLook(in);
      in.headYawDeg = hy;
      in.pitchDeg = hp;
      this.placement.hipsOffsetY = this.out.hips[1];
      return this.out;
   }

   private String pickState(PoseInput in) {
      if (in.sleeping) {
         return "sleep";
      }

      if (!in.riding) {
         if (in.swimAmount > 0.5F) {
            return "swim";
         } else if (in.fallFlying) {
            return "fly";
         } else if (in.creativeFlying) {
            return Math.hypot(in.moveForward, in.moveLeft) > 3.0 ? "fly" : "hover";
         } else if (in.climbing && !in.onGround) {
            return "climb";
         } else if (!in.onGround && !in.inWater && this.airTime > 0.35F && this.sVy < -3.5F && this.airTime > this.jumpAir + 0.6F) {
            return "fall";
         } else if (!in.onGround && !in.inWater && this.airTime > 0.06F && this.airTime < 1.6F) {
            return "jump";
         } else {
            return in.crouching ? "crouch" : "stand";
         }
      } else {
         return in.vehicleLiving && this.lib.has("rideMob") ? "ride" : (this.lib.has("sit") ? "sit" : "ride");
      }
   }

   private void statePose(String s, PoseInput in, float dt, float hipsM, HumanoidPose p) {
      p.reset();
      switch (s) {
         case "stand":
            this.locomotion(in, dt, hipsM, p);
            break;
         case "crouch":
            this.crouch(in, dt, hipsM, p);
            break;
         case "swim":
            AnimationClip swim = this.lib.get("swim");
            float sp = (float)Math.hypot(this.sFwd, this.sLeft) + Math.abs(this.sVy) * 0.5F;
            this.advance("swim", dt * clamp(0.6F + sp / 3.0F, 0.6F, 1.8F));
            if (swim != null) {
               p.sample(swim, this.time("swim"));
            }
            break;
         case "fly":
            AnimationClip cx = this.lib.get("flying");
            this.advance("fly", dt);
            if (cx != null) {
               p.sample(cx, this.time("fly"));
            }
            break;
         case "hover":
            AnimationClip hover = this.lib.get("idle");
            this.advance("hover", dt);
            this.times.put("idle", this.time("hover"));
            if (hover != null) {
               p.sample(hover, this.time("idle"));
            }

            p.preRotate("leftUpperLeg", VMath.qrotX(-0.15F));
            p.preRotate("rightUpperLeg", VMath.qrotX(0.05F));
            p.preRotate("leftLowerLeg", VMath.qrotX(0.35F));
            p.preRotate("rightLowerLeg", VMath.qrotX(0.2F));
            break;
         case "sit":
            this.advance("sit", dt);
            AnimationClip c = this.lib.get("sit");
            if (c != null) {
               p.sample(c, this.time("sit"));
            }
            break;
         case "ride":
            this.advance("ride", dt);
            AnimationClip ride = this.lib.get("rideMob");
            if (ride != null) {
               p.sample(ride, this.time("ride"));
            }

            float bob = (float)Math.sin(this.time("ride") * 9.0F) * 0.03F * clamp(in.walkSpeed * 2.0F, 0.0F, 1.0F);
            p.hips[1] = p.hips[1] + bob;
            break;
         case "climb":
            this.climb(in, dt, p);
            break;
         case "fall":
            this.fall(in, dt, p);
            break;
         case "jump":
            this.jump(in, dt, p);
            break;
         case "sleep":
            this.sleep(in, dt, p);
            break;
         default:
            this.locomotion(in, dt, hipsM, p);
      }
   }

   private void locomotion(PoseInput in, float dt, float hipsM, HumanoidPose p) {
      AnimationClip idle = this.lib.get("idle");
      this.advance("idle", dt);
      if (idle != null) {
         p.sample(idle, this.time("idle"));
      }

      float speed = (float)Math.hypot(this.sFwd, this.sLeft);
      float moveW = clamp((speed - 0.3F) / 0.9F, 0.0F, 1.0F);
      if (!(moveW <= 0.0F)) {
         float fw = Math.max(0.0F, this.sFwd);
         float bw = Math.max(0.0F, -this.sFwd);
         float lw = Math.max(0.0F, this.sLeft);
         float rw = Math.max(0.0F, -this.sLeft);
         float sum = fw + bw + lw + rw;
         fw /= sum;
         bw /= sum;
         lw /= sum;
         rw /= sum;
         AnimationClip walk = this.lib.get("walk");
         AnimationClip run = this.lib.get("run");
         AnimationClip back = this.lib.has("walkBackwards") ? this.lib.get("walkBackwards") : walk;
         AnimationClip left = this.lib.has("walkLeft") ? this.lib.get("walkLeft") : walk;
         AnimationClip right = this.lib.has("walkRight") ? this.lib.get("walkRight") : walk;
         float runW = run != null ? this.sSprint * fw : 0.0F;
         AnimationClip dom = runW > 0.5F ? run : (fw >= Math.max(bw, Math.max(lw, rw)) ? walk : (bw >= Math.max(lw, rw) ? back : (lw >= rw ? left : right)));
         float natural = Math.max(0.3F, dom.rootSpeed * hipsM);
         float rate = this.speeds.matchMovementSpeed
            ? clamp(speed / natural, this.speeds.minMovementRate, dom == run ? Math.min(1.5F, this.speeds.maxMovementRate) : this.speeds.maxMovementRate)
            : 1.0F;
         rate *= this.speeds.of(dom.name);
         this.phase = (this.phase + dt * rate / Math.max(0.1F, dom.duration())) % 1.0F;
         HumanoidPose move = this.tmp2.reset();
         float acc = 0.0F;
         Object[][] parts = new Object[][]{{walk, fw * (1.0F - (run != null ? this.sSprint : 0.0F))}, {run, runW}, {back, bw}, {left, lw}, {right, rw}};
         HumanoidPose part = this.partPose;

         for (Object[] o : parts) {
            AnimationClip c = (AnimationClip)o[0];
            float w = (Float)o[1];
            if (c != null && !(w <= 0.001F)) {
               part.reset().sample(c, this.phase * c.duration());
               acc += w;
               if (acc <= w + 1.0E-6F) {
                  move.copyFrom(part);
               } else {
                  move.blend(part, w / acc, null, true);
               }
            }
         }

         if (acc > 0.0F) {
            p.blend(move, moveW, null, true);
         }
      }
   }

   private void crouch(PoseInput in, float dt, float hipsM, HumanoidPose p) {
      AnimationClip idle = this.lib.get("sneakIdle");
      AnimationClip fwd = this.lib.get("sneakForward");
      this.advance("sneakIdle", dt);
      if (idle != null) {
         p.sample(idle, this.time("sneakIdle"));
      } else {
         AnimationClip i = this.lib.get("idle");
         if (i != null) {
            p.sample(i, this.time("idle"));
         }
      }

      float speed = (float)Math.hypot(this.sFwd, this.sLeft);
      float moveW = clamp((speed - 0.15F) / 0.5F, 0.0F, 1.0F);
      if (fwd != null && !(moveW <= 0.0F)) {
         float natural = Math.max(0.3F, fwd.rootSpeed * hipsM);
         float rate = this.speeds.matchMovementSpeed ? clamp(speed / natural, this.speeds.minMovementRate, this.speeds.maxMovementRate) : 1.0F;
         rate *= this.speeds.of("sneakForward");
         float dir = this.sFwd < -0.1F && Math.abs(this.sFwd) > Math.abs(this.sLeft) ? -1.0F : 1.0F;
         float t = this.time("sneakFwd") + dir * dt * rate;
         this.times.put("sneakFwd", t);
         HumanoidPose m = this.tmp2.reset().sample(fwd, t);
         p.blend(m, moveW, null, true);
      }
   }

   private static void armsDown(HumanoidPose p, float downDeg) {
      float d = (float)Math.toRadians(downDeg);
      p.set("leftUpperArm", VMath.qrotZ(-d));
      p.set("rightUpperArm", VMath.qrotZ(d));
   }

   private static float[] limb(float x, float y, float z) {
      float[] q = VMath.qmul(VMath.qrotY(y), VMath.qrotX(x), new float[4]);
      return VMath.qmul(q, VMath.qrotZ(z), q);
   }

   private void climb(PoseInput in, float dt, HumanoidPose p) {
      this.climbPhase = this.climbPhase + dt * clamp(Math.abs(this.sVy) * 2.4F, 0.0F, 5.0F) * this.speeds.of("climb");
      float c = this.climbPhase;
      float a = (float)Math.sin(c);
      float b = (float)Math.sin(c + (float) Math.PI);
      float down = (float)Math.toRadians(80.0);
      p.set("spine", VMath.qrotX(0.12F));
      p.set("head", VMath.qrotX(-0.25F));
      p.set("leftUpperArm", limb(-2.55F + 0.4F * a, -0.15F, -down));
      p.set("rightUpperArm", limb(-2.55F + 0.4F * b, 0.15F, down));
      p.set("leftLowerArm", VMath.qrotY(-(0.7F - 0.4F * a)));
      p.set("rightLowerArm", VMath.qrotY(0.7F - 0.4F * b));
      p.set("leftUpperLeg", VMath.qrotX(-0.35F - 0.55F * Math.max(0.0F, b)));
      p.set("rightUpperLeg", VMath.qrotX(-0.35F - 0.55F * Math.max(0.0F, a)));
      p.set("leftLowerLeg", VMath.qrotX(0.55F + 0.8F * Math.max(0.0F, b)));
      p.set("rightLowerLeg", VMath.qrotX(0.55F + 0.8F * Math.max(0.0F, a)));
      p.set("leftFoot", VMath.qrotX(-0.2F));
      p.set("rightFoot", VMath.qrotX(-0.2F));
      p.hips[2] = -0.04F;
   }

   private void fall(PoseInput in, float dt, HumanoidPose p) {
      this.advance("fall", dt);
      float t = this.time("fall") * 7.0F;
      float f = (float)Math.sin(t) * 0.12F;
      p.set("spine", VMath.qrotX(-0.12F));
      p.set("head", VMath.qrotX(0.15F));
      p.set("leftUpperArm", limb(-0.3F + f, 0.0F, (float)Math.toRadians(-20.0)));
      p.set("rightUpperArm", limb(-0.3F - f, 0.0F, (float)Math.toRadians(20.0)));
      p.set("leftLowerArm", VMath.qrotY(-0.5F));
      p.set("rightLowerArm", VMath.qrotY(0.5F));
      p.set("leftUpperLeg", VMath.qrotX(-0.45F + f));
      p.set("rightUpperLeg", VMath.qrotX(-0.1F - f));
      p.set("leftLowerLeg", VMath.qrotX(0.75F));
      p.set("rightLowerLeg", VMath.qrotX(0.35F));
   }

   private void jump(PoseInput in, float dt, HumanoidPose p) {
      AnimationClip c = this.lib.get("jump");
      if (c != null) {
         this.advance("jump", dt);
         if (this.airTime <= dt + 1.0E-4F) {
            this.times.put("jump", Math.min(c.duration() * 0.25F, 0.25F));
         }

         p.sample(c, Math.min(this.time("jump"), c.duration()));
         p.hips[1] = Math.min(p.hips[1], 0.05F);
      } else {
         AnimationClip idle = this.lib.get("idle");
         if (idle != null) {
            p.sample(idle, this.time("idle"));
         }

         float up = clamp(this.sVy / 4.0F, -1.0F, 1.0F);
         float tuck = clamp(0.55F + 0.45F * up, 0.1F, 1.0F);
         float reach = clamp(-up, 0.0F, 1.0F);
         float lead = (float)Math.sin(this.airTime * 3.0F) * 0.08F;
         p.set("spine", VMath.qrotX(0.08F * tuck));
         p.set("leftUpperLeg", VMath.qrotX(-0.95F * tuck + 0.15F * reach + lead));
         p.set("rightUpperLeg", VMath.qrotX(-0.5F * tuck + 0.05F * reach - lead));
         p.set("leftLowerLeg", VMath.qrotX(1.25F * tuck + 0.15F * reach));
         p.set("rightLowerLeg", VMath.qrotX(0.8F * tuck + 0.25F * reach));
         p.set("leftFoot", VMath.qrotX(-0.25F * tuck));
         p.set("rightFoot", VMath.qrotX(-0.2F * tuck));
         float down = (float)Math.toRadians(72.0);
         float armUp = 0.55F * clamp(up + 0.4F, 0.0F, 1.0F) + 0.25F * reach;
         p.set("leftUpperArm", limb(-armUp, 0.1F, -down * (0.8F - 0.35F * reach)));
         p.set("rightUpperArm", limb(-armUp, -0.1F, down * (0.8F - 0.35F * reach)));
         p.set("leftLowerArm", VMath.qrotY(-0.45F));
         p.set("rightLowerArm", VMath.qrotY(0.45F));
         p.hips[1] = p.hips[1] + 0.03F * tuck;
      }
   }

   private void sleep(PoseInput in, float dt, HumanoidPose p) {
      armsDown(p, 82.0F);
      this.advance("sleep", dt);
      float br = (float)Math.sin(this.time("sleep") * 1.0F) * 0.02F;
      p.set("chest", VMath.qrotX(-br));
      p.set("head", VMath.qrotX(-0.1F));
      p.set("leftLowerArm", VMath.qrotY(-0.15F));
      p.set("rightLowerArm", VMath.qrotY(0.15F));
      p.set("leftUpperLeg", VMath.qrotZ(-0.03F));
      p.set("rightUpperLeg", VMath.qrotZ(0.03F));
      p.set("leftFoot", VMath.qrotX(0.4F));
      p.set("rightFoot", VMath.qrotX(0.4F));
   }

   private void overlays(PoseInput in, float dt) {
      if (!this.state.equals("sleep")) {
         boolean seated = this.state.equals("sit") || this.state.equals("ride");
         this.zombieW = approach(this.zombieW, in.zombieArmsDeg > 0.0F ? 1.0F : 0.0F, 8.0F, dt);
         if (this.zombieW > 0.01F && !seated) {
            this.zombieArms(in, this.zombieW);
         }

         boolean fpR = in.firstPersonHoldDeg > 0.0F && in.rightArmPose.equals("ITEM");
         boolean fpL = in.firstPersonHoldDeg > 0.0F && in.leftArmPose.equals("ITEM");
         this.fpHoldR = approach(this.fpHoldR, fpR ? 1.0F : 0.0F, 10.0F, dt);
         this.fpHoldL = approach(this.fpHoldL, fpL ? 1.0F : 0.0F, 10.0F, dt);
         if (this.fpHoldR > 0.01F) {
            this.firstPersonHold(in, true, this.fpHoldR);
         }

         if (this.fpHoldL > 0.01F) {
            this.firstPersonHold(in, false, this.fpHoldL);
         }

         boolean blocking = in.rightArmPose.equals("BLOCK") || in.leftArmPose.equals("BLOCK");
         this.blockW = approach(this.blockW, blocking ? 1.0F : 0.0F, 14.0F, dt);
         if (this.blockW > 0.01F && this.lib.has("block")) {
            this.advance("block", dt);
            HumanoidPose b = this.tmp.reset().sample(this.lib.get("block"), this.time("block"));
            if (in.leftArmPose.equals("BLOCK") && !in.rightArmPose.equals("BLOCK")) {
               b = b.mirrored();
            }

            this.out.blend(b, this.blockW, armsAndSpine(seated), false);
         }

         float a = in.attackAnim;
         if (a > 0.0F) {
            float env = clamp(Math.min(a * 5.0F, (1.0F - a) * 3.0F), 0.0F, 1.0F);
            if (in.holdingWeapon && this.lib.has("swordAttack")) {
               AnimationClip c = this.lib.get("swordAttack");
               float t0 = 8.0F / c.fps;
               float t1 = Math.min(c.duration(), 30.0F / c.fps);
               HumanoidPose s = this.tmp.reset().sample(c, t0 + (t1 - t0) * a);
               if (!in.attackRightArm) {
                  s = s.mirrored();
               }

               this.out.blend(s, env, armsAndSpine(seated), false);
            } else {
               this.punch(in, a, env);
            }
         }

         String use = !in.useAnim.equals("NONE") ? in.useAnim : "EMPTY";
         boolean eating = use.equals("EAT") || use.equals("DRINK");
         this.eatW = approach(this.eatW, eating ? 1.0F : 0.0F, 12.0F, dt);
         if (this.eatW > 0.01F) {
            this.eat(in, this.eatW, dt);
         }

         String rp = in.rightArmPose;
         String lp = in.leftArmPose;
         boolean special = !rp.equals("EMPTY") && !rp.equals("ITEM") && !rp.equals("BLOCK") || !lp.equals("EMPTY") && !lp.equals("ITEM") && !lp.equals("BLOCK");
         if (special) {
            this.lastUse = rp + "/" + lp;
         }

         this.useW = approach(this.useW, special ? 1.0F : 0.0F, 12.0F, dt);
         if (this.useW > 0.01F) {
            String[] parts = this.lastUse.split("/");
            this.advance("brush", dt);
            this.itemPose(in, parts[0], parts.length > 1 ? parts[1] : "EMPTY", this.useW);
         }
      }
   }

   private static Set<String> armsAndSpine(boolean seated) {
      return HumanoidPose.UPPER;
   }

   private void punch(PoseInput in, float a, float env) {
      boolean right = in.attackRightArm;
      String side = right ? "right" : "left";
      float s = (float)Math.sin(Math.sqrt(a) * (float) Math.PI);
      float sgn = right ? 1.0F : -1.0F;
      HumanoidPose p = this.tmp.reset().copyFrom(this.out);
      p.set(side + "UpperArm", limb(-1.55F * s - 0.1F, 0.3F * s * sgn, (float)Math.toRadians(76.0) * sgn));
      p.set(side + "LowerArm", VMath.qrotY(sgn * (0.9F - 0.8F * s)));
      p.preRotate("spine", VMath.qrotY(-0.25F * s * sgn));
      p.preRotate("chest", VMath.qrotY(-0.15F * s * sgn));
      this.out.blend(p, env, HumanoidPose.UPPER, false);
   }

   private void zombieArms(PoseInput in, float w) {
      HumanoidPose p = this.tmp.reset().copyFrom(this.out);
      float raise = (float)Math.toRadians(Math.max(1.0F, in.zombieArmsDeg));
      float down = (float)Math.toRadians(76.0);
      float sway = (float)Math.sin(in.ageTicks * 0.067F) * 0.05F;
      p.set("rightUpperArm", limb(-raise - sway, -0.05F, down));
      p.set("leftUpperArm", limb(-raise + sway, 0.05F, -down));
      p.set("rightLowerArm", VMath.qrotY(0.1F));
      p.set("leftLowerArm", VMath.qrotY(-0.1F));
      this.out.blend(p, w, HumanoidPose.UPPER, false);
   }

   private void firstPersonHold(PoseInput in, boolean right, float w) {
      String side = right ? "right" : "left";
      float sgn = right ? 1.0F : -1.0F;
      float pitch = clamp(in.pitchDeg, -80.0F, 80.0F);
      float raise = (float)Math.toRadians(clamp(in.firstPersonHoldDeg - pitch * 0.6F, 10.0F, 160.0F));
      HumanoidPose p = this.tmp.reset().copyFrom(this.out);
      float down = (float)Math.toRadians(76.0);
      p.set(side + "UpperArm", limb(-raise, -0.12F * sgn, down * sgn));
      p.set(side + "LowerArm", VMath.qrotY(sgn * 0.25F));
      p.set(side + "Hand", VMath.qrotZ(0.1F * sgn));
      this.out.blend(p, w, HumanoidPose.UPPER, false);
   }

   private void eat(PoseInput in, float w, float dt) {
      boolean right = in.useRightHand;
      String side = right ? "right" : "left";
      float sgn = right ? 1.0F : -1.0F;
      this.advance("eat", dt);
      float bob = (float)Math.sin(this.time("eat") * 26.0F) * 0.08F;
      HumanoidPose p = this.tmp.reset().copyFrom(this.out);
      p.set(side + "UpperArm", limb(-1.25F + bob, 0.75F * sgn, (float)Math.toRadians(60.0) * sgn));
      p.set(side + "LowerArm", VMath.qrotY(sgn * (2.0F + bob)));
      p.set(side + "Hand", VMath.qrotZ(0.3F * sgn));
      if (in.useAnim.equals("DRINK")) {
         p.preRotate("head", VMath.qrotX(-0.35F));
      } else {
         p.preRotate("head", VMath.qrotX(0.12F + bob));
      }

      this.out.blend(p, w, HumanoidPose.UPPER, false);
   }

   private void itemPose(PoseInput in, String rp, String lp, float w) {
      HumanoidPose p = this.tmp.reset().copyFrom(this.out);
      float pitch = (float)Math.toRadians(clamp(in.pitchDeg, -80.0F, 80.0F));
      float yaw = (float)Math.toRadians(clamp(in.headYawDeg, -60.0F, 60.0F));
      float down = (float)Math.toRadians(72.0);
      boolean bow = rp.equals("BOW_AND_ARROW") || lp.equals("BOW_AND_ARROW");
      boolean xbow = rp.startsWith("CROSSBOW") || lp.startsWith("CROSSBOW");
      if (!bow && !xbow) {
         for (int i = 0; i < 2; i++) {
            boolean right = i == 0;
            String pose = right ? rp : lp;
            float in2 = right ? 1.0F : -1.0F;

            float[] a = switch (pose) {
               case "THROW_TRIDENT", "SPEAR" -> new float[]{-2.9F, 0.1F * in2, 0.1F};
               case "SPYGLASS" -> new float[]{-1.75F + pitch * 0.5F, 0.75F * in2, 2.0F};
               case "TOOT_HORN" -> new float[]{-1.5F, 0.75F * in2, 1.9F};
               case "BRUSH" -> new float[]{-0.8F + (float)Math.sin(this.time("brush") * 16.0F) * 0.15F, 0.2F * in2, 0.5F};
               default -> null;
            };
            if (a != null) {
               String side = right ? "right" : "left";
               p.set(side + "UpperArm", VMath.qmul(VMath.qrotY(a[1]), VMath.qmul(VMath.qrotX(a[0]), VMath.qrotZ(down * in2), new float[4]), new float[4]));
               p.set(side + "LowerArm", VMath.qrotY(a[2] * in2));
            }
         }
      } else {
         boolean rightLeads = rp.equals("BOW_AND_ARROW") || rp.startsWith("CROSSBOW");
         float fwd = (float) (-Math.PI / 2) + pitch;
         p.set(
            "rightUpperArm",
            VMath.qmul(VMath.qrotY((rightLeads ? 0.15F : 0.55F) - yaw), VMath.qmul(VMath.qrotX(fwd), VMath.qrotZ(down), new float[4]), new float[4])
         );
         p.set(
            "leftUpperArm",
            VMath.qmul(VMath.qrotY((rightLeads ? -0.55F : -0.15F) - yaw), VMath.qmul(VMath.qrotX(fwd), VMath.qrotZ(-down), new float[4]), new float[4])
         );
         float bend = xbow ? 0.6F : 0.2F;
         p.set("rightLowerArm", VMath.qrotY(rightLeads ? 0.05F : bend + 0.5F));
         p.set("leftLowerArm", VMath.qrotY(rightLeads ? -(bend + 0.5F) : -0.05F));
         p.preRotate("spine", VMath.qrotY(rightLeads ? 0.25F : -0.25F));
      }

      this.out.blend(p, w, HumanoidPose.UPPER, false);
   }

   private void headLook(PoseInput in) {
      float yaw = (float)Math.toRadians(clamp(in.headYawDeg, -85.0F, 85.0F));
      float pitch = (float)Math.toRadians(clamp(in.pitchDeg, -80.0F, 80.0F));
      if (this.state.equals("swim") || this.state.equals("fly")) {
         pitch *= 0.3F;
      }

      if (this.state.equals("sleep")) {
         yaw = 0.0F;
         pitch = 0.0F;
      }

      this.out.preRotate("neck", VMath.qmul(VMath.qrotY(-yaw * 0.35F), VMath.qrotX(pitch * 0.35F), new float[4]));
      this.out.preRotate("head", VMath.qmul(VMath.qrotY(-yaw * 0.65F), VMath.qrotX(pitch * 0.65F), new float[4]));
   }

   public static final class Placement {
      public float horizontal;
      public float seated;
      public float hipsOffsetY;
   }
}
