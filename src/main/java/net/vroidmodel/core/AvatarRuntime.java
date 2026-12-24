package net.vroidmodel.core;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.Map.Entry;
import net.vroidmodel.core.anim.AnimationController;
import net.vroidmodel.core.anim.AnimationLibrary;
import net.vroidmodel.core.anim.HumanoidAnimator;
import net.vroidmodel.core.anim.HumanoidPose;
import net.vroidmodel.core.anim.PoseInput;
import net.vroidmodel.core.anim.SocketSettings;
import net.vroidmodel.core.gltf.GltfModel;
import net.vroidmodel.core.item.ArmorModel;
import net.vroidmodel.core.item.ArmorSkin;
import net.vroidmodel.core.math.VMath;
import net.vroidmodel.core.physics.PhysicsBuilder;
import net.vroidmodel.core.physics.PhysicsSettings;
import net.vroidmodel.core.physics.SpringBoneSystem;
import net.vroidmodel.core.skeleton.Skeleton;
import net.vroidmodel.core.vrm.VrmData;

public final class AvatarRuntime {
   public final AvatarModel avatar;
   private final PhysicsSettings physicsSettings;
   private final HumanoidAnimator animator;
   private Skeleton skel;
   private SpringBoneSystem springs;
   private final List<DrawBatch> batches = new ArrayList<>();
   private List<ArmorModel> equipped = new ArrayList<>();
   private final Map<String, Integer> humanoid;
   private float hipHeight = 0.9F;
   private double blinkClock;
   private double nextBlink = 2.5;
   private float blinkWeight;
   private List<float[]> blinkBinds = List.of();
   public boolean autoBlink = true;
   private float[] root = VMath.identity();
   private final float[] world = new float[16];
   private boolean fitArmor = true;
   private float fitClearance = 0.03F;
   private int rebuilds;
   private final Map<ArmorModel, AvatarRuntime.ItemBind> lastBinds = new LinkedHashMap<>();
   private AnimationController controller;
   private final Map<String, Float> exprWeights = new HashMap<>();
   private String currentExpression = "neutral";
   private Map<String, List<String>> expressionNames = defaultExpressionNames();
   private String pickedExpression = "neutral";
   private boolean physicsActive = true;
   public static volatile int PARALLEL_SKIN_VERTICES = 12000;
   private boolean headHidden;
   private static final float[] IDENTITY = VMath.identity();

   public AvatarRuntime(AvatarModel avatar, PhysicsSettings physics) {
      this.avatar = avatar;
      this.physicsSettings = physics;
      this.humanoid = new HashMap<>(avatar.vrm.humanoid);
      this.animator = new HumanoidAnimator(this.humanoid, avatar.vrm.facesNegativeZ());
      this.blinkBinds = avatar.vrm.blinkBinds;
      this.rebuild(List.of());
   }

   public List<DrawBatch> batches() {
      return this.batches;
   }

   public boolean setStyle(boolean fit) {
      return this.setStyle(fit, this.fitClearance);
   }

   public boolean setStyle(boolean fit, float clearance) {
      if (fit == this.fitArmor && Math.abs(clearance - this.fitClearance) < 1.0E-6F) {
         return false;
      }

      this.fitArmor = fit;
      this.fitClearance = clearance;
      this.rebuild(this.equipped);
      return true;
   }

   public Skeleton skeleton() {
      return this.skel;
   }

   public SpringBoneSystem springs() {
      return this.springs;
   }

   public List<ArmorModel> equipped() {
      return this.equipped;
   }

   public void setEquipment(List<ArmorModel> items) {
      if (items.size() == this.equipped.size()) {
         boolean same = true;

         for (int i = 0; i < items.size(); i++) {
            if (items.get(i) != this.equipped.get(i)) {
               same = false;
               break;
            }
         }

         if (same) {
            return;
         }
      }

      this.rebuild(items);
   }

   public int rebuilds() {
      return this.rebuilds;
   }

   private void rebuild(List<ArmorModel> items) {
      this.rebuilds++;
      this.equipped = new ArrayList<>(items);
      this.skel = this.avatar.skeletonTemplate.copy();
      this.batches.clear();
      List<PhysicsBuilder.Source> sources = new ArrayList<>();
      int[] avatarMap = new int[this.avatar.gltf.nodes.size()];
      int i = 0;

      while (i < avatarMap.length) {
         avatarMap[i] = i++;
      }

      PhysicsBuilder.Source av = new PhysicsBuilder.Source();
      av.vrm = this.avatar.vrm;
      av.nodeToBone = avatarMap;

      for (int ix = 0; ix < avatarMap.length; ix++) {
         av.autoCandidates.add(ix);
      }

      av.autoCandidates.retainAll(skinJoints(this.avatar.gltf, avatarMap));
      sources.add(av);
      this.lastBinds.clear();
      List<AvatarRuntime.ItemBind> itemBinds = new ArrayList<>();

      for (ArmorModel it : items) {
         itemBinds.add(this.bindItemSkeleton(it));
      }

      this.skel.finish();
      this.addBatches(this.avatar, this.avatar.gltf, avatarMap, false, null, null);

      for (int ix = 0; ix < items.size(); ix++) {
         ArmorModel it = items.get(ix);
         AvatarRuntime.ItemBind bind = itemBinds.get(ix);
         int[] map = bind.map;
         this.addBatches(it, it.gltf, map, true, it, bind);
         this.lastBinds.put(it, bind);
         PhysicsBuilder.Source src = new PhysicsBuilder.Source();
         src.vrm = it.vrm;
         src.nodeToBone = map;
         src.extraSprings.addAll(it.springs);
         src.autoPhysics = it.autoPhysics;
         src.rigid.addAll(bind.rigid);

         for (int b : skinJoints(it.gltf, map)) {
            if (b >= 0 && this.skel.bones.get(b).extra && !bind.rigid.contains(b)) {
               src.autoCandidates.add(b);
            }
         }

         sources.add(src);
      }

      boolean hideHair = false;

      for (ArmorModel it : items) {
         hideHair |= it.hideAvatarHair;
      }

      for (DrawBatch b : this.batches) {
         if (!b.fromItem) {
            if (hideHair && ArmorModel.isHair(b.meshName, b.nodeName, b.materialName)) {
               b.hidden = true;
            } else {
               for (ArmorModel it : items) {
                  if (it.hides(b.meshName, b.materialName) || it.hides(b.nodeName, b.materialName)) {
                     b.hidden = true;
                     break;
                  }
               }
            }
         }
      }

      for (int ix = 0; ix < items.size(); ix++) {
         if (itemBinds.get(ix).fit != null) {
            TorsoFit.apply(this.batches, items.get(ix), this.skel, this.humanoid, this.avatar.height);
         }
      }

      Integer hips = this.humanoid.get("hips");
      this.hipHeight = hips != null ? Math.max(0.2F, this.skel.bones.get(hips).restModel[13]) : this.avatar.height * 0.53F;
      this.springs = PhysicsBuilder.build(this.skel, this.physicsSettings, this.humanoid, sources);
   }

