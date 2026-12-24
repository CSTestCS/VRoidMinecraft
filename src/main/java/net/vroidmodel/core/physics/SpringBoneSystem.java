package net.vroidmodel.core.physics;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.vroidmodel.core.math.VMath;
import net.vroidmodel.core.skeleton.Skeleton;
import net.vroidmodel.core.vrm.VrmData;

public final class SpringBoneSystem {
   public static volatile SpringBoneSystem.WaterQuery water;
   private static final double REBASE_DISTANCE = 32.0;
   private final float[] wind = new float[3];
   private double clock;
   private final Skeleton skel;
   private final PhysicsSettings settings;
   private final List<SpringBoneSystem.Joint> joints = new ArrayList<>();
   private final List<SpringBoneSystem.Collider> colliders = new ArrayList<>();
   private boolean needsReset = true;
   private double accumulator;
   private final float[] lastRoot = new float[3];
   private boolean hasLastRoot;
   /** World position the simulation is relative to: float world coordinates are too coarse far from spawn. */
   private final double[] origin = new double[3];
   private float[][] cachedLocal = new float[0][];
   private final float[] W = new float[16];
   private final float[] wModel = new float[16];
   private final float[] parentWorld = new float[16];
   private final float[] wRot = new float[4];
   private final float[] tq = new float[4];
   private final float[] tq2 = new float[4];
   private final float[] v0 = new float[3];
   private final float[] v1 = new float[3];
   private final float[] v2 = new float[3];
   private final float[] v3 = new float[3];
   private boolean hasWater;

   /** Moves the simulation origin near the given world position; {@link #update} expects matrices relative to it. */
   public double[] rebase(double x, double y, double z) {
      double dx = x - this.origin[0];
      double dy = y - this.origin[1];
      double dz = z - this.origin[2];
      if (dx * dx + dy * dy + dz * dz > REBASE_DISTANCE * REBASE_DISTANCE) {
         for (SpringBoneSystem.Joint j : this.joints) {
            shift(j.curTail, dx, dy, dz);
            shift(j.prevTail, dx, dy, dz);
         }

         shift(this.lastRoot, dx, dy, dz);
         this.origin[0] = x;
         this.origin[1] = y;
         this.origin[2] = z;
      }

      return this.origin;
   }

   private static void shift(float[] p, double dx, double dy, double dz) {
      p[0] = (float)(p[0] - dx);
      p[1] = (float)(p[1] - dy);
      p[2] = (float)(p[2] - dz);
   }

   public void setWind(float x, float y, float z) {
      this.wind[0] = x;
      this.wind[1] = y;
      this.wind[2] = z;
   }

   public int submergedCount() {
      int n = 0;

      for (SpringBoneSystem.Joint j : this.joints) {
         if (j.submerged) {
            n++;
         }
      }

      return n;
   }

   public float[] tailOf(int bone) {
      for (SpringBoneSystem.Joint j : this.joints) {
         if (j.bone == bone) {
            return (float[])j.curTail.clone();
         }
      }

      return null;
   }

   public SpringBoneSystem(Skeleton skel, PhysicsSettings settings) {
      this.skel = skel;
      this.settings = settings;
   }

   public int jointCount() {
      return this.joints.size();
   }

   public int colliderCount() {
      return this.colliders.size();
   }

   public int addColliders(List<VrmData.ColliderDef> defs) {
      int first = this.colliders.size();

      for (VrmData.ColliderDef d : defs) {
         if (d.node >= 0 && d.node < this.skel.bones.size()) {
            SpringBoneSystem.Collider c = new SpringBoneSystem.Collider();
            c.bone = d.node;
            c.offset = (float[])d.offset.clone();
            c.tail = (float[])d.tail.clone();
            c.radius = d.radius;
            c.capsule = d.capsule;
            this.colliders.add(c);
         } else {
            this.colliders.add(dummyCollider());
         }
      }

      return first;
   }

   private static SpringBoneSystem.Collider dummyCollider() {
      SpringBoneSystem.Collider c = new SpringBoneSystem.Collider();
      c.bone = -1;
      c.offset = new float[3];
      c.tail = new float[3];
      return c;
   }

