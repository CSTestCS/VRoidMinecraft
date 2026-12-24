package net.vroidmodel.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Map.Entry;
import net.vroidmodel.core.gltf.GltfModel;
import net.vroidmodel.core.item.ArmorModel;
import net.vroidmodel.core.math.VMath;
import net.vroidmodel.core.skeleton.Skeleton;

public final class ArmorFit {
   private static final Map<String, String[]> CHILD = new HashMap<>();
   final float[][] P;
   final float[][] Q;
   final float[][] R;
   final float[][] axis;
   final float[] len;
   final float[] rad;
   final String[] names;
   final int[] nodeEntry;
   public float maxShift;
   public boolean identity = true;

   static String[] childrenOf(String humanBone) {
      return CHILD.get(humanBone);
   }

   private static boolean isTorso(String h) {
      return h.equals("hips") || h.equals("spine") || h.equals("chest") || h.equals("upperChest") || h.equals("neck");
   }

   private ArmorFit(int entries, int nodes) {
      this.P = new float[entries][];
      this.Q = new float[entries][];
      this.R = new float[entries][];
      this.axis = new float[entries][];
      this.len = new float[entries];
      this.rad = new float[entries];
      this.names = new String[entries];
      this.nodeEntry = new int[nodes];
   }

   public static ArmorFit compute(
      ArmorModel it, AvatarModel avatar, Skeleton skel, Map<String, Integer> avatarHumanoid, float[][] itemWorldAligned, int[] map, float[] align
   ) {
      return compute(it, avatar, skel, avatarHumanoid, itemWorldAligned, map, align, 0.0F);
   }