   private static Set<Integer> skinJoints(GltfModel g, int[] map) {
      Set<Integer> out = new HashSet<>();

      for (GltfModel.Skin s : g.skins) {
         for (int j : s.joints) {
            if (j >= 0 && j < map.length && map[j] >= 0) {
               out.add(map[j]);
            }
         }
      }

      return out;
   }

   public List<String> bindReports() {
      List<String> out = new ArrayList<>();

      for (Entry<ArmorModel, AvatarRuntime.ItemBind> e : this.lastBinds.entrySet()) {
         out.add(e.getValue().report(e.getKey()));
      }

      return out;
   }

   private static String norm(String name) {
      String n = name.toLowerCase(Locale.ROOT);
      int bar = Math.max(n.lastIndexOf(124), n.lastIndexOf(58));
      if (bar >= 0) {
         n = n.substring(bar + 1);
      }

      n = n.replaceAll("\\.\\d{3}$", "");
      return n.replaceAll("[^a-z0-9]", "");
   }

   private int matchAvatarBone(ArmorModel it, GltfModel.Node node, int n, Map<Integer, String> itemHuman, Map<String, Integer> avatarNorm) {
      int match = -1;
      String mapped = it.boneMap.get(node.name);
      if (mapped != null) {
         match = this.resolveBone(mapped);
      }

      if (match < 0) {
         match = this.skel.find(node.name);
      }

      if (match < 0 && itemHuman.containsKey(n)) {
         match = this.resolveBone(itemHuman.get(n));
      }

      if (match < 0 && this.humanoid.containsKey(node.name)) {
         match = this.humanoid.get(node.name);
      }

      if (match < 0) {
         match = this.skel.findIgnoreCase(node.name);
      }

      if (match < 0) {
         Integer m = avatarNorm.get(norm(node.name));
         if (m != null) {
            match = m;
         }
      }

      if (match >= 0 && this.skel.bones.get(match).extra) {
         match = -1;
      }

      return match;
   }

   private static float[][] worldMatrices(GltfModel g) {
      float[][] w = new float[g.nodes.size()][];

      for (int i = 0; i < w.length; i++) {
         worldOf(g, i, w);
      }

      return w;
   }

   private static float[] worldOf(GltfModel g, int i, float[][] w) {
      if (w[i] != null) {
         return w[i];
      }

      GltfModel.Node n = g.nodes.get(i);
      float[] local = VMath.trs(n.t, n.r, n.s, new float[16]);
      w[i] = new float[16];
      w[i] = n.parent >= 0 ? VMath.mul(worldOf(g, n.parent, w), local, new float[16]) : local;
      return w[i];
   }

   private AvatarRuntime.ItemBind bindItemSkeleton(ArmorModel it) {
      GltfModel g = it.gltf;
      AvatarRuntime.ItemBind bind = new AvatarRuntime.ItemBind();
      int[] map = new int[g.nodes.size()];
      Arrays.fill(map, -1);
      bind.map = map;
      bind.itemWorld = worldMatrices(g);
      Map<Integer, String> itemHuman = new HashMap<>();
      if (it.vrm != null) {
         for (Entry<String, Integer> e : it.vrm.humanoid.entrySet()) {
            itemHuman.put(e.getValue(), e.getKey());
         }
      }

      Map<String, Integer> avatarNorm = new HashMap<>();

      for (int i = 0; i < this.skel.bones.size(); i++) {
         if (!this.skel.bones.get(i).extra) {
            avatarNorm.putIfAbsent(norm(this.skel.bones.get(i).name), i);
         }
      }

      List<Integer> order = new ArrayList<>();
      boolean[] seen = new boolean[g.nodes.size()];

      for (int r : g.sceneRoots) {
         dfs(g, r, order, seen);
      }

      for (int i = 0; i < g.nodes.size(); i++) {
         if (!seen[i]) {
            dfs(g, i, order, seen);
         }
      }

      if (it.attachment == ArmorModel.Attachment.BONE) {
         int target = this.resolveBone(it.bone);
         float[] q = VMath.qeulerDeg(it.rotationDeg[0], it.rotationDeg[1], it.rotationDeg[2]);
         int anchor = this.skel.add("vroiditem:" + it.id + ":anchor", target, it.offset, q, it.scale);

         for (int n : order) {
            GltfModel.Node node = g.nodes.get(n);
            int parent = node.parent >= 0 ? map[node.parent] : anchor;
            map[n] = this.skel.add("vroiditem:" + it.id + ":" + node.name, parent, node.t, node.r, node.s);
            bind.created++;
         }

         return bind;
      } else {
         boolean[] hairNode = new boolean[g.nodes.size()];

         for (int n : order) {
            GltfModel.Node node = g.nodes.get(n);
            hairNode[n] = !itemHuman.containsKey(n) && !it.boneMap.containsKey(node.name) && SpringBoneSystem.classify(node.name).equals("hair");
            map[n] = hairNode[n] ? -1 : this.matchAvatarBone(it, node, n, itemHuman, avatarNorm);
         }

         bind.retarget = it.bindPose == ArmorModel.BindPose.AUTO;
         if (bind.retarget) {
            this.computeAlignment(it, bind);
         }

         if (!it.hideAvatarHair) {
            float tol = 0.02F * Math.max(0.5F, this.avatar.height / 1.6F);

            for (int n : order) {
               if (hairNode[n]) {
                  int m = this.matchAvatarBone(it, g.nodes.get(n), n, itemHuman, avatarNorm);
                  if (m >= 0) {
                     GltfModel.Node node = g.nodes.get(n);
                     if (node.parent < 0 || !hairNode[node.parent] || map[node.parent] >= 0) {
                        float[] at = VMath.translation(VMath.mul(bind.align, bind.itemWorld[n], new float[16]), new float[3]);
                        float[] want = VMath.translation(this.skel.bones.get(m).restModel, new float[3]);
                        float dx = at[0] - want[0];
                        float dy = at[1] - want[1];
                        float dz = at[2] - want[2];
                        if (dx * dx + dy * dy + dz * dz <= tol * tol) {
                           map[n] = m;
                        }
                     }
                  }
               }
            }
         }

         for (int m : map) {
            if (m >= 0) {
               bind.matched++;
            }
         }

         if (bind.retarget && this.fitArmor && it.fitToAvatar) {
            float[][] aligned = new float[g.nodes.size()][];

            for (int n = 0; n < aligned.length; n++) {
               aligned[n] = VMath.mul(bind.align, bind.itemWorld[n], new float[16]);
            }

            bind.fit = ArmorFit.compute(it, this.avatar, this.skel, this.humanoid, aligned, map, bind.align, this.fitClearance);
            if (bind.fit != null && bind.fit.identity) {
               bind.fit = null;
            }
         }

         Map<Integer, float[]> worldOfBone = new HashMap<>();

         for (int n : order) {
            if (map[n] < 0) {
               GltfModel.Node node = g.nodes.get(n);
               int parent = node.parent >= 0 ? map[node.parent] : -1;
               if (bind.retarget) {
                  float[] desired = VMath.mul(bind.align, bind.itemWorld[n], new float[16]);
                  if (bind.fit != null) {
                     desired = bind.fit.mapFrame(bind.fit.nodeEntry[n], desired);
                  }

                  float[] parentWorld = parent < 0
                     ? VMath.identity()
                     : (worldOfBone.containsKey(parent) ? worldOfBone.get(parent) : this.skel.bones.get(parent).restModel);
                  float[] inv = new float[16];
                  if (!VMath.invert(parentWorld, inv)) {
                     VMath.setIdentity(inv);
                  }

                  float[] local = VMath.mul(inv, desired, new float[16]);
                  float[] t = new float[3];
                  float[] r = new float[4];
                  float[] sc = new float[3];
                  VMath.decompose(local, t, r, sc);
                  map[n] = this.skel.add("vroiditem:" + it.id + ":" + node.name, parent, t, r, sc);
                  worldOfBone.put(map[n], desired);
               } else {
                  map[n] = this.skel.add("vroiditem:" + it.id + ":" + node.name, parent, node.t, node.r, node.s);
               }

               bind.created++;
               if (it.hideAvatarHair && hairNode[n]) {
                  bind.rigid.add(map[n]);
               }
            }
         }

         return bind;
      }
   }

