package net.vroidmodel.core.gltf;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.vroidmodel.core.math.VMath;

public final class NormalSmoother {
   public static volatile float angleDeg = 120.0F;

   private NormalSmoother() {
   }

   public static void apply(GltfModel m) {
      float ang = angleDeg;
      if (!(ang <= 0.0F)) {
         smooth(m, ang);
      }
   }

   public static void smooth(GltfModel m, float angleDeg) {
      List<GltfModel.Primitive> prims = new ArrayList<>();
      List<float[]> mats = new ArrayList<>();
      boolean[] seen = new boolean[m.meshes.size()];

      for (int ni = 0; ni < m.nodes.size(); ni++) {
         GltfModel.Node n = m.nodes.get(ni);
         if (n.mesh >= 0 && n.mesh < seen.length && !seen[n.mesh]) {
            seen[n.mesh] = true;
            float[] w = n.skin >= 0 ? VMath.identity() : worldMatrix(m, ni);

            for (GltfModel.Primitive p : m.meshes.get(n.mesh).primitives) {
               if (p.positions != null && p.normals != null && p.vertexCount != 0) {
                  prims.add(p);
                  mats.add(w);
               }
            }
         }
      }

      if (!prims.isEmpty()) {
         int total = 0;

         for (GltfModel.Primitive p : prims) {
            total += p.vertexCount;
         }

         float[] wp = new float[total * 3];
         float[] wn = new float[total * 3];
         float[] min = new float[]{Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE};
         float[] max = new float[]{-Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
         int base = 0;
         float[] tmp = new float[3];
         float[] o = new float[3];

         for (int k = 0; k < prims.size(); k++) {
            GltfModel.Primitive p = prims.get(k);
            float[] w = mats.get(k);

            for (int i = 0; i < p.vertexCount; i++) {
               tmp[0] = p.positions[i * 3];
               tmp[1] = p.positions[i * 3 + 1];
               tmp[2] = p.positions[i * 3 + 2];
               VMath.transformPoint(w, tmp, o);
               int j = (base + i) * 3;
               wp[j] = o[0];
               wp[j + 1] = o[1];
               wp[j + 2] = o[2];

               for (int c = 0; c < 3; c++) {
                  min[c] = Math.min(min[c], o[c]);
                  max[c] = Math.max(max[c], o[c]);
               }

               tmp[0] = p.normals[i * 3];
               tmp[1] = p.normals[i * 3 + 1];
               tmp[2] = p.normals[i * 3 + 2];
               VMath.transformDir(w, tmp, o);
               float l = VMath.len(o);
               if (l > 1.0E-8F) {
                  o[0] /= l;
                  o[1] /= l;
                  o[2] /= l;
               }

               wn[j] = o[0];
               wn[j + 1] = o[1];
               wn[j + 2] = o[2];
            }

            base += p.vertexCount;
         }

         float diag = (float)Math.sqrt(sq(max[0] - min[0]) + sq(max[1] - min[1]) + sq(max[2] - min[2]));
         float eps = Math.max(1.0E-6F, diag * 2.0E-5F);
         Map<Long, int[]> cells = new HashMap<>();
         int[] next = new int[total];

         for (int v = 0; v < total; v++) {
            long key = key(Math.round(wp[v * 3] / eps), Math.round(wp[v * 3 + 1] / eps), Math.round(wp[v * 3 + 2] / eps));
            int[] head = cells.get(key);
            if (head == null) {
               cells.put(key, new int[]{v});
               next[v] = -1;
            } else {
               next[v] = head[0];
               head[0] = v;
            }
         }

         float cos = (float)Math.cos(Math.toRadians(Math.min(179.9F, angleDeg)));
         float[] out = (float[])wn.clone();
         int[] members = new int[64];

         for (int[] head : cells.values()) {
            int cnt = 0;

            for (int v = head[0]; v >= 0; v = next[v]) {
               if (cnt == members.length) {
                  members = Arrays.copyOf(members, cnt * 2);
               }

               members[cnt++] = v;
            }

            if (cnt >= 2) {
               for (int a = 0; a < cnt; a++) {
                  int va = members[a];
                  float sx = 0.0F;
                  float sy = 0.0F;
                  float sz = 0.0F;

                  for (int b = 0; b < cnt; b++) {
                     int vb = members[b];
                     float d = wn[va * 3] * wn[vb * 3] + wn[va * 3 + 1] * wn[vb * 3 + 1] + wn[va * 3 + 2] * wn[vb * 3 + 2];
                     if (!(d < cos)) {
                        boolean dup = false;

                        for (int c = 0; c < b && cnt <= 32; c++) {
                           int vc = members[c];
                           float dd = wn[vc * 3] * wn[vb * 3] + wn[vc * 3 + 1] * wn[vb * 3 + 1] + wn[vc * 3 + 2] * wn[vb * 3 + 2];
                           float dva = wn[va * 3] * wn[vc * 3] + wn[va * 3 + 1] * wn[vc * 3 + 1] + wn[va * 3 + 2] * wn[vc * 3 + 2];
                           if (dd > 0.99999F && dva >= cos) {
                              dup = true;
                              break;
                           }
                        }

                        if (!dup) {
                           sx += wn[vb * 3];
                           sy += wn[vb * 3 + 1];
                           sz += wn[vb * 3 + 2];
                        }
                     }
                  }

                  float l = (float)Math.sqrt(sx * sx + sy * sy + sz * sz);
                  if (l > 1.0E-4F) {
                     out[va * 3] = sx / l;
                     out[va * 3 + 1] = sy / l;
                     out[va * 3 + 2] = sz / l;
                  }
               }
            }
         }

         base = 0;
         float[] inv = new float[16];

         for (int k = 0; k < prims.size(); k++) {
            GltfModel.Primitive p = prims.get(k);
            float[] w = mats.get(k);
            boolean identity = isIdentity(w);
            if (!identity) {
               VMath.invert(w, inv);
            }

            for (int i = 0; i < p.vertexCount; i++) {
               int j = (base + i) * 3;
               tmp[0] = out[j];
               tmp[1] = out[j + 1];
               tmp[2] = out[j + 2];
               if (!identity) {
                  VMath.transformDir(inv, tmp, o);
                  float l = VMath.len(o);
                  if (l > 1.0E-8F) {
                     tmp[0] = o[0] / l;
                     tmp[1] = o[1] / l;
                     tmp[2] = o[2] / l;
                  }
               }

               p.normals[i * 3] = tmp[0];
               p.normals[i * 3 + 1] = tmp[1];
               p.normals[i * 3 + 2] = tmp[2];
            }

            base += p.vertexCount;
         }
      }
   }

   private static float sq(float v) {
      return v * v;
   }

   private static long key(long x, long y, long z) {
      return x & 2097151L | (y & 2097151L) << 21 | (z & 2097151L) << 42;
   }

   private static boolean isIdentity(float[] m) {
      float[] id = VMath.identity();

      for (int i = 0; i < 16; i++) {
         if (Math.abs(m[i] - id[i]) > 1.0E-6F) {
            return false;
         }
      }

      return true;
   }

   private static float[] worldMatrix(GltfModel m, int node) {
      GltfModel.Node n = m.nodes.get(node);
      float[] local = VMath.trs(n.t, n.r, n.s, new float[16]);
      return n.parent >= 0 && n.parent != node ? VMath.mul(worldMatrix(m, n.parent), local, new float[16]) : local;
   }
}
