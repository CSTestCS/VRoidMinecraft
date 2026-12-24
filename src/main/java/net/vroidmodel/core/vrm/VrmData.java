package net.vroidmodel.core.vrm;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Map.Entry;
import net.vroidmodel.core.gltf.GltfModel;

public final class VrmData {
   public VrmData.Version version = VrmData.Version.NONE;
   public final Map<String, Integer> humanoid = new HashMap<>();
   public final List<VrmData.SpringDef> springs = new ArrayList<>();
   public final List<VrmData.ColliderDef> colliders = new ArrayList<>();
   public final List<int[]> colliderGroups = new ArrayList<>();
   public final List<float[]> blinkBinds = new ArrayList<>();
   public final Map<String, VrmData.Expression> expressions = new HashMap<>();

   public static String canonicalExpression(String name) {
      String n = name.toLowerCase(Locale.ROOT);

      return switch (n) {
         case "joy", "happy" -> "happy";
         case "smile", "smiling" -> "smiling";
         case "sorrow", "sad" -> "sad";
         case "fun", "relaxed" -> "relaxed";
         case "closed", "blink" -> "blink";
         default -> n;
      };
   }

   public boolean facesNegativeZ() {
      return this.version == VrmData.Version.VRM0;
   }

   public int bone(String humanBone) {
      Integer i = this.humanoid.get(humanBone);
      return i == null ? -1 : i;
   }

   public static VrmData read(GltfModel m) {
      VrmData d = new VrmData();
      JsonObject v0 = m.extension("VRM");
      JsonObject v1 = m.extension("VRMC_vrm");
      if (v1 != null) {
         d.version = VrmData.Version.VRM1;
         d.readV1(m, v1, m.extension("VRMC_springBone"));
      } else if (v0 != null) {
         d.version = VrmData.Version.VRM0;
         d.readV0(m, v0);
      }

      return d;
   }

   private void readV0(GltfModel m, JsonObject vrm) {
      JsonObject hum = vrm.has("humanoid") ? vrm.getAsJsonObject("humanoid") : null;

      for (JsonElement e : GltfModel.arr(hum, "humanBones")) {
         JsonObject b = e.getAsJsonObject();
         if (b.has("bone") && b.has("node")) {
            this.humanoid.put(b.get("bone").getAsString(), b.get("node").getAsInt());
         }
      }

      JsonObject sec = vrm.has("secondaryAnimation") ? vrm.getAsJsonObject("secondaryAnimation") : null;

      for (JsonElement e : GltfModel.arr(sec, "colliderGroups")) {
         JsonObject g = e.getAsJsonObject();
         int node = g.get("node").getAsInt();
         JsonArray cs = GltfModel.arr(g, "colliders");
         int[] idx = new int[cs.size()];

         for (int i = 0; i < cs.size(); i++) {
            JsonObject c = cs.get(i).getAsJsonObject();
            VrmData.ColliderDef cd = new VrmData.ColliderDef();
            cd.node = node;
            cd.offset = vec3obj(c.getAsJsonObject("offset"), true);
            cd.radius = c.has("radius") ? c.get("radius").getAsFloat() : 0.05F;
            idx[i] = this.colliders.size();
            this.colliders.add(cd);
         }

         this.colliderGroups.add(idx);
      }

      for (JsonElement e : GltfModel.arr(sec, "boneGroups")) {
         JsonObject g = e.getAsJsonObject();
         float stiff = g.has("stiffiness") ? g.get("stiffiness").getAsFloat() : (g.has("stiffness") ? g.get("stiffness").getAsFloat() : 1.0F);
         float grav = g.has("gravityPower") ? g.get("gravityPower").getAsFloat() : 0.0F;
         float[] gdir = g.has("gravityDir") ? vec3obj(g.getAsJsonObject("gravityDir"), true) : new float[]{0.0F, -1.0F, 0.0F};
         float drag = g.has("dragForce") ? g.get("dragForce").getAsFloat() : 0.4F;
         float hit = g.has("hitRadius") ? g.get("hitRadius").getAsFloat() : 0.02F;
         int[] groups = g.has("colliderGroups") ? GltfModel.ints(g.getAsJsonArray("colliderGroups")) : new int[0];
         String comment = g.has("comment") ? g.get("comment").getAsString() : "";

         for (JsonElement be : GltfModel.arr(g, "bones")) {
            int root = be.getAsInt();
            if (root >= 0 && root < m.nodes.size()) {
               VrmData.SpringDef s = new VrmData.SpringDef();
               s.name = comment.isEmpty() ? m.nodes.get(root).name : comment + ":" + m.nodes.get(root).name;
               s.colliderGroups = groups;
               addV0Subtree(m, root, s, stiff, grav, gdir, drag, hit);
               this.springs.add(s);
            }
         }
      }

      JsonObject bsm = vrm.has("blendShapeMaster") ? vrm.getAsJsonObject("blendShapeMaster") : null;

      for (JsonElement e : GltfModel.arr(bsm, "blendShapeGroups")) {
         JsonObject g = e.getAsJsonObject();
         String preset = g.has("presetName") ? g.get("presetName").getAsString().toLowerCase(Locale.ROOT) : "";
         String name = g.has("name") ? g.get("name").getAsString().toLowerCase(Locale.ROOT) : "";
         String key = canonicalExpression(!preset.isEmpty() && !preset.equals("unknown") ? preset : name);
         VrmData.Expression ex = new VrmData.Expression();
         ex.blocksBlink = key.equals("happy");

         for (JsonElement be : GltfModel.arr(g, "binds")) {
            JsonObject b = be.getAsJsonObject();
            ex.binds.add(new float[]{b.get("mesh").getAsInt(), b.get("index").getAsInt(), b.has("weight") ? b.get("weight").getAsFloat() / 100.0F : 1.0F});
         }

         this.expressions.putIfAbsent(key, ex);
         if (key.equals("blink")) {
            this.blinkBinds.addAll(ex.binds);
         }
      }
   }