   private void computeAlignment(ArmorModel it, AvatarRuntime.ItemBind bind) {
      GltfModel g = it.gltf;
      List<float[]> P = new ArrayList<>();
      List<float[]> Q = new ArrayList<>();
      Set<Integer> used = new HashSet<>();

      for (GltfModel.Skin s : g.skins) {
         for (int k = 0; k < s.joints.length; k++) {
            int node = s.joints[k];
            if (node >= 0 && node < bind.map.length && bind.map[node] >= 0 && used.add(node)) {
               float[] ibm = new float[16];
               System.arraycopy(s.inverseBindMatrices, k * 16, ibm, 0, 16);
               float[] bindWorld = new float[16];
               if (VMath.invert(ibm, bindWorld)) {
                  P.add(VMath.translation(bindWorld, new float[3]));
                  Q.add(VMath.translation(this.skel.bones.get(bind.map[node]).restModel, new float[3]));
               }
            }
         }
      }

      for (int n = 0; n < g.nodes.size(); n++) {
         if (bind.map[n] >= 0 && !used.contains(n)) {
            P.add(VMath.translation(bind.itemWorld[n], new float[3]));
            Q.add(VMath.translation(this.skel.bones.get(bind.map[n]).restModel, new float[3]));
         }
      }

      float tol = 0.03F * Math.max(0.5F, this.avatar.height / 1.6F);
      if (P.isEmpty()) {
         bind.alignNote = "no shared bones";
      } else {
         float e0 = rms(P, Q, VMath.identity());
         bind.alignError = e0;
         if (e0 < tol) {
            bind.alignNote = "already aligned";
         } else {
            float[] best = null;
            float bestErr = Float.MAX_VALUE;
            String bestNote = "";
            float spread = 0.0F;
            float[] pc = centroid(P);

            for (float[] p : P) {
               spread = Math.max(spread, VMath.dist(p, pc));
            }

            for (int flip = 0; flip < 2; flip++) {
               float[] R = flip == 1 ? VMath.qrotY((float) Math.PI) : VMath.QUAT_IDENTITY;
               float s = 1.0F;
               float[] qc = centroid(Q);
               if (P.size() >= 3 && spread > 0.05F) {
                  double num = 0.0;
                  double den = 0.0;
                  float[] tmp = new float[3];

                  for (int i = 0; i < P.size(); i++) {
                     float[] dp = new float[]{P.get(i)[0] - pc[0], P.get(i)[1] - pc[1], P.get(i)[2] - pc[2]};
                     VMath.qrotate(R, dp, tmp);
                     float[] dq = new float[]{Q.get(i)[0] - qc[0], Q.get(i)[1] - qc[1], Q.get(i)[2] - qc[2]};
                     num += tmp[0] * dq[0] + tmp[1] * dq[1] + tmp[2] * dq[2];
                     den += dp[0] * dp[0] + dp[1] * dp[1] + dp[2] * dp[2];
                  }

                  if (den > 1.0E-9 && num > 0.0) {
                     s = (float)Math.max(0.001, Math.min(1000.0, num / den));
                  }
               } else if (flip == 1) {
                  continue;
               }

               float[] rp = VMath.qrotate(R, pc, new float[3]);
               float[] t = new float[]{qc[0] - s * rp[0], qc[1] - s * rp[1], qc[2] - s * rp[2]};
               float[] A = VMath.trs(t, R, new float[]{s, s, s}, new float[16]);
               float e = rms(P, Q, A);
               if (e < bestErr) {
                  bestErr = e;
                  best = A;
                  bestNote = (flip == 1 ? "turned 180, " : "") + String.format("scale %.3g", s);
               }
            }

            if ((P.size() < 3 || spread <= 0.05F)
               && it.vrm != null
               && it.vrm.version != VrmData.Version.NONE
               && this.avatar.vrm.version != VrmData.Version.NONE
               && it.vrm.facesNegativeZ() != this.avatar.vrm.facesNegativeZ()) {
               float[] R = VMath.qrotY((float) Math.PI);
               float[] qc = centroid(Q);
               float[] rp = VMath.qrotate(R, pc, new float[3]);
               float[] A = VMath.trs(new float[]{qc[0] - rp[0], qc[1] - rp[1], qc[2] - rp[2]}, R, new float[]{1.0F, 1.0F, 1.0F}, new float[16]);
               float e = rms(P, Q, A);
               if (e < bestErr) {
                  bestErr = e;
                  best = A;
                  bestNote = "turned 180 (VRM facing)";
               }
            }

            if (best != null && bestErr < e0) {
               bind.align = best;
               bind.alignError = bestErr;
               bind.alignNote = bestNote;
            }
         }
      }
   }

   private static float[] centroid(List<float[]> pts) {
      float[] c = new float[3];

      for (float[] p : pts) {
         c[0] += p[0];
         c[1] += p[1];
         c[2] += p[2];
      }

      c[0] /= pts.size();
      c[1] /= pts.size();
      c[2] /= pts.size();
      return c;
   }

   private static float rms(List<float[]> P, List<float[]> Q, float[] A) {
      double sum = 0.0;
      float[] t = new float[3];

      for (int i = 0; i < P.size(); i++) {
         VMath.transformPoint(A, P.get(i), t);
         float d = VMath.dist(t, Q.get(i));
         sum += d * d;
      }

      return (float)Math.sqrt(sum / P.size());
   }

   private static void dfs(GltfModel g, int n, List<Integer> out, boolean[] seen) {
      if (n >= 0 && n < seen.length && !seen[n]) {
         seen[n] = true;
         out.add(n);

         for (int c : g.nodes.get(n).children) {
            dfs(g, c, out, seen);
         }
      }
   }

