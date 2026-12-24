package net.vroidmodel.core.skeleton;

import java.util.ArrayList;
import java.util.List;
import net.vroidmodel.core.gltf.GltfModel;
import net.vroidmodel.core.math.VMath;

public final class Skeleton {
   public final List<Skeleton.Bone> bones = new ArrayList<>();
   private int[] order = new int[0];
   private final float[] tmp = new float[16];

   public static Skeleton fromGltf(GltfModel m) {
      Skeleton s = new Skeleton();

      for (GltfModel.Node n : m.nodes) {
         Skeleton.Bone b = new Skeleton.Bone();
         b.name = n.name;
         b.parent = n.parent;
         b.restT = (float[])n.t.clone();
         b.restR = VMath.qnormalize((float[])n.r.clone());
         b.restS = (float[])n.s.clone();
         s.bones.add(b);
      }

      for (int i = 0; i < s.bones.size(); i++) {
         int p = s.bones.get(i).parent;
         if (p >= 0) {
            s.bones.get(p).children.add(i);
         }
      }

      s.rebuildOrder();
      s.computeRest();
      return s;
   }

   public Skeleton copy() {
      Skeleton s = new Skeleton();

      for (Skeleton.Bone o : this.bones) {
         Skeleton.Bone b = new Skeleton.Bone();
         b.name = o.name;
         b.parent = o.parent;
         b.extra = o.extra;
         b.children.addAll(o.children);
         b.restT = (float[])o.restT.clone();
         b.restR = (float[])o.restR.clone();
         b.restS = (float[])o.restS.clone();
         s.bones.add(b);
      }

      s.rebuildOrder();
      s.computeRest();
      return s;
   }

   public int add(String name, int parent, float[] t, float[] r, float[] s) {
      Skeleton.Bone b = new Skeleton.Bone();
      b.name = name;
      b.parent = parent;
      b.extra = true;
      b.restT = (float[])t.clone();
      b.restR = VMath.qnormalize((float[])r.clone());
      b.restS = (float[])s.clone();
      this.bones.add(b);
      int idx = this.bones.size() - 1;
      if (parent >= 0) {
         this.bones.get(parent).children.add(idx);
      }

      return idx;
   }

   public void finish() {
      this.rebuildOrder();
      this.computeRest();
   }

   public int find(String name) {
      for (int i = 0; i < this.bones.size(); i++) {
         if (this.bones.get(i).name.equals(name)) {
            return i;
         }
      }

      return -1;
   }

   public int findIgnoreCase(String name) {
      for (int i = 0; i < this.bones.size(); i++) {
         if (this.bones.get(i).name.equalsIgnoreCase(name)) {
            return i;
         }
      }

      return -1;
   }

   private void rebuildOrder() {
      List<Integer> out = new ArrayList<>(this.bones.size());
      boolean[] seen = new boolean[this.bones.size()];

      for (int i = 0; i < this.bones.size(); i++) {
         if (this.bones.get(i).parent < 0) {
            this.visit(i, out, seen);
         }
      }

      for (int i = 0; i < this.bones.size(); i++) {
         if (!seen[i]) {
            this.visit(i, out, seen);
         }
      }

      this.order = out.stream().mapToInt(Integer::intValue).toArray();
   }

   private void visit(int i, List<Integer> out, boolean[] seen) {
      if (!seen[i]) {
         seen[i] = true;
         out.add(i);

         for (int c : this.bones.get(i).children) {
            this.visit(c, out, seen);
         }
      }
   }

   private void computeRest() {
      this.resetPose();
      this.computeModel();

      for (Skeleton.Bone b : this.bones) {
         System.arraycopy(b.model, 0, b.restModel, 0, 16);
         System.arraycopy(b.modelRot, 0, b.restModelRot, 0, 4);
      }
   }

   public void resetPose() {
      for (Skeleton.Bone b : this.bones) {
         if (b.localT == null || b.localT == b.restT) {
            b.localT = new float[3];
         }

         if (b.localR == null || b.localR == b.restR) {
            b.localR = new float[4];
         }

         if (b.localS == null || b.localS == b.restS) {
            b.localS = new float[3];
         }

         System.arraycopy(b.restT, 0, b.localT, 0, 3);
         System.arraycopy(b.restR, 0, b.localR, 0, 4);
         System.arraycopy(b.restS, 0, b.localS, 0, 3);
      }
   }

   public void computeModel() {
      for (int i : this.order) {
         this.computeBone(i);
      }
   }

   public void computeBone(int i) {
      Skeleton.Bone b = this.bones.get(i);
      VMath.trs(b.localT, b.localR, b.localS, this.tmp);
      if (b.parent >= 0) {
         Skeleton.Bone p = this.bones.get(b.parent);
         VMath.mul(p.model, this.tmp, b.model);
         VMath.qmul(p.modelRot, b.localR, b.modelRot);
      } else {
         System.arraycopy(this.tmp, 0, b.model, 0, 16);
         System.arraycopy(b.localR, 0, b.modelRot, 0, 4);
      }

      VMath.qnormalize(b.modelRot);
   }

   public void computeSubtree(int i) {
      this.computeBone(i);

      for (int c : this.bones.get(i).children) {
         this.computeSubtree(c);
      }
   }

   public void rotateLocal(int bone, float[] q) {
      if (bone >= 0 && bone < this.bones.size()) {
         Skeleton.Bone b = this.bones.get(bone);
         VMath.qmul(b.localR, q, b.localR);
         VMath.qnormalize(b.localR);
      }
   }

   public boolean isAncestor(int ancestor, int node) {
      int p = node;

      while (p >= 0) {
         if (p == ancestor) {
            return true;
         }

         p = this.bones.get(p).parent;
      }

      return false;
   }

   public static final class Bone {
      public String name;
      public int parent = -1;
      public final List<Integer> children = new ArrayList<>();
      public float[] restT;
      public float[] restR;
      public float[] restS;
      public float[] localT;
      public float[] localR;
      public float[] localS;
      public final float[] model = VMath.identity();
      public final float[] modelRot = new float[]{0.0F, 0.0F, 0.0F, 1.0F};
      public final float[] restModel = VMath.identity();
      public final float[] restModelRot = new float[]{0.0F, 0.0F, 0.0F, 1.0F};
      public boolean extra;
   }
}