   public static ArmorFit compute(
      ArmorModel it,
      AvatarModel avatar,
      Skeleton skel,
      Map<String, Integer> avatarHumanoid,
      float[][] itemWorldAligned,
      int[] map,
      float[] align,
      float clearance
   ) {
      if (it.vrm != null && !it.vrm.humanoid.isEmpty()) {
         GltfModel g = it.gltf;
         List<String> shared = new ArrayList<>();

         for (Entry<String, Integer> e : it.vrm.humanoid.entrySet()) {
            Integer b = avatarHumanoid.get(e.getKey());
            int n = e.getValue();
            if (b != null && n >= 0 && n < map.length && map[n] == b) {
               shared.add(e.getKey());
            }
         }

         if (shared.isEmpty()) {
            return null;
         }

         Collections.sort(shared);
         float s = (float)Math.cbrt(Math.abs(det3(align)));
         float unit = s > 0.0F ? (float)Math.pow(10.0, Math.round(Math.log10(s))) : 1.0F;
         float bodyScale = s > 0.0F ? clamp(s / unit, 0.6F, 1.6F) : 1.0F;
         ArmorFit f = new ArmorFit(shared.size(), g.nodes.size());
         Map<String, Integer> index = new HashMap<>();

         for (int i = 0; i < shared.size(); i++) {
            String h = shared.get(i);
            f.names[i] = h;
            index.put(h, i);
            int n = it.vrm.humanoid.get(h);
            f.P[i] = VMath.translation(itemWorldAligned[n], new float[3]);
            f.Q[i] = VMath.translation(skel.bones.get(avatarHumanoid.get(h)).restModel, new float[3]);
            f.R[i] = (float[])VMath.QUAT_IDENTITY.clone();
            f.len[i] = 1.0F;
            f.rad[i] = 1.0F / bodyScale;
         }

         for (int i = 0; i < shared.size(); i++) {
            String[] kids = CHILD.get(f.names[i]);
            if (kids != null) {
               for (String k : kids) {
                  Integer c = index.get(k);
                  if (c != null) {
                     float[] di = sub(f.P[c], f.P[i]);
                     float[] da = sub(f.Q[c], f.Q[i]);
                     float li = norm(di);
                     float la = norm(da);
                     if (!(li < 1.0E-4F) && !(la < 1.0E-4F)) {
                        float lo = isTorso(f.names[i]) ? 0.75F : 0.5F;
                        float hi = isTorso(f.names[i]) ? 1.33F : 2.0F;
                        f.len[i] = clamp(la / li, lo, hi);
                        float[] ui = scale(di, 1.0F / li);
                        float[] ua = scale(da, 1.0F / la);
                        f.axis[i] = ui;
                        float dot = clamp(ui[0] * ua[0] + ui[1] * ua[1] + ui[2] * ua[2], -1.0F, 1.0F);
                        if (dot > 0.5F) {
                           f.R[i] = rotationBetween(ui, ua);
                        }
                     }
                     break;
                  }
               }
            }
         }

         float[] ri = girth(g, align, f, it.vrm.humanoid, index, true, false);
         float[] rs = girth(avatar.gltf, VMath.identity(), f, avatar.vrm.humanoid, index, false, false);
         float[] ra = girth(avatar.gltf, VMath.identity(), f, avatar.vrm.humanoid, index, false, true);
         boolean sameBody = true;

         for (int i = 0; i < shared.size(); i++) {
            float bodyRatio = ri[i] > 1.0E-4F && rs[i] > 1.0E-4F ? rs[i] / ri[i] : 1.0F / bodyScale;
            if (norm(sub(f.Q[i], f.P[i])) > 0.002F || Math.abs(f.len[i] - 1.0F) > 0.01F || Math.abs(bodyRatio - 1.0F) > 0.02F || Math.abs(f.R[i][3]) < 0.9999F) {
               sameBody = false;
            }
         }

         float extra = sameBody ? 1.0F : 1.0F + Math.max(0.0F, Math.min(0.3F, clearance));

         for (int i = 0; i < shared.size(); i++) {
            if (sameBody) {
               f.rad[i] = 1.0F;
            } else {
               if (ri[i] > 1.0E-4F && ra[i] > 1.0E-4F) {
                  f.rad[i] = clamp(ra[i] / ri[i], 0.8F, 1.4F);
               }

               f.rad[i] = f.rad[i] * extra;
            }
         }

         Map<Integer, Integer> entryOfNode = new HashMap<>();

         for (int i = 0; i < shared.size(); i++) {
            entryOfNode.put(it.vrm.humanoid.get(f.names[i]), i);
         }

         for (int n = 0; n < g.nodes.size(); n++) {
            int e = -1;
            int cur = n;

            for (int guard = 0; cur >= 0 && guard++ < 256; cur = g.nodes.get(cur).parent) {
               Integer x = entryOfNode.get(cur);
               if (x != null) {
                  e = x;
                  break;
               }
            }

            f.nodeEntry[n] = e;
         }

         for (int i = 0; i < shared.size(); i++) {
            float shift = norm(sub(f.Q[i], f.P[i]));
            f.maxShift = Math.max(f.maxShift, shift);
            if (shift > 0.002F || Math.abs(f.len[i] - 1.0F) > 0.01F || Math.abs(f.rad[i] - 1.0F) > 0.02F || Math.abs(f.R[i][3]) < 0.9999F) {
               f.identity = false;
            }
         }

         return f;
      } else {
         return null;
      }
   }