   public int resolveBone(String name) {
      Integer h = this.humanoid.get(name);
      if (h != null) {
         return h;
      }

      for (Entry<String, Integer> e : this.humanoid.entrySet()) {
         if (e.getKey().equalsIgnoreCase(name)) {
            return e.getValue();
         }
      }

      int i = this.skel.find(name);
      return i >= 0 ? i : this.skel.findIgnoreCase(name);
   }

   private float[] restInverse(int bone) {
      float[] inv = new float[16];
      return bone >= 0 && VMath.invert(this.skel.bones.get(bone).restModel, inv) ? inv : VMath.identity();
   }

   private static GltfModel.Primitive transformed(GltfModel.Primitive p, float[] M) {
      GltfModel.Primitive c = new GltfModel.Primitive();
      c.vertexCount = p.vertexCount;
      c.uvs = p.uvs;
      c.joints = p.joints;
      c.weights = p.weights;
      c.indices = p.indices;
      c.material = p.material;
      c.positions = new float[p.positions.length];
      c.normals = new float[p.normals.length];
      float[] v = new float[3];
      float[] o = new float[3];

      for (int i = 0; i < c.vertexCount; i++) {
         v[0] = p.positions[i * 3];
         v[1] = p.positions[i * 3 + 1];
         v[2] = p.positions[i * 3 + 2];
         VMath.transformPoint(M, v, o);
         c.positions[i * 3] = o[0];
         c.positions[i * 3 + 1] = o[1];
         c.positions[i * 3 + 2] = o[2];
         v[0] = p.normals[i * 3];
         v[1] = p.normals[i * 3 + 1];
         v[2] = p.normals[i * 3 + 2];
         VMath.transformDir(M, v, o);
         VMath.normalize(o);
         c.normals[i * 3] = o[0];
         c.normals[i * 3 + 1] = o[1];
         c.normals[i * 3 + 2] = o[2];
      }

      float sc = (float)Math.cbrt(Math.abs(M[0] * (M[5] * M[10] - M[9] * M[6]) - M[4] * (M[1] * M[10] - M[9] * M[2]) + M[8] * (M[1] * M[6] - M[5] * M[2])));

      for (int t = 0; t < p.targetPositions.size(); t++) {
         float[] d = p.targetPositions.get(t);
         if (d == null) {
            c.targetPositions.add(null);
         } else {
            float[] nd = new float[d.length];

            for (int i = 0; i < d.length; i += 3) {
               v[0] = d[i];
               v[1] = d[i + 1];
               v[2] = d[i + 2];
               VMath.transformDir(M, v, o);
               nd[i] = o[0];
               nd[i + 1] = o[1];
               nd[i + 2] = o[2];
            }

            c.targetPositions.add(nd);
         }
      }

      c.targetNormals.addAll(p.targetNormals);
      if (sc < 1.0E-6F) {
         c.positions = (float[])p.positions.clone();
      }

      return c;
   }

   private void addBatches(TexturedModel owner, GltfModel g, int[] nodeToBone, boolean fromItem, ArmorModel item, AvatarRuntime.ItemBind bind) {
      int before = this.batches.size();
      this.addBatches(owner, g, nodeToBone, fromItem, item, bind, item != null && item.stripVroidBody);
      if (item != null && item.stripVroidBody && this.batches.size() == before) {
         if (bind != null) {
            bind.vertices = 0;
            bind.hairDropped = 0;
         }

         this.addBatches(owner, g, nodeToBone, fromItem, item, bind, false);
      }
   }

   private void addBatches(TexturedModel owner, GltfModel g, int[] nodeToBone, boolean fromItem, ArmorModel item, AvatarRuntime.ItemBind bind, boolean strip) {
      for (int n = 0; n < g.nodes.size(); n++) {
         GltfModel.Node node = g.nodes.get(n);
         if (node.mesh >= 0 && node.mesh < g.meshes.size()) {
            GltfModel.Mesh mesh = g.meshes.get(node.mesh);
            float[] pre = null;
            boolean retarget = bind != null && bind.retarget;
            int[] joints;
            float[] ibm;
            if (node.skin >= 0 && node.skin < g.skins.size()) {
               GltfModel.Skin s = g.skins.get(node.skin);
               joints = new int[s.joints.length];
               ibm = (float[])s.inverseBindMatrices.clone();

               for (int j = 0; j < joints.length; j++) {
                  int src = s.joints[j];
                  joints[j] = src >= 0 && src < nodeToBone.length ? nodeToBone[src] : -1;
                  if (retarget) {
                     System.arraycopy(this.restInverse(joints[j]), 0, ibm, j * 16, 16);
                  }
               }

               if (retarget) {
                  pre = bind.align;
               }
            } else {
               joints = new int[]{nodeToBone[n]};
               if (retarget) {
                  ibm = this.restInverse(joints[0]);
                  pre = VMath.mul(bind.align, bind.itemWorld[n], new float[16]);
               } else {
                  ibm = VMath.identity();
               }
            }

            float[] weights = node.morphWeights != null ? (float[])node.morphWeights.clone() : (float[])mesh.defaultWeights.clone();

            for (GltfModel.Primitive p0 : mesh.primitives) {
               GltfModel.Material mat = p0.material >= 0 && p0.material < g.materials.size() ? g.materials.get(p0.material) : null;
               String matName = mat != null ? mat.name : "";
               if (strip && item.stripsPart(mesh.name, matName)) {
                  if (bind != null) {
                     bind.stripped++;
                  }
               } else if (item != null && !item.keepHair && ArmorModel.isHair(mesh.name, node.name, matName)) {
                  if (bind != null) {
                     bind.hairDropped++;
                  }
               } else {
                  GltfModel.Primitive p = pre != null ? transformed(p0, pre) : p0;
                  if (bind != null && bind.fit != null && pre != null) {
                     if (node.skin >= 0 && node.skin < g.skins.size()) {
                        p = bind.fit.apply(p, g.skins.get(node.skin).joints, -1);
                     } else {
                        p = bind.fit.apply(p, null, n);
                     }
                  }

                  if (bind != null) {
                     bind.vertices = bind.vertices + p.vertexCount;
                  }

                  float[] color = mat != null ? (float[])mat.baseColorFactor.clone() : new float[]{1.0F, 1.0F, 1.0F, 1.0F};
                  if (item != null) {
                     for (int c = 0; c < 4; c++) {
                        color[c] *= item.tint[c];
                     }
                  }

                  boolean translucent = mat != null && "BLEND".equalsIgnoreCase(mat.alphaMode);
                  float[] w = new float[Math.max(weights.length, p.targetPositions.size())];
                  System.arraycopy(weights, 0, w, 0, Math.min(weights.length, w.length));
                  DrawBatch db = new DrawBatch(
                     owner, p, joints, ibm, node.mesh, mesh.name, node.name, mat != null ? mat.name : "", color, translucent, fromItem, w
                  );
                  db.doubleSided = mat == null || mat.doubleSided;
                  this.batches.add(db);
               }
            }
         }
      }
   }

