package net.vroidmodel.core.physics;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.vroidmodel.core.math.VMath;
import net.vroidmodel.core.skeleton.Skeleton;
import net.vroidmodel.core.vrm.VrmData;

public final class PhysicsBuilder {
   private PhysicsBuilder() {
   }

   public static SpringBoneSystem build(Skeleton skel, PhysicsSettings settings, Map<String, Integer> humanoidBones, List<PhysicsBuilder.Source> sources) {
      SpringBoneSystem sys = new SpringBoneSystem(skel, settings);
      float k = bodyScale(skel, humanoidBones);
      int[] legColliders = settings.generateLegColliders ? addLegColliders(sys, skel, humanoidBones, k) : new int[0];
      int[] headColliders = settings.generateHeadColliders ? addHeadColliders(sys, skel, humanoidBones, k) : new int[0];
      Set<Integer> humanoidSet = new HashSet<>(humanoidBones.values());

      for (PhysicsBuilder.Source src : sources) {
         List<VrmData.SpringDef> defs = new ArrayList<>();
         List<int[]> groupAbs = new ArrayList<>();
         if (src.vrm != null) {
            List<VrmData.ColliderDef> mapped = new ArrayList<>();

            for (VrmData.ColliderDef c : src.vrm.colliders) {
               VrmData.ColliderDef m = new VrmData.ColliderDef();
               m.node = map(src, c.node);
               m.offset = c.offset;
               m.tail = c.tail;
               m.radius = c.radius;
               m.capsule = c.capsule;
               mapped.add(m);
            }

            int base = sys.addColliders(mapped);

            for (int[] g : src.vrm.colliderGroups) {
               int[] abs = new int[g.length];

               for (int i = 0; i < g.length; i++) {
                  abs[i] = base + g[i];
               }

               groupAbs.add(abs);
            }

            defs.addAll(src.vrm.springs);
         }

         defs.addAll(src.extraSprings);

         for (VrmData.SpringDef d : defs) {
            VrmData.SpringDef m = new VrmData.SpringDef();
            m.name = d.name;

            for (VrmData.JointDef jd : d.joints) {
               int b = map(src, jd.node);
               if (b >= 0 && !src.rigid.contains(b)) {
                  VrmData.JointDef mj = copyJoint(jd);
                  mj.node = b;
                  mj.tailNode = jd.tailNode >= 0 ? map(src, jd.tailNode) : -1;
                  if (mj.tailNode >= 0 && src.rigid.contains(mj.tailNode)) {
                     mj.tailNode = -1;
                  }

                  m.joints.add(mj);
               }
            }

            if (!m.joints.isEmpty()) {
               String probe = d.name + " " + skel.bones.get(m.joints.get(0).node).name;
               m.category = d.category != null && !d.category.equals("other") ? d.category : SpringBoneSystem.classify(probe);
               LinkedHashSet<Integer> cols = new LinkedHashSet<>();

               for (int g : d.colliderGroups) {
                  if (g >= 0 && g < groupAbs.size()) {
                     for (int c : groupAbs.get(g)) {
                        cols.add(c);
                     }
                  }
               }

               if (m.category.equals("cloth")) {
                  for (int c : legColliders) {
                     cols.add(c);
                  }
               }

               if (m.category.equals("hair") && cols.isEmpty()) {
                  for (int c : headColliders) {
                     cols.add(c);
                  }
               }

               sys.addSpring(m, cols.stream().mapToInt(Integer::intValue).toArray());
            }
         }
      }

      if (settings.autoDetectSpringBones) {
         for (PhysicsBuilder.Source src : sources) {
            if (src.autoPhysics) {
               for (int b : src.autoCandidates) {
                  if (!sys.isSimulated(b) && !humanoidSet.contains(b)) {
                     Skeleton.Bone bone = skel.bones.get(b);
                     String cat = SpringBoneSystem.classify(bone.name);
                     if ((cat.equals("hair") || cat.equals("cloth"))
                        && (
                           bone.parent < 0
                              || !src.autoCandidates.contains(bone.parent)
                              || !SpringBoneSystem.classify(skel.bones.get(bone.parent).name).equals(cat)
                        )
                        && !isAncestorOfHumanoid(skel, b, humanoidSet)) {
                        PhysicsSettings.Category c = settings.get(cat);
                        VrmData.SpringDef def = new VrmData.SpringDef();
                        def.name = "auto:" + bone.name;
                        def.category = cat;
                        addSubtree(skel, b, def, c, src.autoCandidates, sys);
                        if (!def.joints.isEmpty()) {
                           int[] cols = cat.equals("cloth") ? legColliders : headColliders;
                           sys.addSpring(def, cols);
                        }
                     }
                  }
               }
            }
         }
      }

      return sys;
   }

   private static int map(PhysicsBuilder.Source s, int node) {
      return node >= 0 && node < s.nodeToBone.length ? s.nodeToBone[node] : -1;
   }