   private static float[] girth(
      GltfModel g, float[] M, ArmorFit f, Map<String, Integer> humanoid, Map<String, Integer> index, boolean item, boolean withClothes
   ) {
      int n = f.names.length;
      double[] sum = new double[n];
      double[] sumO = new double[n];
      int[] cnt = new int[n];
      int[] cntO = new int[n];
      Map<Integer, Integer> entryOfNode = new HashMap<>();

      for (Entry<String, Integer> e : humanoid.entrySet()) {
         Integer i = index.get(e.getKey());
         if (i != null) {
            entryOfNode.put(e.getValue(), i);
         }
      }

      float[] v = new float[3];
      float[] o = new float[3];

      for (GltfModel.Node node : g.nodes) {
         if (node.mesh >= 0 && node.mesh < g.meshes.size() && node.skin >= 0 && node.skin < g.skins.size()) {
            int[] joints = g.skins.get(node.skin).joints;
            String meshName = g.meshes.get(node.mesh).name;

            for (GltfModel.Primitive p : g.meshes.get(node.mesh).primitives) {
               String mat = p.material >= 0 && p.material < g.materials.size() ? g.materials.get(p.material).name.toLowerCase(Locale.ROOT) : "";
               boolean skin = mat.contains("skin");
               boolean outer = withClothes && !item && !skin && isOuterLayer(meshName, node.name, mat);
               if ((skin || outer) && p.joints != null && p.weights != null) {
                  for (int k = 0; k < p.vertexCount; k++) {
                     int best = 0;

                     for (int j = 1; j < 4; j++) {
                        if (p.weights[k * 4 + j] > p.weights[k * 4 + best]) {
                           best = j;
                        }
                     }

                     if (!(p.weights[k * 4 + best] < 0.6F)) {
                        int jn = p.joints[k * 4 + best];
                        if (jn >= 0 && jn < joints.length) {
                           Integer e = entryOfNode.get(joints[jn]);
                           if (e != null) {
                              v[0] = p.positions[k * 3];
                              v[1] = p.positions[k * 3 + 1];
                              v[2] = p.positions[k * 3 + 2];
                              VMath.transformPoint(M, v, o);
                              float[] base = item ? f.P[e] : f.Q[e];
                              float[] d = sub(o, base);
                              float[] ax = f.axis[e];
                              if (ax != null) {
                                 float[] a = item ? ax : VMath.qrotate(f.R[e], ax, new float[3]);
                                 float along = d[0] * a[0] + d[1] * a[1] + d[2] * a[2];
                                 d[0] -= along * a[0];
                                 d[1] -= along * a[1];
                                 d[2] -= along * a[2];
                              }

                              if (skin) {
                                 sum[e] += norm(d);
                                 cnt[e]++;
                              } else {
                                 sumO[e] += norm(d);
                                 cntO[e]++;
                              }
                           }
                        }
                     }
                  }
               }
            }
         }
      }

      float[] out = new float[n];

      for (int i = 0; i < n; i++) {
         float body = cnt[i] >= 6 ? (float)(sum[i] / cnt[i]) : 0.0F;
         float clothes = cntO[i] >= 6 && cntO[i] >= cnt[i] * 0.15F ? (float)(sumO[i] / cntO[i]) : 0.0F;
         out[i] = Math.max(body, clothes);
      }

      return out;
   }

   static boolean isOuterLayer(String meshName, String nodeName, String mat) {
      if (ArmorModel.isHair(meshName, nodeName, mat)) {
         return false;
      }

      for (String w : new String[]{"face", "eye", "brow", "lash", "mouth", "teeth", "tongue", "iris", "highlight", "_fa", "eyewhite"}) {
         if (mat.contains(w)) {
            return false;
         }
      }

      String mn = meshName == null ? "" : meshName.toLowerCase(Locale.ROOT);
      return !mn.contains("face") && !mn.contains("eye");
   }

   public void mapPoint(int e, float[] p, float[] out) {
      if (e < 0) {
         out[0] = p[0];
         out[1] = p[1];
         out[2] = p[2];
      } else {
         float[] d = sub(p, this.P[e]);
         float[] ax = this.axis[e];
         float[] s = new float[3];
         if (ax != null) {
            float along = d[0] * ax[0] + d[1] * ax[1] + d[2] * ax[2];

            for (int i = 0; i < 3; i++) {
               s[i] = ax[i] * along * this.len[e] + (d[i] - ax[i] * along) * this.rad[e];
            }
         } else {
            for (int i = 0; i < 3; i++) {
               s[i] = d[i] * this.rad[e];
            }
         }

         float[] r = VMath.qrotate(this.R[e], s, new float[3]);
         out[0] = this.Q[e][0] + r[0];
         out[1] = this.Q[e][1] + r[1];
         out[2] = this.Q[e][2] + r[2];
      }
   }

   public void mapNormal(int e, float[] n, float[] out) {
      if (e < 0) {
         out[0] = n[0];
         out[1] = n[1];
         out[2] = n[2];
      } else {
         float[] ax = this.axis[e];
         float[] s = new float[3];
         if (ax != null) {
            float along = n[0] * ax[0] + n[1] * ax[1] + n[2] * ax[2];

            for (int i = 0; i < 3; i++) {
               s[i] = ax[i] * along / this.len[e] + (n[i] - ax[i] * along) / this.rad[e];
            }
         } else {
            for (int i = 0; i < 3; i++) {
               s[i] = n[i];
            }
         }

         VMath.qrotate(this.R[e], s, out);
      }
   }