   public float scaleFor(float targetHeight, float multiplier) {
      float s = targetHeight > 0.0F ? targetHeight / this.avatar.height : 1.0F;
      return s * multiplier;
   }

   public void setAnimations(AnimationLibrary lib) {
      this.controller = lib == null ? null : new AnimationController(lib);
   }

   public AnimationController controller() {
      return this.controller;
   }

   public float[] prepare(PoseInput in, float scale, double dtSeconds, boolean primary) {
      this.skel.resetPose();
      if (this.controller != null && this.controller.usable()) {
         HumanoidPose pose = this.controller.update(in, primary ? (float)dtSeconds : 0.0F, this.hipHeight * scale);
         this.animator.applyPose(this.skel, pose);
         this.skel.computeModel();
         this.root = this.animator.rootMatrix(in, scale, this.hipHeight, this.controller.placement, this.avatar.height);
      } else {
         this.animator.apply(this.skel, in);
         this.skel.computeModel();
         this.root = this.animator.rootMatrix(in, scale, this.hipHeight);
      }

      double[] origin = this.springs.rebase(in.x, in.y, in.z);
      float[] worldT = VMath.trs(new float[]{(float)(in.x - origin[0]), (float)(in.y - origin[1]), (float)(in.z - origin[2])}, VMath.QUAT_IDENTITY, new float[]{1.0F, 1.0F, 1.0F}, new float[16]);
      VMath.mul(worldT, this.root, this.world);
      float[] t = new float[3];
      float[] q = new float[4];
      float[] s = new float[3];
      VMath.decompose(this.world, t, q, s);
      this.springs.setWind(in.windX, in.windY, in.windZ);
      if (this.physicsActive) {
         this.springs.update(this.world, q, s[1], dtSeconds, primary);
      }

      this.skel.computeModel();
      if (primary) {
         this.updateFace(dtSeconds, in.expression);
      }

      return this.root;
   }

   public String currentExpression() {
      return this.currentExpression;
   }

   public boolean hasExpression(String name) {
      VrmData.Expression e = this.avatar.vrm.expressions.get(name);
      return e != null && !e.binds.isEmpty();
   }

   public static Map<String, List<String>> defaultExpressionNames() {
      Map<String, List<String>> m = new LinkedHashMap<>();
      m.put("sad", new ArrayList<>(List.of("sad")));
      m.put("closed", new ArrayList<>(List.of("blink")));
      m.put("angry", new ArrayList<>(List.of("angry")));
      m.put("smiling", new ArrayList<>(List.of("smiling")));
      m.put("neutral", new ArrayList<>(List.of("neutral")));
      m.put("scared", new ArrayList<>(List.of("surprised", "sad")));
      m.put("tired", new ArrayList<>(List.of("relaxed", "neutral")));
      return m;
   }

   public void setExpressionNames(Map<String, List<String>> names) {
      this.expressionNames = names == null ? defaultExpressionNames() : names;
   }

   public String resolveExpression(String picked) {
      String key = picked.equals("blink") ? "closed" : picked;
      List<String> cands = this.expressionNames.get(key);
      if (cands == null || cands.isEmpty()) {
         cands = List.of(picked);
      }

      for (String c : cands) {
         String n = VrmData.canonicalExpression(c);
         if (this.hasExpression(n)) {
            return n;
         }
      }

      String first = VrmData.canonicalExpression(cands.get(0));
      return first.equals("blink") ? "blink" : (this.hasExpression(first) ? first : "neutral");
   }

   public List<String> expressionNames() {
      List<String> l = new ArrayList<>();

      for (Entry<String, VrmData.Expression> e : this.avatar.vrm.expressions.entrySet()) {
         if (!e.getValue().binds.isEmpty()) {
            l.add(e.getKey());
         }
      }

      Collections.sort(l);
      return l;
   }

   public String pickedExpression() {
      return this.pickedExpression;
   }

   private void updateFace(double dt, String target) {
      if (target == null || target.isEmpty()) {
         target = "neutral";
      }

      target = VrmData.canonicalExpression(target);
      this.pickedExpression = target;
      target = this.resolveExpression(target);
      this.currentExpression = target;
      boolean closed = target.equals("blink");
      float k = (float)Math.min(1.0, dt * 6.0);

      for (String name : this.avatar.vrm.expressions.keySet()) {
         if (!name.equals("blink") || closed) {
            float cur = this.exprWeights.getOrDefault(name, 0.0F);
            float goal = name.equals(target) ? 1.0F : 0.0F;
            this.exprWeights.put(name, cur + (goal - cur) * k);
         }
      }

      float blockBlink = 0.0F;

      for (Entry<String, Float> e : this.exprWeights.entrySet()) {
         VrmData.Expression ex = this.avatar.vrm.expressions.get(e.getKey());
         if (ex != null && ex.blocksBlink) {
            blockBlink = Math.max(blockBlink, e.getValue());
         }
      }

      float autoW = 0.0F;
      if (this.autoBlink && !closed) {
         this.blinkClock += dt;
         double since = this.blinkClock - this.nextBlink;
         if (since >= 0.0) {
            double dur = 0.16;
            if (since < dur) {
               autoW = (float)Math.sin(since / dur * Math.PI);
            } else {
               this.blinkClock = 0.0;
               this.nextBlink = 2.0 + Math.random() * 4.0;
            }
         }
      }

      this.blinkWeight = autoW * (1.0F - blockBlink);
      if (!closed) {
         float cur = this.exprWeights.getOrDefault("blink", 0.0F);
         this.exprWeights.put("blink", Math.max(this.blinkWeight, cur * (1.0F - k)));
      }

      for (DrawBatch b : this.batches) {
         if (!b.fromItem) {
            System.arraycopy(b.baseMorphWeights, 0, b.morphWeights, 0, b.morphWeights.length);
         }
      }

      for (Entry<String, Float> e : this.exprWeights.entrySet()) {
         float w = e.getValue();
         if (!(w < 0.001F)) {
            VrmData.Expression ex = this.avatar.vrm.expressions.get(e.getKey());
            if (ex != null) {
               for (float[] bind : ex.binds) {
                  for (DrawBatch b : this.batches) {
                     if (!b.fromItem && (int)bind[0] == b.meshIndex) {
                        int idx = (int)bind[1];
                        if (idx >= 0 && idx < b.morphWeights.length) {
                           b.morphWeights[idx] = Math.min(1.0F, b.morphWeights[idx] + bind[2] * w);
                        }
                     }
                  }
               }
            }
         }
      }
   }

   public float expressionWeight(String name) {
      return this.exprWeights.getOrDefault(name, 0.0F);
   }

   public void setDyes(Map<ArmorModel, Integer> dyes) {
      for (DrawBatch b : this.batches) {
         if (b.fromItem && b.owner instanceof ArmorModel a) {
            Integer c = dyes.get(a);
            b.dye = a.dyeable && c != null ? c : -1;
         }
      }
   }