   public void addSpring(VrmData.SpringDef def, int[] colliderIndices) {
      String cat = def.category == null ? classify(def.name) : def.category;
      PhysicsSettings.Category c = this.settings.get(cat);

      for (VrmData.JointDef jd : def.joints) {
         if (jd.node >= 0 && jd.node < this.skel.bones.size() && !this.isSimulated(jd.node)) {
            Skeleton.Bone b = this.skel.bones.get(jd.node);
            SpringBoneSystem.Joint j = new SpringBoneSystem.Joint();
            j.bone = jd.node;
            if (jd.tailNode >= 0 && jd.tailNode < this.skel.bones.size()) {
               j.localTail = (float[])this.skel.bones.get(jd.tailNode).restT.clone();
            } else {
               float[] dir = new float[3];
               if (b.parent >= 0) {
                  float[] pp = VMath.translation(this.skel.bones.get(b.parent).restModel, new float[3]);
                  float[] bp = VMath.translation(b.restModel, new float[3]);
                  dir[0] = bp[0] - pp[0];
                  dir[1] = bp[1] - pp[1];
                  dir[2] = bp[2] - pp[2];
               }

               if (VMath.len(dir) < 1.0E-6F) {
                  dir[1] = -1.0F;
               }

               VMath.normalize(dir);
               dir[0] *= 0.07F;
               dir[1] *= 0.07F;
               dir[2] *= 0.07F;
               float[] inv = VMath.qconj(b.restModelRot, new float[4]);
               j.localTail = VMath.qrotate(inv, dir, new float[3]);
            }

            j.lengthModel = VMath.dist(VMath.transformPoint(b.restModel, j.localTail, new float[3]), VMath.translation(b.restModel, new float[3]));
            if (!(j.lengthModel < 1.0E-5F)) {
               j.boneAxis = VMath.normalize((float[])j.localTail.clone());
               j.initLocalRot = (float[])b.restR.clone();
               j.stiffness = Math.max(0.0F, jd.stiffness * c.stiffnessMultiplier);
               j.gravityPower = Math.max(0.0F, jd.gravityPower * c.gravityMultiplier);
               j.dragForce = clamp01(jd.dragForce * c.dragMultiplier);
               j.hitRadius = Math.max(0.0F, jd.hitRadius);
               j.gravityDir = VMath.normalize((float[])jd.gravityDir.clone());
               j.colliders = colliderIndices;
               j.category = cat;
               j.maxAngle = cat.equals("bust") ? (float)Math.toRadians(Math.max(0.0F, Math.min(90.0F, this.settings.bustMaxAngle))) : Float.MAX_VALUE;
               j.windMul = c.windMultiplier * (cat.equals("bust") ? 0.1F : 1.0F);
               this.joints.add(j);
            }
         }
      }

      this.needsReset = true;
   }

   public boolean isSimulated(int bone) {
      for (SpringBoneSystem.Joint j : this.joints) {
         if (j.bone == bone) {
            return true;
         }
      }

      return false;
   }

   public static String classify(String name) {
      String n = name.toLowerCase(Locale.ROOT);
      if (n.contains("hair")
         || n.contains("ahoge")
         || n.contains("bang")
         || n.contains("ponytail")
         || n.contains("twintail")
         || n.contains("braid")
         || n.contains("sidelock")) {
         return "hair";
      } else if (n.contains("skirt")
         || n.contains("dress")
         || n.contains("coat")
         || n.contains("cloth")
         || n.contains("cape")
         || n.contains("cloak")
         || n.contains("ribbon")
         || n.contains("frill")
         || n.contains("robe")
         || n.contains("apron")
         || n.contains("scarf")
         || n.contains("sleeve")
         || n.contains("hood")
         || n.contains("tie")) {
         return "cloth";
      } else {
         return !n.contains("bust") && !n.contains("breast") ? "other" : "bust";
      }
   }

   private static float clamp01(float f) {
      return Math.max(0.0F, Math.min(1.0F, f));
   }

   public void requestReset() {
      this.needsReset = true;
   }