   private static void addV0Subtree(GltfModel m, int node, VrmData.SpringDef s, float stiff, float grav, float[] gdir, float drag, float hit) {
      GltfModel.Node n = m.nodes.get(node);
      VrmData.JointDef j = new VrmData.JointDef();
      j.node = node;
      j.tailNode = n.children.length > 0 ? n.children[0] : -1;
      j.stiffness = stiff;
      j.gravityPower = grav;
      j.gravityDir = (float[])gdir.clone();
      j.dragForce = drag;
      j.hitRadius = hit;
      s.joints.add(j);

      for (int c : n.children) {
         addV0Subtree(m, c, s, stiff, grav, gdir, drag, hit);
      }
   }

   private void readV1(GltfModel m, JsonObject vrm, JsonObject spring) {
      JsonObject hum = vrm.has("humanoid") ? vrm.getAsJsonObject("humanoid") : null;
      if (hum != null && hum.has("humanBones")) {
         for (Entry<String, JsonElement> e : hum.getAsJsonObject("humanBones").entrySet()) {
            JsonObject b = e.getValue().getAsJsonObject();
            if (b.has("node")) {
               this.humanoid.put(e.getKey(), b.get("node").getAsInt());
            }
         }
      }

      JsonObject expr = vrm.has("expressions") ? vrm.getAsJsonObject("expressions") : null;

      for (String group : new String[]{"preset", "custom"}) {
         JsonObject set = expr != null && expr.has(group) ? expr.getAsJsonObject(group) : null;
         if (set != null) {
            for (Entry<String, JsonElement> en : set.entrySet()) {
               JsonObject eo = en.getValue().getAsJsonObject();
               VrmData.Expression ex = new VrmData.Expression();
               ex.blocksBlink = eo.has("overrideBlink") && eo.get("overrideBlink").getAsString().equalsIgnoreCase("block");

               for (JsonElement be : GltfModel.arr(eo, "morphTargetBinds")) {
                  JsonObject b = be.getAsJsonObject();
                  int node = b.get("node").getAsInt();
                  if (node >= 0 && node < m.nodes.size() && m.nodes.get(node).mesh >= 0) {
                     ex.binds.add(new float[]{m.nodes.get(node).mesh, b.get("index").getAsInt(), b.has("weight") ? b.get("weight").getAsFloat() : 1.0F});
                  }
               }

               String key = canonicalExpression(en.getKey());
               if (group.equals("preset") || !this.expressions.containsKey(key)) {
                  this.expressions.put(key, ex);
               }
            }
         }
      }

      if (this.expressions.containsKey("blink")) {
         this.blinkBinds.addAll(this.expressions.get("blink").binds);
      }

      if (spring != null) {
         for (JsonElement e : GltfModel.arr(spring, "colliders")) {
            JsonObject c = e.getAsJsonObject();
            VrmData.ColliderDef cd = new VrmData.ColliderDef();
            cd.node = c.get("node").getAsInt();
            JsonObject shape = c.getAsJsonObject("shape");
            if (shape != null && shape.has("capsule")) {
               JsonObject cap = shape.getAsJsonObject("capsule");
               cd.capsule = true;
               cd.offset = cap.has("offset") ? GltfModel.floats(cap.getAsJsonArray("offset")) : new float[3];
               cd.tail = cap.has("tail") ? GltfModel.floats(cap.getAsJsonArray("tail")) : new float[3];
               cd.radius = cap.has("radius") ? cap.get("radius").getAsFloat() : 0.0F;
            } else if (shape != null && shape.has("sphere")) {
               JsonObject sp = shape.getAsJsonObject("sphere");
               cd.offset = sp.has("offset") ? GltfModel.floats(sp.getAsJsonArray("offset")) : new float[3];
               cd.radius = sp.has("radius") ? sp.get("radius").getAsFloat() : 0.0F;
            }

            this.colliders.add(cd);
         }

         for (JsonElement e : GltfModel.arr(spring, "colliderGroups")) {
            JsonObject g = e.getAsJsonObject();
            this.colliderGroups.add(g.has("colliders") ? GltfModel.ints(g.getAsJsonArray("colliders")) : new int[0]);
         }

         for (JsonElement e : GltfModel.arr(spring, "springs")) {
            JsonObject sj = e.getAsJsonObject();
            VrmData.SpringDef s = new VrmData.SpringDef();
            s.name = sj.has("name") ? sj.get("name").getAsString() : "";
            s.colliderGroups = sj.has("colliderGroups") ? GltfModel.ints(sj.getAsJsonArray("colliderGroups")) : new int[0];
            JsonArray js = GltfModel.arr(sj, "joints");

            for (int k = 0; k + 1 < js.size(); k++) {
               JsonObject jo = js.get(k).getAsJsonObject();
               VrmData.JointDef j = new VrmData.JointDef();
               j.node = jo.get("node").getAsInt();
               j.tailNode = js.get(k + 1).getAsJsonObject().get("node").getAsInt();
               if (jo.has("stiffness")) {
                  j.stiffness = jo.get("stiffness").getAsFloat();
               }

               if (jo.has("gravityPower")) {
                  j.gravityPower = jo.get("gravityPower").getAsFloat();
               }

               if (jo.has("gravityDir")) {
                  j.gravityDir = GltfModel.floats(jo.getAsJsonArray("gravityDir"));
               }

               if (jo.has("dragForce")) {
                  j.dragForce = jo.get("dragForce").getAsFloat();
               }

               if (jo.has("hitRadius")) {
                  j.hitRadius = jo.get("hitRadius").getAsFloat();
               }

               s.joints.add(j);
            }

            if (!s.joints.isEmpty()) {
               this.springs.add(s);
            }
         }
      }
   }