   public void setMetals(Map<ArmorModel, Integer> metals, float strength) {
      this.setMetals(metals, Map.of(), strength);
   }

   public void setMetals(Map<ArmorModel, Integer> metals, Map<ArmorModel, Float> strengths, float strength) {
      for (DrawBatch b : this.batches) {
         if (b.fromItem && b.owner instanceof ArmorModel a) {
            Integer var9 = metals.get(a);
            b.metal = var9 != null ? var9 : -1;
            b.wetShine = false;
            Float k = strengths.get(a);
            b.metalStrength = k != null ? k : strength;
         } else {
            b.metal = -1;
            b.wetShine = false;
         }
      }
   }

   public void setWetShine(int color, float strength) {
      if (color != -1) {
         for (DrawBatch b : this.batches) {
            if (b.metal == -1) {
               b.metal = color;
               b.wetShine = true;
               b.metalStrength = strength;
            }
         }
      }
   }

   public void setPalettes(Map<ArmorModel, String> palettes) {
      for (DrawBatch b : this.batches) {
         b.palette = b.fromItem && b.owner instanceof ArmorModel a ? palettes.get(a) : null;
      }
   }

   public void setTrims(Map<ArmorModel, Integer> trims) {
      for (DrawBatch b : this.batches) {
         Integer t = b.fromItem && b.owner instanceof ArmorModel a ? trims.get(a) : null;
         b.trim = t != null ? t : -1;
      }
   }

   public void setSkins(Map<ArmorModel, ArmorSkin> skins) {
      for (DrawBatch b : this.batches) {
         b.skin = b.fromItem && b.owner instanceof ArmorModel a ? skins.get(a) : null;
      }
   }

   public void setOpacities(Map<ArmorModel, Float> opacities) {
      for (DrawBatch b : this.batches) {
         if (!b.fromItem) {
            b.opacity = this.avatar.opacity;
         } else {
            Float o = b.owner instanceof ArmorModel a ? opacities.get(a) : null;
            b.opacity = o != null ? o : 1.0F;
         }
      }
   }

   public void setPhysicsActive(boolean on) {
      if (on && !this.physicsActive) {
         this.springs.requestReset();
      }

      this.physicsActive = on;
   }

   public void setBodyMetal(int rgb, float strength) {
      if (rgb != -1) {
         for (DrawBatch b : this.batches) {
            if (!b.fromItem) {
               b.metal = rgb;
               b.wetShine = false;
               b.metalStrength = strength;
            }
         }
      }
   }

   public void setGlows(Map<ArmorModel, Float> itemGlows, float bodyGlow) {
      for (DrawBatch b : this.batches) {
         if (!b.fromItem) {
            b.glow = bodyGlow;
         } else {
            Float g = b.owner instanceof ArmorModel a ? itemGlows.get(a) : null;
            b.glow = g != null ? g : 0.0F;
         }
      }
   }

   public void setBodyTint(int rgb) {
      for (DrawBatch b : this.batches) {
         b.bodyTint = b.fromItem ? -1 : rgb;
      }
   }

   public void skin() {
      boolean[] collapse = null;
      float[] point = null;
      if (this.headHidden) {
         collapse = this.headSubtree();
         Integer neck = this.humanoid.get("neck");
         Integer head = this.humanoid.get("head");
         int at = neck != null ? neck : (head != null ? head : -1);
         point = at >= 0 ? VMath.translation(this.skel.bones.get(at).model, new float[3]) : new float[3];
      }

      int verts = 0;

      for (DrawBatch b : this.batches) {
         if (!b.hidden) {
            verts += b.prim.vertexCount;
         }
      }

      if (verts >= PARALLEL_SKIN_VERTICES && this.batches.size() > 1) {
         boolean[] c = collapse;
         float[] pt = point;
         this.batches.parallelStream().filter(bx -> !bx.hidden).forEach(bx -> this.skin(bx, c, pt));
      } else {
         for (DrawBatch b : this.batches) {
            if (!b.hidden) {
               this.skin(b, collapse, point);
            }
         }
      }
   }

   public void setHeadHidden(boolean hidden) {
      this.headHidden = hidden;
   }

   private boolean[] headSubtree() {
      boolean[] in = new boolean[this.skel.bones.size()];
      Integer head = this.humanoid.get("head");
      if (head == null) {
         return in;
      }

      ArrayDeque<Integer> q = new ArrayDeque<>();
      q.add(head);

      while (!q.isEmpty()) {
         int b = q.poll();
         if (b >= 0 && b < in.length && !in[b]) {
            in[b] = true;
            q.addAll(this.skel.bones.get(b).children);
         }
      }

      return in;
   }

   private static void mulInto(float[] a, float[] b, int bOff, float[] out, int outOff) {
      for (int c = 0; c < 4; c++) {
         float b0 = b[bOff + c * 4];
         float b1 = b[bOff + c * 4 + 1];
         float b2 = b[bOff + c * 4 + 2];
         float b3 = b[bOff + c * 4 + 3];
         out[outOff + c * 4] = a[0] * b0 + a[4] * b1 + a[8] * b2 + a[12] * b3;
         out[outOff + c * 4 + 1] = a[1] * b0 + a[5] * b1 + a[9] * b2 + a[13] * b3;
         out[outOff + c * 4 + 2] = a[2] * b0 + a[6] * b1 + a[10] * b2 + a[14] * b3;
         out[outOff + c * 4 + 3] = a[3] * b0 + a[7] * b1 + a[11] * b2 + a[15] * b3;
      }
   }

   private static int[][] targetVerts(GltfModel.Primitive p) {
      int[][] tv = p.targetVerts;
      if (tv != null && tv.length == p.targetPositions.size()) {
         return tv;
      }

      tv = new int[p.targetPositions.size()][];

      for (int t = 0; t < tv.length; t++) {
         float[] dp = p.targetPositions.get(t);
         float[] dn = p.targetNormals.size() > t ? p.targetNormals.get(t) : null;
         int[] tmp = new int[p.vertexCount];
         int n = 0;

         for (int v = 0; v < p.vertexCount; v++) {
            int i = v * 3;
            boolean moves = dp != null && (dp[i] != 0.0F || dp[i + 1] != 0.0F || dp[i + 2] != 0.0F);
            if (!moves && dn != null) {
               moves = dn[i] != 0.0F || dn[i + 1] != 0.0F || dn[i + 2] != 0.0F;
            }

            if (moves) {
               tmp[n++] = v;
            }
         }

         tv[t] = Arrays.copyOf(tmp, n);
      }

      p.targetVerts = tv;
      return tv;
   }

