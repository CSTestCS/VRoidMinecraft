package net.vroidmodel.core;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.vroidmodel.core.gltf.GltfModel;
import net.vroidmodel.core.item.ArmorModel;
import net.vroidmodel.core.math.VMath;
import net.vroidmodel.core.skeleton.Skeleton;

/**
 * Last step of fitting armor made for another body. Scaling by average girth can't know about a fuller chest or a loose shirt, which would then
 * stick out through the armor. This measures both around the torso and lifts the armor just past the body where it has to, as one smooth
 * bulge that keeps all its layers in order.
 */
final class TorsoFit {
   private static final int ROWS = 56;
   private static final int COLS = 72;

   private final Skeleton skel;
   private final boolean[] limb;
   private final float[] low;
   private final float[] high;
   private final float unit;

   private TorsoFit(Skeleton skel, Map<String, Integer> humanoid, float[] low, float[] high, float unit) {
      this.skel = skel;
      this.low = low;
      this.high = high;
      this.unit = unit;
      this.limb = new boolean[skel.bones.size()];
      boolean[] root = new boolean[this.limb.length];
      humanoid.forEach((name, bone) -> root[bone] |= name.endsWith("UpperArm") || name.endsWith("UpperLeg") || name.equals("head"));

      for (int i = 0; i < this.limb.length; i++) {
         int b = i;

         for (int guard = 0; b >= 0 && guard < 512; guard++) {
            if (root[b]) {
               this.limb[i] = true;
               break;
            }

            b = skel.bones.get(b).parent;
         }
      }
   }

   /** Both sides must be in the avatar's rest pose; the item's positions are changed in place. */
   static void apply(List<DrawBatch> batches, ArmorModel item, Skeleton skel, Map<String, Integer> humanoid, float height) {
      Integer hips = humanoid.get("hips");
      Integer neck = humanoid.get("neck");
      if (hips == null || neck == null) {
         return;
      }

      float unit = Math.max(0.1F, height) / 1.6F;
      float[] lo = VMath.translation(skel.bones.get(hips).restModel, new float[3]);
      float[] hi = VMath.translation(skel.bones.get(neck).restModel, new float[3]);
      if (hi[1] - lo[1] < 0.1F * unit) {
         return;
      }

      TorsoFit fit = new TorsoFit(skel, humanoid, lo, hi, unit);
      float[] body = new float[ROWS * COLS];
      float[] armor = new float[ROWS * COLS];

      for (DrawBatch b : batches) {
         if (b.owner == item) {
            fit.measure(b, armor);
         } else if (!b.fromItem && !b.hidden && !ArmorModel.isHair(b.meshName, b.nodeName, b.materialName)) {
            fit.measure(b, body);
         }
      }

      float[] lift = fit.lift(body, armor);
      if (lift != null) {
         for (DrawBatch b : batches) {
            if (b.owner == item) {
               fit.push(b, lift);
            }
         }
      }
   }

   /** How much of a vertex hangs from the torso, 0..1. */
   private float torso(DrawBatch b, int v) {
      if (b.prim.joints == null || b.prim.weights == null) {
         return b.jointBones.length > 0 && b.jointBones[0] >= 0 && !this.limb[b.jointBones[0]] ? 1.0F : 0.0F;
      }

      float sum = 0.0F;

      for (int k = v * 4; k < v * 4 + 4; k++) {
         int j = b.prim.joints[k];
         if (b.prim.weights[k] > 0.0F && j < b.jointBones.length && b.jointBones[j] >= 0 && !this.limb[b.jointBones[j]]) {
            sum += b.prim.weights[k];
         }
      }

      return Math.min(1.0F, sum);
   }

   private float row(float y) {
      return (y - this.low[1]) / (this.high[1] - this.low[1]) * ROWS;
   }

   private float centerX(float y) {
      return this.low[0] + (this.high[0] - this.low[0]) * Math.max(0.0F, Math.min(1.0F, this.row(y) / ROWS));
   }

   private float centerZ(float y) {
      return this.low[2] + (this.high[2] - this.low[2]) * Math.max(0.0F, Math.min(1.0F, this.row(y) / ROWS));
   }

   private static float column(float dx, float dz) {
      return (float)((Math.atan2(dx, dz) / (2.0 * Math.PI) + 0.5) * COLS);
   }

   /** Records the outermost radius of a mesh in every direction around the spine. */
   private void measure(DrawBatch b, float[] out) {
      float[] p = b.prim.positions;
      float[] own = new float[b.prim.vertexCount];

      for (int v = 0; v < own.length; v++) {
         own[v] = this.torso(b, v);
      }

      int[] ix = b.prim.indices;
      float cell = Math.min((this.high[1] - this.low[1]) / ROWS, 0.01F * this.unit);

      for (int t = 0; t + 2 < ix.length; t += 3) {
         int a = ix[t] * 3;
         int c = ix[t + 1] * 3;
         int d = ix[t + 2] * 3;
         if (own[ix[t]] < 0.5F || own[ix[t + 1]] < 0.5F || own[ix[t + 2]] < 0.5F) {
            continue;
         }

         float size = Math.max(edge(p, a, c), Math.max(edge(p, c, d), edge(p, d, a)));
         int n = Math.max(1, Math.min(24, (int)Math.ceil(size / cell)));

         for (int i = 0; i <= n; i++) {
            for (int j = 0; j <= n - i; j++) {
               float u = (float)i / n;
               float w = (float)j / n;
               float r = 1.0F - u - w;
               float y = p[a + 1] * r + p[c + 1] * u + p[d + 1] * w;
               int row = (int)Math.floor(this.row(y));
               if (row >= 0 && row < ROWS) {
                  float x = p[a] * r + p[c] * u + p[d] * w - this.centerX(y);
                  float z = p[a + 2] * r + p[c + 2] * u + p[d + 2] * w - this.centerZ(y);
                  int at = row * COLS + Math.floorMod((int)Math.floor(column(x, z)), COLS);
                  out[at] = Math.max(out[at], (float)Math.sqrt(x * x + z * z));
               }
            }
         }
      }
   }