   private void mapDelta(int e, float[] d, float[] out) {
      if (e < 0) {
         out[0] = d[0];
         out[1] = d[1];
         out[2] = d[2];
      } else {
         float[] ax = this.axis[e];
         float[] s = new float[3];
         if (ax != null) {
            float along = d[0] * ax[0] + d[1] * ax[1] + d[2] * ax[2];

            for (int i = 0; i < 3; i++) {
               s[i] = ax[i] * along * this.len[e] + (d[i] - ax[i] * along) * this.rad[e];
            }
         } else {
            for (int i = 0; i < 3; i++) {
               s[i] = d[i] * this.rad[e];
            }
         }

         VMath.qrotate(this.R[e], s, out);
      }
   }

   public float[] mapFrame(int e, float[] world) {
      if (e < 0) {
         return world;
      }

      float[] t = new float[3];
      float[] r = new float[4];
      float[] sc = new float[3];
      VMath.decompose(world, t, r, sc);
      float[] t2 = new float[3];
      this.mapPoint(e, t, t2);
      float[] r2 = VMath.qmul(this.R[e], r, new float[4]);
      return VMath.trs(t2, r2, sc, new float[16]);
   }

   public GltfModel.Primitive apply(GltfModel.Primitive p, int[] jointNodes, int rigidNode) {
      if (this.identity) {
         return p;
      }

      GltfModel.Primitive c = new GltfModel.Primitive();
      c.vertexCount = p.vertexCount;
      c.uvs = p.uvs;
      c.joints = p.joints;
      c.weights = p.weights;
      c.indices = p.indices;
      c.material = p.material;
      c.positions = new float[p.positions.length];
      c.normals = new float[p.normals.length];
      int[] dominant = new int[p.vertexCount];
      float[] v = new float[3];
      float[] nrm = new float[3];
      float[] o = new float[3];
      float[] acc = new float[3];
      float[] accN = new float[3];

      for (int k = 0; k < p.vertexCount; k++) {
         v[0] = p.positions[k * 3];
         v[1] = p.positions[k * 3 + 1];
         v[2] = p.positions[k * 3 + 2];
         nrm[0] = p.normals[k * 3];
         nrm[1] = p.normals[k * 3 + 1];
         nrm[2] = p.normals[k * 3 + 2];
         acc[0] = acc[1] = acc[2] = 0.0F;
         accN[0] = accN[1] = accN[2] = 0.0F;
         if (jointNodes != null && p.joints != null && p.weights != null) {
            float wsum = 0.0F;
            float bestW = -1.0F;
            int bestE = -1;

            for (int j = 0; j < 4; j++) {
               float w = p.weights[k * 4 + j];
               if (!(w <= 0.0F)) {
                  int jn = p.joints[k * 4 + j];
                  int node = jn >= 0 && jn < jointNodes.length ? jointNodes[jn] : -1;
                  int e = node >= 0 && node < this.nodeEntry.length ? this.nodeEntry[node] : -1;
                  this.mapPoint(e, v, o);
                  acc[0] += w * o[0];
                  acc[1] += w * o[1];
                  acc[2] += w * o[2];
                  this.mapNormal(e, nrm, o);
                  accN[0] += w * o[0];
                  accN[1] += w * o[1];
                  accN[2] += w * o[2];
                  wsum += w;
                  if (w > bestW) {
                     bestW = w;
                     bestE = e;
                  }
               }
            }

            if (wsum > 1.0E-6F) {
               acc[0] /= wsum;
               acc[1] /= wsum;
               acc[2] /= wsum;
            } else {
               acc[0] = v[0];
               acc[1] = v[1];
               acc[2] = v[2];
               accN[0] = nrm[0];
               accN[1] = nrm[1];
               accN[2] = nrm[2];
            }

            dominant[k] = bestE;
         } else {
            int e = rigidNode >= 0 && rigidNode < this.nodeEntry.length ? this.nodeEntry[rigidNode] : -1;
            this.mapPoint(e, v, acc);
            this.mapNormal(e, nrm, accN);
            dominant[k] = e;
         }

         VMath.normalize(accN);
         System.arraycopy(acc, 0, c.positions, k * 3, 3);
         System.arraycopy(accN, 0, c.normals, k * 3, 3);
      }

      for (float[] d : p.targetPositions) {
         if (d == null) {
            c.targetPositions.add(null);
         } else {
            float[] nd = new float[d.length];

            for (int i = 0; i + 2 < d.length; i += 3) {
               v[0] = d[i];
               v[1] = d[i + 1];
               v[2] = d[i + 2];
               this.mapDelta(dominant[i / 3], v, o);
               nd[i] = o[0];
               nd[i + 1] = o[1];
               nd[i + 2] = o[2];
            }

            c.targetPositions.add(nd);
         }
      }

      c.targetNormals.addAll(p.targetNormals);
      return c;
   }