   private void skin(DrawBatch b, boolean[] collapse, float[] collapsePoint) {
      b.skinStamp++;
      GltfModel.Primitive p = b.prim;
      int nj = b.jointBones.length;

      for (int j = 0; j < nj; j++) {
         int bone = b.jointBones[j];
         if (collapse != null && bone >= 0 && bone < collapse.length && collapse[bone]) {
            Arrays.fill(b.jointMats, j * 16, j * 16 + 16, 0.0F);
            b.jointMats[j * 16 + 12] = collapsePoint[0];
            b.jointMats[j * 16 + 13] = collapsePoint[1];
            b.jointMats[j * 16 + 14] = collapsePoint[2];
            b.jointMats[j * 16 + 15] = 1.0F;
         } else {
            float[] model = bone >= 0 ? this.skel.bones.get(bone).model : IDENTITY;
            mulInto(model, b.inverseBind, j * 16, b.jointMats, j * 16);
         }
      }

      float[] pos = p.positions;
      float[] nrm = p.normals;
      boolean morph = false;

      for (float w : b.morphWeights) {
         if (w != 0.0F) {
            morph = true;
            break;
         }
      }

      if (morph) {
         if (b.morphPos == null || b.morphPos.length != pos.length) {
            b.morphPos = new float[pos.length];
            b.morphNrm = new float[nrm.length];
         }

         System.arraycopy(pos, 0, b.morphPos, 0, pos.length);
         System.arraycopy(nrm, 0, b.morphNrm, 0, nrm.length);
         pos = b.morphPos;
         nrm = b.morphNrm;
         int[][] tv = targetVerts(p);

         for (int t = 0; t < b.morphWeights.length && t < p.targetPositions.size(); t++) {
            float w = b.morphWeights[t];
            if (w != 0.0F) {
               float[] dp = p.targetPositions.get(t);
               float[] dn = p.targetNormals.size() > t ? p.targetNormals.get(t) : null;

               for (int v : tv[t]) {
                  int i = v * 3;
                  if (dp != null) {
                     pos[i] += dp[i] * w;
                     pos[i + 1] = pos[i + 1] + dp[i + 1] * w;
                     pos[i + 2] = pos[i + 2] + dp[i + 2] * w;
                  }

                  if (dn != null) {
                     nrm[i] += dn[i] * w;
                     nrm[i + 1] = nrm[i + 1] + dn[i + 1] * w;
                     nrm[i + 2] = nrm[i + 2] + dn[i + 2] * w;
                  }
               }
            }
         }
      }

      float[] jm = b.jointMats;
      float[] op = b.outPos;
      float[] on = b.outNrm;
      int[] joints = p.joints;
      float[] weights = p.weights;
      int n = p.vertexCount;
      if (joints == null) {
         float m0 = jm[0];
         float m1 = jm[1];
         float m2 = jm[2];
         float m4 = jm[4];
         float m5 = jm[5];
         float m6 = jm[6];
         float m8 = jm[8];
         float m9 = jm[9];
         float m10 = jm[10];
         float m12 = jm[12];
         float m13 = jm[13];
         float m14 = jm[14];
         int i = 0;

         for (int e = n * 3; i < e; i += 3) {
            float px = pos[i];
            float py = pos[i + 1];
            float pz = pos[i + 2];
            float nx = nrm[i];
            float ny = nrm[i + 1];
            float nz = nrm[i + 2];
            op[i] = m0 * px + m4 * py + m8 * pz + m12;
            op[i + 1] = m1 * px + m5 * py + m9 * pz + m13;
            op[i + 2] = m2 * px + m6 * py + m10 * pz + m14;
            on[i] = m0 * nx + m4 * ny + m8 * nz;
            on[i + 1] = m1 * nx + m5 * ny + m9 * nz;
            on[i + 2] = m2 * nx + m6 * ny + m10 * nz;
         }
      } else {
         if (p.skinCount == null || p.skinNj != nj) {
            packInfluences(p, nj);
         }

         byte[] cnt = p.skinCount;
         int[] start = p.skinStart;
         int[] sj = p.skinJoint;
         float[] sw = p.skinWeight;

         for (int v = 0; v < n; v++) {
            int i = v * 3;
            int c = cnt[v];
            int s0 = start[v];
            float m0;
            float m1;
            float m2;
            float m4;
            float m5;
            float m6;
            float m8;
            float m9;
            float m10;
            float m12;
            float m13;
            float m14;
            if (c == 1) {
               int o = sj[s0] << 4;
               m0 = jm[o];
               m1 = jm[o + 1];
               m2 = jm[o + 2];
               m4 = jm[o + 4];
               m5 = jm[o + 5];
               m6 = jm[o + 6];
               m8 = jm[o + 8];
               m9 = jm[o + 9];
               m10 = jm[o + 10];
               m12 = jm[o + 12];
               m13 = jm[o + 13];
               m14 = jm[o + 14];
            } else {
               m14 = 0.0F;
               m13 = 0.0F;
               m12 = 0.0F;
               m10 = 0.0F;
               m9 = 0.0F;
               m8 = 0.0F;
               m6 = 0.0F;
               m5 = 0.0F;
               m4 = 0.0F;
               m2 = 0.0F;
               m1 = 0.0F;
               m0 = 0.0F;
               int k = s0;

               for (int ke = s0 + c; k < ke; k++) {
                  float w = sw[k];
                  int o = sj[k] << 4;
                  m0 += w * jm[o];
                  m1 += w * jm[o + 1];
                  m2 += w * jm[o + 2];
                  m4 += w * jm[o + 4];
                  m5 += w * jm[o + 5];
                  m6 += w * jm[o + 6];
                  m8 += w * jm[o + 8];
                  m9 += w * jm[o + 9];
                  m10 += w * jm[o + 10];
                  m12 += w * jm[o + 12];
                  m13 += w * jm[o + 13];
                  m14 += w * jm[o + 14];
               }
            }

            float px = pos[i];
            float py = pos[i + 1];
            float pz = pos[i + 2];
            float nx = nrm[i];
            float ny = nrm[i + 1];
            float nz = nrm[i + 2];
            op[i] = m0 * px + m4 * py + m8 * pz + m12;
            op[i + 1] = m1 * px + m5 * py + m9 * pz + m13;
            op[i + 2] = m2 * px + m6 * py + m10 * pz + m14;
            on[i] = m0 * nx + m4 * ny + m8 * nz;
            on[i + 1] = m1 * nx + m5 * ny + m9 * nz;
            on[i + 2] = m2 * nx + m6 * ny + m10 * nz;
         }
      }
   }

   private static synchronized void packInfluences(GltfModel.Primitive p, int nj) {
      if (p.skinCount == null || p.skinNj != nj) {
         int n = p.vertexCount;
         byte[] cnt = new byte[n];
         int[] start = new int[n];
         int[] js = new int[n * 4];
         float[] ws = new float[n * 4];
         int at = 0;

         for (int v = 0; v < n; v++) {
            start[v] = at;
            int c = 0;
            float sum = 0.0F;

            for (int k = v * 4; k < v * 4 + 4; k++) {
               float w = p.weights[k];
               int j = p.joints[k];
               if (w != 0.0F && j >= 0 && j < nj) {
                  js[at] = j;
                  ws[at] = w;
                  sum += w;
                  at++;
                  c++;
               }
            }

            // influences on joints the skin doesn't have were dropped: the rest must still add up to 1,
            // or the vertex is pulled out of the mesh towards the model's origin
            if (c == 0) {
               js[at] = 0;
               ws[at] = 1.0F;
               at++;
               c = 1;
            } else if (Math.abs(sum - 1.0F) > 1.0E-4F && sum > 1.0E-6F) {
               for (int k = at - c; k < at; k++) {
                  ws[k] /= sum;
               }
            }

            cnt[v] = (byte)c;
         }

         p.skinJoint = Arrays.copyOf(js, at);
         p.skinWeight = Arrays.copyOf(ws, at);
         p.skinStart = start;
         p.skinNj = nj;
         p.skinCount = cnt;
      }
   }