   public void update(float[] worldFromModel, float[] worldRotQ, float worldScale, double dtSeconds, boolean primary) {
      if (this.settings.enabled && !this.joints.isEmpty()) {
         if (!primary) {
            this.applyCached();
         } else {
            System.arraycopy(worldFromModel, 0, this.W, 0, 16);
            System.arraycopy(worldRotQ, 0, this.wRot, 0, 4);
            float[] root = (float[])VMath.translation(this.W, this.v0).clone();
            if (this.hasLastRoot && VMath.dist(root, this.lastRoot) > this.settings.resetDistance) {
               this.needsReset = true;
            }

            if (this.needsReset) {
               this.resetTails(worldScale);
               this.accumulator = 0.0;
            } else {
               float k = 1.0F - Math.max(0.0F, Math.min(1.0F, this.settings.movementInfluence));
               if (this.hasLastRoot && k > 0.0F) {
                  float dx = (root[0] - this.lastRoot[0]) * k;
                  float dy = (root[1] - this.lastRoot[1]) * k;
                  float dz = (root[2] - this.lastRoot[2]) * k;

                  for (SpringBoneSystem.Joint j : this.joints) {
                     j.curTail[0] = j.curTail[0] + dx;
                     j.curTail[1] = j.curTail[1] + dy;
                     j.curTail[2] = j.curTail[2] + dz;
                     j.prevTail[0] = j.prevTail[0] + dx;
                     j.prevTail[1] = j.prevTail[1] + dy;
                     j.prevTail[2] = j.prevTail[2] + dz;
                  }
               }
            }

            System.arraycopy(root, 0, this.lastRoot, 0, 3);
            this.hasLastRoot = true;
            SpringBoneSystem.WaterQuery wq = water;
            boolean anyWater = false;

            for (SpringBoneSystem.Joint j : this.joints) {
               j.submerged = wq != null && this.settings.waterBuoyancy > 0.0F && wq.isWater(this.origin[0] + j.curTail[0], this.origin[1] + j.curTail[1], this.origin[2] + j.curTail[2]);
               anyWater |= j.submerged;
            }

            this.hasWater = anyWater;
            float step = 1.0F / Math.max(10, this.settings.stepsPerSecond);
            this.accumulator = this.accumulator + Math.min(dtSeconds, 0.25);
            int steps = 0;

            do {
               boolean advance = this.accumulator >= step && steps < 8;
               if (advance) {
                  this.accumulator -= step;
               }

               this.solve(advance ? step : 0.0F, worldScale);
            } while (this.accumulator >= step && ++steps < 8);

            if (this.accumulator > step) {
               this.accumulator = 0.0;
            }

            this.cache();
         }
      }
   }

   private void resetTails(float worldScale) {
      this.skel.computeModel();

      for (SpringBoneSystem.Joint j : this.joints) {
         VMath.mul(this.W, this.skel.bones.get(j.bone).model, this.wModel);
         VMath.transformPoint(this.wModel, j.localTail, j.curTail);
         System.arraycopy(j.curTail, 0, j.prevTail, 0, 3);
      }

      this.needsReset = false;
   }

   private void updateColliders(float worldScale) {
      for (SpringBoneSystem.Collider c : this.colliders) {
         if (c.bone >= 0) {
            VMath.mul(this.W, this.skel.bones.get(c.bone).model, this.wModel);
            VMath.transformPoint(this.wModel, c.offset, c.wPos);
            if (c.capsule) {
               VMath.transformPoint(this.wModel, c.tail, c.wTail);
            }
         }
      }
   }