   public String describe() {
      if (this.identity) {
         return "fit: same proportions";
      }

      float minL = 9.0F;
      float maxL = 0.0F;
      float minR = 9.0F;
      float maxR = 0.0F;

      for (int i = 0; i < this.len.length; i++) {
         minL = Math.min(minL, this.len[i]);
         maxL = Math.max(maxL, this.len[i]);
         minR = Math.min(minR, this.rad[i]);
         maxR = Math.max(maxR, this.rad[i]);
      }

      return String.format(
         Locale.ROOT, "fitted to the avatar (bones moved up to %.0f cm, length x%.2f-%.2f, girth x%.2f-%.2f)", this.maxShift * 100.0F, minL, maxL, minR, maxR
      );
   }

   private static float det3(float[] M) {
      return M[0] * (M[5] * M[10] - M[9] * M[6]) - M[4] * (M[1] * M[10] - M[9] * M[2]) + M[8] * (M[1] * M[6] - M[5] * M[2]);
   }

   private static float[] sub(float[] a, float[] b) {
      return new float[]{a[0] - b[0], a[1] - b[1], a[2] - b[2]};
   }

   private static float[] scale(float[] a, float s) {
      return new float[]{a[0] * s, a[1] * s, a[2] * s};
   }

   private static float norm(float[] a) {
      return (float)Math.sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2]);
   }

   private static float clamp(float v, float lo, float hi) {
      return Math.max(lo, Math.min(hi, v));
   }

   static float[] rotationBetween(float[] a, float[] b) {
      float cx = a[1] * b[2] - a[2] * b[1];
      float cy = a[2] * b[0] - a[0] * b[2];
      float cz = a[0] * b[1] - a[1] * b[0];
      float w = 1.0F + a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
      float l = (float)Math.sqrt(cx * cx + cy * cy + cz * cz + w * w);
      return l < 1.0E-6F ? (float[])VMath.QUAT_IDENTITY.clone() : new float[]{cx / l, cy / l, cz / l, w / l};
   }

   static {
      CHILD.put("hips", new String[]{"spine"});
      CHILD.put("spine", new String[]{"chest"});
      CHILD.put("chest", new String[]{"upperChest", "neck"});
      CHILD.put("upperChest", new String[]{"neck"});
      CHILD.put("neck", new String[]{"head"});

      for (String s : new String[]{"left", "right"}) {
         CHILD.put(s + "Shoulder", new String[]{s + "UpperArm"});
         CHILD.put(s + "UpperArm", new String[]{s + "LowerArm"});
         CHILD.put(s + "LowerArm", new String[]{s + "Hand"});
         CHILD.put(s + "Hand", new String[]{s + "MiddleProximal", s + "MiddleIntermediate"});
         CHILD.put(s + "UpperLeg", new String[]{s + "LowerLeg"});
         CHILD.put(s + "LowerLeg", new String[]{s + "Foot"});
         CHILD.put(s + "Foot", new String[]{s + "Toes"});
      }
   }
}