   private int socketBone(boolean right, SocketSettings.Hand h, boolean[] isSocketNode) {
      isSocketNode[0] = false;
      if (h.bone != null && !h.bone.isEmpty()) {
         int b = this.resolveBone(h.bone);
         if (b >= 0) {
            isSocketNode[0] = !this.humanoid.containsValue(b);
            return b;
         }
      }

      String side = right ? "right" : "left";

      for (String n : new String[]{side + "HandSocket", side + "_hand_socket", "Socket_" + side + "Hand", side + "Socket", "socket_" + side.charAt(0)}) {
         int b = this.skel.findIgnoreCase(n);
         if (b >= 0) {
            isSocketNode[0] = true;
            return b;
         }
      }

      return this.resolveBone(side + "Hand");
   }

   public float[] handSocket(boolean right, float[] root, float scale, SocketSettings ss) {
      return this.handSocket(right, root, scale, ss, false);
   }

   public float[] handSocket(boolean right, float[] root, float scale, SocketSettings ss, boolean fullScale) {
      SocketSettings.Hand h = right ? ss.right : ss.left;
      boolean[] node = new boolean[1];
      int bone = this.socketBone(right, h, node);
      if (bone < 0) {
         return null;
      }

      boolean negZ = this.avatar.vrm.facesNegativeZ();
      float k = PhysicsBuilder.bodyScale(this.skel, this.humanoid);
      float[] Q = new float[16];
      Q[15] = 1.0F;
      float sx = right ? -1.0F : 1.0F;
      Q[0] = 0.0F;
      Q[1] = right ? -1.0F : 1.0F;
      Q[2] = 0.0F;
      Q[4] = sx;
      Q[5] = 0.0F;
      Q[6] = 0.0F;
      Q[8] = 0.0F;
      Q[9] = 0.0F;
      Q[10] = -1.0F;
      float tilt = (float)Math.toRadians(18.0) * (right ? 1 : -1);
      Q = VMath.mul(VMath.trs(new float[3], VMath.qrotZ(tilt), new float[]{1.0F, 1.0F, 1.0F}, new float[16]), Q, new float[16]);
      if (negZ) {
         float[] flip = VMath.trs(new float[3], VMath.qrotY((float) Math.PI), new float[]{1.0F, 1.0F, 1.0F}, new float[16]);
         Q = VMath.mul(flip, Q, new float[16]);
      }

      float along = node[0] ? 0.0F : 0.045F * k * scale;
      float lat = node[0] ? 0.0F : (right ? -0.01F : 0.01F);
      float fwd = node[0] ? 0.0F : -0.035F * k * scale;
      float[] grip = VMath.trs(
         new float[]{lat + h.offset[0], along + h.offset[1], fwd + h.offset[2]}, VMath.QUAT_IDENTITY, new float[]{1.0F, 1.0F, 1.0F}, new float[16]
      );
      float[] rv = VMath.qmul(VMath.qrotX((float)Math.toRadians(-90.0)), VMath.qrotY((float) Math.PI), new float[4]);
      float[] user = VMath.qeulerDeg(h.rotation[0], h.rotation[1], h.rotation[2]);
      float itemScale = 0.9375F * ss.scale;
      if (fullScale) {
         itemScale *= scale * this.avatar.height / 1.62F;
      } else if (ss.scaleWithAvatar) {
         itemScale *= Math.max(0.5F, Math.min(1.5F, scale * this.avatar.height / 1.62F));
      }

      float[] rot = VMath.trs(new float[3], VMath.qmul(rv, user, new float[4]), new float[]{itemScale, itemScale, itemScale}, new float[16]);
      float[] m = VMath.mul(root, this.skel.bones.get(bone).model, new float[16]);
      float inv = 1.0F / Math.max(1.0E-4F, scale);
      float[] unscale = VMath.trs(new float[3], VMath.QUAT_IDENTITY, new float[]{inv, inv, inv}, new float[16]);
      float[] restInvRot = VMath.trs(
         new float[3], VMath.qconj(this.skel.bones.get(bone).restModelRot, new float[4]), new float[]{1.0F, 1.0F, 1.0F}, new float[16]
      );
      m = VMath.mul(m, unscale, new float[16]);
      m = VMath.mul(m, restInvRot, new float[16]);
      m = VMath.mul(m, Q, new float[16]);
      m = VMath.mul(m, grip, new float[16]);
      return VMath.mul(m, rot, new float[16]);
   }

   public void resetPhysics() {
      if (this.springs != null) {
         this.springs.requestReset();
      }
   }

   public float lowestPoint(float[] root) {
      float min = Float.MAX_VALUE;

      for (DrawBatch b : this.batches) {
         if (!b.hidden) {
            float[] o = b.outPos;
            int n = o.length / 3;
            int step = Math.max(1, n / 600);

            for (int i = 0; i < n; i += step) {
               float x = o[i * 3];
               float y = o[i * 3 + 1];
               float z = o[i * 3 + 2];
               float wy = root[1] * x + root[5] * y + root[9] * z + root[13];
               if (wy < min) {
                  min = wy;
               }
            }
         }
      }

      return min == Float.MAX_VALUE ? 0.0F : min;
   }

   public static final class ItemBind {
      public int[] map;
      public float[] align = VMath.identity();
      public float[][] itemWorld;
      public boolean retarget;
      public int matched;
      public int created;
      public int vertices;
      public int stripped;
      public int hairDropped;
      public final Set<Integer> rigid = new HashSet<>();
      public ArmorFit fit;
      public float alignError;
      public String alignNote = "identity";

      public String report(ArmorModel it) {
         return it.id
            + ": "
            + this.matched
            + " bones matched, "
            + this.created
            + " added, "
            + this.vertices
            + " verts"
            + (this.stripped > 0 ? ", " + this.stripped + " VRoid body parts skipped" : "")
            + (this.hairDropped > 0 ? ", " + this.hairDropped + " hair parts ignored (keepHair to show)" : "")
            + (it.hideAvatarHair ? ", hides the avatar's hair" : "")
            + (this.fit != null ? ", " + this.fit.describe() : "")
            + ", bind="
            + (
               this.retarget
                  ? "auto (" + this.alignNote + String.format(", err %.3f m)", this.alignError)
                  : it.bindPose.name().toLowerCase() + (it.attachment == ArmorModel.Attachment.BONE ? " @" + it.bone : "")
            );
      }
   }
}