   private void solve(float dt, float worldScale) {
      this.updateColliders(worldScale);
      this.clock += dt;
      boolean windOn = this.settings.windEffects && (this.wind[0] != 0.0F || this.wind[1] != 0.0F || this.wind[2] != 0.0F);
      int ji = -1;

      for (SpringBoneSystem.Joint j : this.joints) {
         ji++;
         Skeleton.Bone b = this.skel.bones.get(j.bone);
         float length = j.lengthModel * worldScale;
         float[] pos = this.v0;
         float[] parentModelRot;
         if (b.parent >= 0) {
            Skeleton.Bone p = this.skel.bones.get(b.parent);
            VMath.mul(this.W, p.model, this.parentWorld);
            VMath.transformPoint(this.parentWorld, b.localT, pos);
            parentModelRot = p.modelRot;
         } else {
            VMath.transformPoint(this.W, b.localT, pos);
            parentModelRot = VMath.QUAT_IDENTITY;
         }

         float[] restWorldRot = VMath.qmul(this.wRot, parentModelRot, this.tq);
         VMath.qmul(restWorldRot, j.initLocalRot, restWorldRot);
         if (dt > 0.0F) {
            float[] axisW = VMath.qrotate(restWorldRot, j.boneAxis, this.v1);
            float sx = axisW[0] * j.stiffness * dt;
            float sy = axisW[1] * j.stiffness * dt;
            float sz = axisW[2] * j.stiffness * dt;
            float gx = j.gravityDir[0] * j.gravityPower * dt;
            float gy = j.gravityDir[1] * j.gravityPower * dt;
            float gz = j.gravityDir[2] * j.gravityPower * dt;
            float inert = 1.0F - j.dragForce;
            if (windOn && !j.submerged) {
               float fl = (float)(0.7 + 0.3 * Math.sin(this.clock * 5.3 + ji * 0.9) + 0.15 * Math.sin(this.clock * 11.7 + ji * 2.1));
               float k = j.windMul * fl * dt;
               gx += this.wind[0] * k;
               gy += this.wind[1] * k;
               gz += this.wind[2] * k;
            }

            if (j.submerged) {
               gx *= 0.15F;
               gy *= 0.15F;
               gz *= 0.15F;
               gy += this.settings.waterBuoyancy * dt;
               inert *= 1.0F - Math.max(0.0F, Math.min(1.0F, this.settings.waterDrag));
            }

            float nx = j.curTail[0] + (j.curTail[0] - j.prevTail[0]) * inert + sx + gx;
            float ny = j.curTail[1] + (j.curTail[1] - j.prevTail[1]) * inert + sy + gy;
            float nz = j.curTail[2] + (j.curTail[2] - j.prevTail[2]) * inert + sz + gz;
            float[] next = this.v2;
            next[0] = nx;
            next[1] = ny;
            next[2] = nz;
            constrainLength(pos, next, length);
            this.collide(j, pos, next, length, worldScale);
            System.arraycopy(j.curTail, 0, j.prevTail, 0, 3);
            System.arraycopy(next, 0, j.curTail, 0, 3);
         } else {
            constrainLength(pos, j.curTail, length);
         }

         float[] to = this.v3;
         to[0] = j.curTail[0] - pos[0];
         to[1] = j.curTail[1] - pos[1];
         to[2] = j.curTail[2] - pos[2];
         float[] inv = VMath.qconj(restWorldRot, this.tq2);
         VMath.qrotate(inv, to, to);
         VMath.normalize(to);
         if (j.maxAngle < (float)Math.PI) {
            limitSwing(j, to);
            // keep the simulated tail where the bone really is, so nothing winds up behind the limit
            float[] tail = VMath.qrotate(restWorldRot, to, this.v1);
            j.curTail[0] = pos[0] + tail[0] * length;
            j.curTail[1] = pos[1] + tail[1] * length;
            j.curTail[2] = pos[2] + tail[2] * length;
         }

         float[] delta = VMath.qfromTo(j.boneAxis, to, this.tq2);
         if (b.localR == null || b.localR.length != 4) {
            b.localR = new float[4];
         }

         VMath.qmul(j.initLocalRot, delta, b.localR);
         VMath.qnormalize(b.localR);
         this.skel.computeSubtree(j.bone);
      }
   }

   /** Eases the direction {@code to} (bone space, unit length) into a cone around the bone's rest axis. */
   private static void limitSwing(SpringBoneSystem.Joint j, float[] to) {
      float[] a = j.boneAxis;
      float cos = Math.max(-1.0F, Math.min(1.0F, a[0] * to[0] + a[1] * to[1] + a[2] * to[2]));
      float angle = (float)Math.acos(cos);
      float free = j.maxAngle * 0.5F;
      if (angle > free) {
         float room = j.maxAngle - free;
         float limited = room <= 1.0E-6F ? 0.0F : free + room * (float)Math.tanh((angle - free) / room);
         // swing direction perpendicular to the axis; none (tail flipped right over) means back to rest
         float px = to[0] - a[0] * cos;
         float py = to[1] - a[1] * cos;
         float pz = to[2] - a[2] * cos;
         float l = (float)Math.sqrt(px * px + py * py + pz * pz);
         float s = l < 1.0E-6F ? 0.0F : (float)Math.sin(limited) / l;
         float c = l < 1.0E-6F ? 1.0F : (float)Math.cos(limited);
         to[0] = a[0] * c + px * s;
         to[1] = a[1] * c + py * s;
         to[2] = a[2] * c + pz * s;
      }
   }