   private static float edge(float[] p, int a, int b) {
      float x = p[a] - p[b];
      float y = p[a + 1] - p[b + 1];
      float z = p[a + 2] - p[b + 2];
      return (float)Math.sqrt(x * x + y * y + z * z);
   }

   /** The distance to move the armor outwards per direction, or null if nothing sticks out. */
   private float[] lift(float[] body, float[] armor) {
      float gap = 0.008F * this.unit;
      float most = 0.09F * this.unit;
      float[] need = new float[ROWS * COLS];
      boolean any = false;

      for (int i = 0; i < need.length; i++) {
         if (armor[i] > 0.0F && body[i] > 0.0F) {
            need[i] = Math.max(0.0F, Math.min(most, body[i] + gap - armor[i]));
            any |= need[i] > gap;
         }
      }

      if (!any) {
         return null;
      }

      // Grow first, then soften by the same reach: the result is smooth and nowhere less than what is needed.
      float[] out = spread(need, 3, true);
      return spread(spread(out, 1, false), 2, false);
   }

   private static float[] spread(float[] v, int reach, boolean max) {
      float[] a = v;

      for (int axis = 0; axis < 2; axis++) {
         float[] out = new float[v.length];

         for (int r = 0; r < ROWS; r++) {
            for (int c = 0; c < COLS; c++) {
               float acc = 0.0F;

               for (int k = -reach; k <= reach; k++) {
                  int rr = axis == 0 ? Math.max(0, Math.min(ROWS - 1, r + k)) : r;
                  int cc = axis == 0 ? c : Math.floorMod(c + k, COLS);
                  float x = a[rr * COLS + cc];
                  acc = max ? Math.max(acc, x) : acc + x;
               }

               out[r * COLS + c] = max ? acc : acc / (2 * reach + 1);
            }
         }

         a = out;
      }

      return a;
   }

   private float sample(float[] v, float row, float col) {
      float r = Math.max(0.0F, Math.min(ROWS - 1.001F, row - 0.5F));
      int r0 = (int)r;
      float c = col - 0.5F;
      int c0 = (int)Math.floor(c);
      float fr = r - r0;
      float fc = c - c0;
      int a = Math.floorMod(c0, COLS);
      int b = Math.floorMod(c0 + 1, COLS);
      float top = v[r0 * COLS + a] * (1.0F - fc) + v[r0 * COLS + b] * fc;
      float bottom = v[(r0 + 1) * COLS + a] * (1.0F - fc) + v[(r0 + 1) * COLS + b] * fc;
      float x = top * (1.0F - fr) + bottom * fr;
      // Hems below the hips and collars above the neck ease back to where they were.
      float outside = Math.max(-row, row - ROWS) / ROWS;
      return outside <= 0.0F ? x : x * Math.max(0.0F, 1.0F - outside * 4.0F);
   }

   private void push(DrawBatch b, float[] lift) {
      float[] p = b.prim.positions;
      float[] old = p.clone();
      boolean moved = false;

      for (int v = 0; v < b.prim.vertexCount; v++) {
         int i = v * 3;
         float x = p[i] - this.centerX(p[i + 1]);
         float z = p[i + 2] - this.centerZ(p[i + 1]);
         float r = (float)Math.sqrt(x * x + z * z);
         float d = r < 1.0E-4F ? 0.0F : this.sample(lift, this.row(p[i + 1]), column(x, z)) * this.torso(b, v);
         if (d > 1.0E-5F) {
            p[i] += x / r * d;
            p[i + 2] += z / r * d;
            moved = true;
         }
      }

      if (moved) {
         turnNormals(b, old);
      }
   }

   /** Turns each normal the way the surface under it turned. Vertices split along UV seams are treated as one, so no edge appears there. */
   private static void turnNormals(DrawBatch b, float[] old) {
      int n = b.prim.vertexCount;
      int[] same = new int[n];
      Map<List<Float>, Integer> welded = new HashMap<>();

      for (int v = 0; v < n; v++) {
         Integer first = welded.putIfAbsent(List.of(old[v * 3], old[v * 3 + 1], old[v * 3 + 2]), v);
         same[v] = first == null ? v : first;
      }

      int[] ix = Arrays.copyOf(b.prim.indices, b.prim.indices.length);

      for (int i = 0; i < ix.length; i++) {
         ix[i] = same[ix[i]];
      }

      float[] before = GltfModel.generateNormals(old, ix);
      float[] after = GltfModel.generateNormals(b.prim.positions, ix);
      float[] a = new float[3];
      float[] c = new float[3];
      float[] m = new float[3];

      for (int v = 0; v < n; v++) {
         System.arraycopy(before, same[v] * 3, a, 0, 3);
         System.arraycopy(after, same[v] * 3, c, 0, 3);
         if (a[0] * c[0] + a[1] * c[1] + a[2] * c[2] > 0.2F) {
            System.arraycopy(b.prim.normals, v * 3, m, 0, 3);
            float[] turned = VMath.qrotate(ArmorFit.rotationBetween(a, c), m, new float[3]);
            System.arraycopy(VMath.normalize(turned), 0, b.prim.normals, v * 3, 3);
         }
      }
   }
}