   private static VrmData.JointDef copyJoint(VrmData.JointDef s) {
      VrmData.JointDef j = new VrmData.JointDef();
      j.node = s.node;
      j.tailNode = s.tailNode;
      j.stiffness = s.stiffness;
      j.gravityPower = s.gravityPower;
      j.gravityDir = (float[])s.gravityDir.clone();
      j.dragForce = s.dragForce;
      j.hitRadius = s.hitRadius;
      return j;
   }

   private static void addSubtree(Skeleton skel, int b, VrmData.SpringDef def, PhysicsSettings.Category c, Set<Integer> allowed, SpringBoneSystem sys) {
      if (allowed.contains(b) && !sys.isSimulated(b)) {
         Skeleton.Bone bone = skel.bones.get(b);
         VrmData.JointDef j = new VrmData.JointDef();
         j.node = b;
         j.tailNode = -1;

         for (int ch : bone.children) {
            if (allowed.contains(ch)) {
               j.tailNode = ch;
               break;
            }
         }

         j.stiffness = c.defaultStiffness;
         j.gravityPower = c.defaultGravity;
         j.dragForce = c.defaultDrag;
         j.hitRadius = c.defaultHitRadius;
         def.joints.add(j);

         for (int ch : bone.children) {
            addSubtree(skel, ch, def, c, allowed, sys);
         }
      }
   }

   private static boolean isAncestorOfHumanoid(Skeleton skel, int b, Set<Integer> humanoid) {
      for (int h : humanoid) {
         if (h != b && skel.isAncestor(b, h)) {
            return true;
         }
      }

      return false;
   }

   public static float bodyScale(Skeleton skel, Map<String, Integer> hum) {
      Integer head = hum.get("head");
      if (head == null) {
         return 1.0F;
      }

      float y = skel.bones.get(head).restModel[13];
      return y > 0.1F ? y / 1.45F : 1.0F;
   }

   private static int[] addLegColliders(SpringBoneSystem sys, Skeleton skel, Map<String, Integer> hum, float k) {
      List<VrmData.ColliderDef> list = new ArrayList<>();

      for (String side : new String[]{"left", "right"}) {
         capsule(list, skel, hum.get(side + "UpperLeg"), hum.get(side + "LowerLeg"), 0.075F * k);
         capsule(list, skel, hum.get(side + "LowerLeg"), hum.get(side + "Foot"), 0.055F * k);
      }

      int base = sys.addColliders(list);
      int[] idx = new int[list.size()];

      for (int i = 0; i < idx.length; i++) {
         idx[i] = base + i;
      }

      return idx;
   }

   private static int[] addHeadColliders(SpringBoneSystem sys, Skeleton skel, Map<String, Integer> hum, float k) {
      List<VrmData.ColliderDef> list = new ArrayList<>();
      sphere(list, skel, hum.get("head"), new float[]{0.0F, 0.075F * k, 0.0F}, 0.095F * k);
      Integer chest = hum.containsKey("upperChest") ? hum.get("upperChest") : hum.get("chest");
      sphere(list, skel, chest, new float[]{0.0F, 0.03F * k, 0.0F}, 0.11F * k);
      sphere(list, skel, hum.get("neck"), new float[]{0.0F, 0.02F * k, 0.0F}, 0.06F * k);
      int base = sys.addColliders(list);
      int[] idx = new int[list.size()];

      for (int i = 0; i < idx.length; i++) {
         idx[i] = base + i;
      }

      return idx;
   }

   private static void capsule(List<VrmData.ColliderDef> out, Skeleton skel, Integer from, Integer to, float r) {
      if (from != null && to != null) {
         Skeleton.Bone a = skel.bones.get(from);
         Skeleton.Bone b = skel.bones.get(to);
         VrmData.ColliderDef c = new VrmData.ColliderDef();
         c.node = from;
         c.capsule = true;
         c.radius = r;
         float[] world = VMath.translation(b.restModel, new float[3]);
         float[] inv = new float[16];
         if (VMath.invert(a.restModel, inv)) {
            c.tail = VMath.transformPoint(inv, world, new float[3]);
            out.add(c);
         }
      }
   }

   private static void sphere(List<VrmData.ColliderDef> out, Skeleton skel, Integer bone, float[] offset, float r) {
      if (bone != null) {
         VrmData.ColliderDef c = new VrmData.ColliderDef();
         c.node = bone;
         c.offset = offset;
         c.radius = r;
         out.add(c);
      }
   }

   public static final class Source {
      public VrmData vrm;
      public int[] nodeToBone = new int[0];
      public final List<VrmData.SpringDef> extraSprings = new ArrayList<>();
      public final Set<Integer> autoCandidates = new HashSet<>();
      public boolean autoPhysics = true;
      public final Set<Integer> rigid = new HashSet<>();
   }
}