   private static void constrainLength(float[] pos, float[] tail, float length) {
      float dx = tail[0] - pos[0];
      float dy = tail[1] - pos[1];
      float dz = tail[2] - pos[2];
      float l = (float)Math.sqrt(dx * dx + dy * dy + dz * dz);
      if (l < 1.0E-7F) {
         tail[0] = pos[0];
         tail[1] = pos[1] - length;
         tail[2] = pos[2];
      } else {
         float k = length / l;
         tail[0] = pos[0] + dx * k;
         tail[1] = pos[1] + dy * k;
         tail[2] = pos[2] + dz * k;
      }
   }

   private void collide(SpringBoneSystem.Joint j, float[] pos, float[] next, float length, float worldScale) {
      if (j.colliders != null) {
         for (int ci : j.colliders) {
            if (ci >= 0 && ci < this.colliders.size()) {
               SpringBoneSystem.Collider c = this.colliders.get(ci);
               if (c.bone >= 0) {
                  float r = (j.hitRadius + c.radius) * worldScale;
                  float cx = c.wPos[0];
                  float cy = c.wPos[1];
                  float cz = c.wPos[2];
                  if (c.capsule) {
                     float sx = c.wTail[0] - cx;
                     float sy = c.wTail[1] - cy;
                     float sz = c.wTail[2] - cz;
                     float ll = sx * sx + sy * sy + sz * sz;
                     float t = ll < 1.0E-8F ? 0.0F : ((next[0] - cx) * sx + (next[1] - cy) * sy + (next[2] - cz) * sz) / ll;
                     t = Math.max(0.0F, Math.min(1.0F, t));
                     cx += sx * t;
                     cy += sy * t;
                     cz += sz * t;
                  }

                  float dx = next[0] - cx;
                  float dy = next[1] - cy;
                  float dz = next[2] - cz;
                  float d = (float)Math.sqrt(dx * dx + dy * dy + dz * dz);
                  if (d < r) {
                     if (d < 1.0E-6F) {
                        dx = 0.0F;
                        dy = -1.0F;
                        dz = 0.0F;
                        d = 1.0F;
                     }

                     float k = r / d;
                     next[0] = cx + dx * k;
                     next[1] = cy + dy * k;
                     next[2] = cz + dz * k;
                     constrainLength(pos, next, length);
                  }
               }
            }
         }
      }
   }

   private void cache() {
      if (this.cachedLocal.length != this.joints.size()) {
         this.cachedLocal = new float[this.joints.size()][];
      }

      for (int i = 0; i < this.joints.size(); i++) {
         if (this.cachedLocal[i] == null) {
            this.cachedLocal[i] = new float[4];
         }

         System.arraycopy(this.skel.bones.get(this.joints.get(i).bone).localR, 0, this.cachedLocal[i], 0, 4);
      }
   }

   private void applyCached() {
      if (this.cachedLocal.length == this.joints.size()) {
         for (int i = 0; i < this.joints.size(); i++) {
            if (this.cachedLocal[i] != null) {
               System.arraycopy(this.cachedLocal[i], 0, this.skel.bones.get(this.joints.get(i).bone).localR, 0, 4);
            }
         }

         this.skel.computeModel();
      }
   }

   static final class Collider {
      int bone;
      float[] offset;
      float[] tail;
      float radius;
      boolean capsule;
      final float[] wPos = new float[3];
      final float[] wTail = new float[3];
   }

   static final class Joint {
      int bone;
      float[] localTail;
      float[] boneAxis;
      float lengthModel;
      float[] initLocalRot;
      float stiffness;
      float gravityPower;
      float dragForce;
      float hitRadius;
      float[] gravityDir;
      int[] colliders;
      String category;
      final float[] curTail = new float[3];
      final float[] prevTail = new float[3];
      float windMul = 1.0F;
      float maxAngle = Float.MAX_VALUE;
      boolean submerged;
   }

   public interface WaterQuery {
      boolean isWater(double var1, double var3, double var5);
   }
}