   private static float[] vec3obj(JsonObject o, boolean flipZ) {
      if (o == null) {
         return new float[]{0.0F, 0.0F, 0.0F};
      }

      float x = o.has("x") ? o.get("x").getAsFloat() : 0.0F;
      float y = o.has("y") ? o.get("y").getAsFloat() : 0.0F;
      float z = o.has("z") ? o.get("z").getAsFloat() : 0.0F;
      return new float[]{x, y, flipZ ? -z : z};
   }

   public static final class ColliderDef {
      public int node;
      public float[] offset = new float[]{0.0F, 0.0F, 0.0F};
      public float radius;
      public boolean capsule;
      public float[] tail = new float[]{0.0F, 0.0F, 0.0F};
   }

   public static final class Expression {
      public final List<float[]> binds = new ArrayList<>();
      public boolean blocksBlink;
   }

   public static final class JointDef {
      public int node;
      public int tailNode = -1;
      public float stiffness = 1.0F;
      public float gravityPower = 0.0F;
      public float[] gravityDir = new float[]{0.0F, -1.0F, 0.0F};
      public float dragForce = 0.4F;
      public float hitRadius = 0.02F;
   }

   public static final class SpringDef {
      public String name = "";
      public final List<VrmData.JointDef> joints = new ArrayList<>();
      public int[] colliderGroups = new int[0];
      public String category = "other";
   }

   public enum Version {
      NONE,
      VRM0,
      VRM1;
   }
}
