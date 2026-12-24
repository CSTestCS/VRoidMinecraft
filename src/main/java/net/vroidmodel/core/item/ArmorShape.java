package net.vroidmodel.core.item;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.vroidmodel.core.gltf.GltfModel;
import net.vroidmodel.core.math.VMath;

/**
 * Where every point of a garment sits on the blocky body a Minecraft armor texture is made for. Each part of the garment (torso, sleeve, leg...)
 * gets a centre line with its own girth at every height, so a texel strip can be wrapped around it whatever its cut is.
 */
final class ArmorShape {
   /** Rows may be stretched by this much before the pattern continues mirrored instead. */
   private static final float MAX_STRETCH = 2.0F;
   private static final int SLICES = 24;
   private static final int GROUPS = 7;

   enum Part {
      HEAD,
      CREST,
      BODY,
      ARM,
      BOOT,
      LEG,
      LOWER;
   }

   /** One primitive with its rest positions and, per vertex, how much each group owns it. */
   static final class Piece {
      GltfModel.Primitive prim;
      int node;
      float[] pos;
      float[] own;
      /** The triangles that belong to this shape; the primitive may hold other garments too. */
      int[] indices;
   }

   /** Group: 0 head, 1 torso or lower body, 2/3 right/left arm, 4/5 right/left leg, 6 unused. */
   static final class Group {
      Part part;
      float[] origin = new float[3];
      float[] axis;
      float[] outer;
      float[] front;
      float min = Float.MAX_VALUE;
      float max = -Float.MAX_VALUE;
      /** Along the axis, where the waist rows end. */
      float hip = Float.NaN;
      final float[] cx = new float[SLICES];
      final float[] cz = new float[SLICES];
      final float[] hx = new float[SLICES];
      final float[] hz = new float[SLICES];
      float girth;
      boolean used;
   }

   final List<Piece> pieces = new ArrayList<>();
   final Group[] groups = new Group[GROUPS];
   String slot;

   private final GltfModel g;
   private final ArmorModel item;
   private final float[][] world;
   private final Map<Integer, String> boneOf = new HashMap<>();
   private float[] right;
   private float[] front;

   private ArmorShape(ArmorModel item) {
      this.item = item;
      this.g = item.gltf;
      this.world = new float[this.g.nodes.size()][];

      for (int i = 0; i < this.world.length; i++) {
         this.world(i, 0);
      }
   }

   private float[] world(int i, int guard) {
      if (this.world[i] == null) {
         GltfModel.Node n = this.g.nodes.get(i);
         float[] m = VMath.trs(n.t, n.r, n.s, new float[16]);
         this.world[i] = n.parent >= 0 && guard < 512 ? VMath.mul(this.world(n.parent, guard + 1), m, new float[16]) : m;
      }

      return this.world[i];
   }

   /** The garments {@code material} draws, one shape for each kind of armor piece it is made of. */
   static List<ArmorShape> of(ArmorModel item, int material, String slot) {
      ArmorShape s = new ArmorShape(item);
      if (item.vrm != null) {
         item.vrm.humanoid.forEach((k, v) -> s.boneOf.put(v, k.toLowerCase(Locale.ROOT)));
      }

      s.findFacing();
      Map<String, ArmorShape> bySlot = new LinkedHashMap<>();

      for (Piece p : s.collect()) {
         s.split(p, slot).forEach((k, piece) -> bySlot.computeIfAbsent(k, x -> new ArmorShape(s, x)).pieces.add(piece));
      }

      List<ArmorShape> out = new ArrayList<>();

      for (ArmorShape shape : bySlot.values()) {
         if (shape.pieces.stream().anyMatch(p -> p.prim.material == material)) {
            shape.assign();
            shape.measure();
            out.add(shape);
         }
      }

      return out;
   }

   private ArmorShape(ArmorShape of, String slot) {
      this.item = of.item;
      this.g = of.g;
      this.world = of.world;
      this.boneOf.putAll(of.boneOf);
      this.right = of.right;
      this.front = of.front;
      this.slot = slot;
   }

   private void findFacing() {
      float[] r = this.bone("rightUpperLeg");
      float[] l = this.bone("leftUpperLeg");
      if (r == null || l == null) {
         r = this.bone("rightUpperArm");
         l = this.bone("leftUpperArm");
      }

      float x = r != null && l != null && Math.abs(r[0] - l[0]) > 1.0E-4F
         ? Math.signum(r[0] - l[0])
         : (this.item.vrm != null && this.item.vrm.facesNegativeZ() ? 1.0F : -1.0F);
      this.right = new float[]{x, 0.0F, 0.0F};
      this.front = new float[]{0.0F, 0.0F, -x};
   }

   private float[] bone(String human) {
      int n = this.item.vrm == null ? -1 : this.item.vrm.bone(human);
      return n >= 0 && n < this.world.length ? VMath.translation(this.world[n], new float[3]) : null;
   }

   /** Rest pose positions of everything the item shows. */
   private List<Piece> collect() {
      List<Piece> out = new ArrayList<>();
      float[] p = new float[3];
      float[] q = new float[3];

      for (int n = 0; n < this.g.nodes.size(); n++) {
         GltfModel.Node node = this.g.nodes.get(n);
         if (node.mesh < 0 || node.mesh >= this.g.meshes.size()) {
            continue;
         }

         GltfModel.Mesh mesh = this.g.meshes.get(node.mesh);
         GltfModel.Skin skin = node.skin >= 0 && node.skin < this.g.skins.size() ? this.g.skins.get(node.skin) : null;

         for (GltfModel.Primitive prim : mesh.primitives) {
            String mat = prim.material >= 0 && prim.material < this.g.materials.size() ? this.g.materials.get(prim.material).name : "";
            if (this.item.stripVroidBody && this.item.stripsPart(mesh.name, mat) || !this.item.keepHair && ArmorModel.isHair(mesh.name, node.name, mat)) {
               continue;
            }

            Piece piece = new Piece();
            piece.prim = prim;
            piece.pos = new float[prim.vertexCount * 3];
            boolean skinned = skin != null && prim.joints != null;
            float[][] mats = null;
            if (skinned) {
               mats = new float[skin.joints.length][];

               for (int j = 0; j < mats.length; j++) {
                  int jn = skin.joints[j];
                  if (jn >= 0 && jn < this.world.length) {
                     mats[j] = VMath.mul(this.world[jn], Arrays.copyOfRange(skin.inverseBindMatrices, j * 16, j * 16 + 16), new float[16]);
                  }
               }
            }

            for (int v = 0; v < prim.vertexCount; v++) {
               p[0] = prim.positions[v * 3];
               p[1] = prim.positions[v * 3 + 1];
               p[2] = prim.positions[v * 3 + 2];
               float x = 0.0F;
               float y = 0.0F;
               float z = 0.0F;
               float sum = 0.0F;
               if (skinned) {
                  for (int k = v * 4; k < v * 4 + 4; k++) {
                     float w = prim.weights[k];
                     int j = prim.joints[k];
                     if (w > 0.0F && j < mats.length && mats[j] != null) {
                        VMath.transformPoint(mats[j], p, q);
                        x += q[0] * w;
                        y += q[1] * w;
                        z += q[2] * w;
                        sum += w;
                     }
                  }
               }

               if (sum > 1.0E-4F) {
                  piece.pos[v * 3] = x / sum;
                  piece.pos[v * 3 + 1] = y / sum;
                  piece.pos[v * 3 + 2] = z / sum;
               } else {
                  VMath.transformPoint(this.world[n], p, q);
                  System.arraycopy(q, 0, piece.pos, v * 3, 3);
               }
            }

            piece.node = n;
            piece.indices = prim.indices;
            out.add(piece);
         }
      }

      return out;
   }

   /**
    * Sorts a primitive's connected parts by the armor slot they look like. A model worn on the chest can bring its own trousers and shoes, all in
    * one material; those are painted from the matching part of the armor.
    */
   private Map<String, Piece> split(Piece p, String slot) {
      GltfModel.Skin skin = this.skinOf(p);
      if (skin == null || slot.equals("head") || slot.equals("feet")) {
         return Map.of(slot, p);
      }

      int n = p.prim.vertexCount;
      int[] root = new int[n];
      Map<List<Float>, Integer> welded = new HashMap<>();

      for (int v = 0; v < n; v++) {
         Integer same = welded.putIfAbsent(List.of(p.pos[v * 3], p.pos[v * 3 + 1], p.pos[v * 3 + 2]), v);
         root[v] = same == null ? v : same;
      }

      int[] ix = p.prim.indices;

      for (int t = 0; t + 2 < ix.length; t += 3) {
         int a = find(root, ix[t]);
         root[find(root, ix[t + 1])] = a;
         root[find(root, ix[t + 2])] = a;
      }

      Map<Integer, float[]> shares = new HashMap<>();

      for (int v = 0; v < n; v++) {
         float[] share = shares.computeIfAbsent(find(root, v), k -> new float[5]);

         for (int k = v * 4; k < v * 4 + 4; k++) {
            if (p.prim.weights[k] > 0.0F && p.prim.joints[k] < skin.joints.length) {
               share[region(this.human(skin.joints[p.prim.joints[k]]))] += p.prim.weights[k];
            }
         }
      }

      Map<Integer, String> slots = new HashMap<>();
      shares.forEach((r, share) -> slots.put(r, slotFor(slot, share)));
      Map<String, int[]> count = new LinkedHashMap<>();

      for (int t = 0; t + 2 < ix.length; t += 3) {
         count.computeIfAbsent(slots.get(find(root, ix[t])), k -> new int[1])[0] += 3;
      }

      Map<String, Piece> out = new LinkedHashMap<>();

      for (Map.Entry<String, int[]> e : count.entrySet()) {
         Piece q = new Piece();
         q.prim = p.prim;
         q.node = p.node;
         q.pos = p.pos;
         q.indices = new int[e.getValue()[0]];
         int at = 0;

         for (int t = 0; t + 2 < ix.length; t += 3) {
            if (slots.get(find(root, ix[t])).equals(e.getKey())) {
               q.indices[at++] = ix[t];
               q.indices[at++] = ix[t + 1];
               q.indices[at++] = ix[t + 2];
            }
         }

         out.put(e.getKey(), q);
      }

      return out;
   }

   private static int find(int[] root, int v) {
      while (root[v] != v) {
         root[v] = root[root[v]];
         v = root[v];
      }

      return v;
   }

   private GltfModel.Skin skinOf(Piece p) {
      int s = this.g.nodes.get(p.node).skin;
      return s >= 0 && s < this.g.skins.size() && p.prim.joints != null ? this.g.skins.get(s) : null;
   }

   /** The humanoid bone a node hangs from, lower case, or an empty string. */
   private String human(int node) {
      for (int i = 0; node >= 0 && i < 512; i++) {
         String b = this.boneOf.get(node);
         if (b != null) {
            return b;
         }

         node = this.g.nodes.get(node).parent;
      }

      return "";
   }

   private static int region(String bone) {
      if (bone.contains("foot") || bone.contains("toe")) {
         return 4;
      } else if (bone.contains("leg")) {
         return 3;
      } else if (bone.equals("hips")) {
         return 2;
      } else {
         return bone.equals("head") || bone.equals("neck") || bone.contains("eye") || bone.equals("jaw") ? 0 : 1;
      }
   }

   private static String slotFor(String slot, float[] share) {
      float all = Math.max(1.0E-4F, share[0] + share[1] + share[2] + share[3] + share[4]);
      if (share[4] / all > 0.5F) {
         return "feet";
      } else {
         return slot.equals("chest") && (share[0] + share[1]) / all < 0.1F && share[3] / all > 0.3F ? "legs" : slot;
      }
   }

   private void assign() {
      for (Piece p : this.pieces) {
         GltfModel.Skin skin = this.skinOf(p);
         p.own = new float[p.prim.vertexCount * GROUPS];

         for (int v = 0; v < p.prim.vertexCount; v++) {
            float x = p.pos[v * 3] * this.right[0];
            if (skin == null) {
               p.own[v * GROUPS + this.groupOf(p.node, x)] = 1.0F;
            } else {
               for (int k = v * 4; k < v * 4 + 4; k++) {
                  if (p.prim.weights[k] > 0.0F && p.prim.joints[k] < skin.joints.length) {
                     p.own[v * GROUPS + this.groupOf(skin.joints[p.prim.joints[k]], x)] += p.prim.weights[k];
                  }
               }
            }
         }
      }
   }

   private int groupOf(int node, float x) {
      String b = this.human(node);
      switch (this.slot) {
         case "head":
            return 0;
         case "chest":
            if (b.contains("arm") || b.contains("hand") || b.contains("thumb") || b.contains("index") || b.contains("middle") || b.contains("ring")
               || b.contains("little")) {
               return b.startsWith("right") ? 2 : 3;
            }

            return 1;
         case "legs":
            // Skirt bones hang from the legs too, but a skirt goes around both of them.
            String name = this.g.nodes.get(node).name.toLowerCase(Locale.ROOT);
            boolean limb = this.boneOf.containsKey(node) || name.contains("twist") || name.contains("roll");
            if (limb && (b.contains("leg") || b.contains("foot") || b.contains("toe"))) {
               return b.startsWith("right") ? 4 : 5;
            }

            return 1;
         default:
            if (b.contains("leg") || b.contains("foot") || b.contains("toe")) {
               return b.startsWith("right") ? 4 : 5;
            }

            return x >= 0.0F ? 4 : 5;
      }
   }

   private void measure() {
      float[] up = new float[]{0.0F, 1.0F, 0.0F};
      float[] down = new float[]{0.0F, -1.0F, 0.0F};
      boolean legs = this.slot.equals("legs");

      for (int i = 0; i < GROUPS; i++) {
         Group k = new Group();
         k.front = this.front;
         k.outer = this.right;
         k.axis = down;
         k.part = switch (i) {
            case 0 -> Part.HEAD;
            case 1 -> legs ? Part.LOWER : Part.BODY;
            case 2, 3 -> Part.ARM;
            default -> legs ? Part.LEG : Part.BOOT;
         };
         boolean left = i == 3 || i == 5;
         if (left) {
            k.outer = new float[]{-this.right[0], 0.0F, 0.0F};
         }

         if (i == 2 || i == 3) {
            String side = left ? "left" : "right";
            float[] a = this.bone(side + "UpperArm");
            float[] b = this.bone(side + "Hand");
            b = b == null ? this.bone(side + "LowerArm") : b;
            if (a != null && b != null) {
               float[] axis = VMath.normalize(new float[]{b[0] - a[0], b[1] - a[1], b[2] - a[2]});
               k.origin = a;
               k.axis = axis;
               // In the T-pose the outside of the arm is its top.
               float d = axis[1];
               float[] o = new float[]{up[0] - axis[0] * d, up[1] - axis[1] * d, up[2] - axis[2] * d};
               if (VMath.len(o) > 0.2F) {
                  k.outer = VMath.normalize(o);
               }

               float f = this.front[0] * axis[0] + this.front[1] * axis[1] + this.front[2] * axis[2];
               k.front = VMath.normalize(
                  new float[]{this.front[0] - axis[0] * f, this.front[1] - axis[1] * f, this.front[2] - axis[2] * f}
               );
            }
         }

         if (legs && (i == 1 || i >= 4)) {
            float[] r = this.bone("rightUpperLeg");
            float[] l = this.bone("leftUpperLeg");
            if (r != null && l != null) {
               k.hip = -(r[1] + l[1]) * 0.5F;
            }
         }

         this.groups[i] = k;
      }

      for (Group k : this.groups) {
         this.extent(k);
      }

      // Waist and legs are one garment: they share their rows, so the pattern carries on across the seam.
      if (legs) {
         float min = Float.MAX_VALUE;
         float max = -Float.MAX_VALUE;

         for (int i : new int[]{1, 4, 5}) {
            if (this.groups[i].used) {
               min = Math.min(min, this.groups[i].min);
               max = Math.max(max, this.groups[i].max);
            }
         }

         for (int i : new int[]{1, 4, 5}) {
            this.groups[i].min = min;
            this.groups[i].max = max;
         }
      }

      for (Group k : this.groups) {
         if (k.used) {
            this.slices(k);
         }
      }
   }

   private int index(Group k) {
      for (int i = 0; i < GROUPS; i++) {
         if (this.groups[i] == k) {
            return i;
         }
      }

      return -1;
   }

   private static float dot(float[] a, float[] pos, int o, float[] origin) {
      return a[0] * (pos[o] - origin[0]) + a[1] * (pos[o + 1] - origin[1]) + a[2] * (pos[o + 2] - origin[2]);
   }

   private void extent(Group k) {
      int gi = this.index(k);

      for (Piece p : this.pieces) {
         for (int v : p.indices) {
            if (p.own[v * GROUPS + gi] >= 0.5F) {
               float s = dot(k.axis, p.pos, v * 3, k.origin);
               k.min = Math.min(k.min, s);
               k.max = Math.max(k.max, s);
               k.used = true;
            }
         }
      }

      if (!k.used) {
         k.min = 0.0F;
         k.max = 1.0F;
         Arrays.fill(k.hx, 1.0F);
         Arrays.fill(k.hz, 1.0F);
         k.girth = 1.0F;
      } else if (k.max - k.min < 1.0E-4F) {
         k.max = k.min + 1.0E-4F;
      }
   }

   private void slices(Group k) {
      int gi = this.index(k);
      float[][] b = new float[SLICES][];

      for (Piece p : this.pieces) {
         int[] ix = p.indices;

         for (int t = 0; t + 2 < ix.length; t += 3) {
            for (int e = 0; e < 3; e++) {
               int v0 = ix[t + e];
               int v1 = ix[t + (e + 1) % 3];
               if (p.own[v0 * GROUPS + gi] < 0.5F || p.own[v1 * GROUPS + gi] < 0.5F) {
                  continue;
               }

               for (int h = 0; h < 4; h++) {
                  float f = h / 4.0F;
                  float s = mix(dot(k.axis, p.pos, v0 * 3, k.origin), dot(k.axis, p.pos, v1 * 3, k.origin), f);
                  float x = mix(dot(k.outer, p.pos, v0 * 3, k.origin), dot(k.outer, p.pos, v1 * 3, k.origin), f);
                  float z = mix(dot(k.front, p.pos, v0 * 3, k.origin), dot(k.front, p.pos, v1 * 3, k.origin), f);
                  int i = Math.max(0, Math.min(SLICES - 1, (int)((s - k.min) / (k.max - k.min) * SLICES)));
                  if (b[i] == null) {
                     b[i] = new float[]{x, x, z, z};
                  } else {
                     b[i][0] = Math.min(b[i][0], x);
                     b[i][1] = Math.max(b[i][1], x);
                     b[i][2] = Math.min(b[i][2], z);
                     b[i][3] = Math.max(b[i][3], z);
                  }
               }
            }
         }
      }

      float[][] full = new float[SLICES][];

      for (int i = 0; i < SLICES; i++) {
         int lo = i;
         int hi = i;

         while (lo >= 0 && b[lo] == null) {
            lo--;
         }

         while (hi < SLICES && b[hi] == null) {
            hi++;
         }

         if (lo < 0 && hi >= SLICES) {
            full[i] = new float[]{-1.0F, 1.0F, -1.0F, 1.0F};
         } else if (lo < 0 || hi >= SLICES) {
            full[i] = b[lo < 0 ? hi : lo];
         } else {
            float f = hi == lo ? 0.0F : (float)(i - lo) / (hi - lo);
            full[i] = new float[4];

            for (int c = 0; c < 4; c++) {
               full[i][c] = mix(b[lo][c], b[hi][c], f);
            }
         }
      }

      for (int pass = 0; pass < 2; pass++) {
         float[][] next = new float[SLICES][4];

         for (int i = 0; i < SLICES; i++) {
            for (int c = 0; c < 4; c++) {
               next[i][c] = (full[Math.max(0, i - 1)][c] + 2.0F * full[i][c] + full[Math.min(SLICES - 1, i + 1)][c]) / 4.0F;
            }
         }

         full = next;
      }

      float girth = 0.0F;

      for (int i = 0; i < SLICES; i++) {
         k.cx[i] = (full[i][0] + full[i][1]) / 2.0F;
         k.cz[i] = (full[i][2] + full[i][3]) / 2.0F;
         k.hx[i] = Math.max(1.0E-4F, (full[i][1] - full[i][0]) / 2.0F);
         k.hz[i] = Math.max(1.0E-4F, (full[i][3] - full[i][2]) / 2.0F);
         girth += 3.4F * (k.hx[i] + k.hz[i]);
      }

      k.girth = girth / SLICES;
   }

   private static float mix(float a, float b, float t) {
      return a + (b - a) * t;
   }

   private static float slice(float[] a, float t) {
      float f = Math.max(0.0F, Math.min(SLICES - 1.001F, t * SLICES - 0.5F));
      int i = (int)f;
      return mix(a[i], a[i + 1], f - i);
   }

   /** Texel column and row of a point on its group's strip; returns the part to read them from. {@code crest} says whether the armor has a top face. */
   Part locate(Group k, float x, float y, float z, ArmorWrap wrap, boolean crest, float[] out) {
      float dx = x - k.origin[0];
      float dy = y - k.origin[1];
      float dz = z - k.origin[2];
      float s = k.axis[0] * dx + k.axis[1] * dy + k.axis[2] * dz;
      float t = Math.max(0.0F, Math.min(1.0F, (s - k.min) / (k.max - k.min)));
      boolean ball = k.part == Part.HEAD;
      float a = (k.outer[0] * dx + k.outer[1] * dy + k.outer[2] * dz - (ball ? k.cx[SLICES / 2] : slice(k.cx, t))) / (ball ? max(k.hx) : slice(k.hx, t));
      float f = (k.front[0] * dx + k.front[1] * dy + k.front[2] * dz - (ball ? k.cz[SLICES / 2] : slice(k.cz, t))) / (ball ? max(k.hz) : slice(k.hz, t));
      if (ball) {
         float h = 1.0F - 2.0F * t;
         float side = Math.max(Math.abs(a), Math.abs(f));
         if (crest && h > side) {
            // Seen from above, with the front of the head at the bottom.
            out[0] = 4.0F - 3.999F * angle(a, h);
            out[1] = 4.0F + 3.999F * angle(f, h);
            return Part.CREST;
         }

         t = (1.0F - angle(h, Math.max(side, Math.abs(h)))) * 0.5F;
      }

      out[0] = column(a, f, wrap.depth, wrap.width);
      out[1] = this.row(k, s, t, wrap);
      return k.part;
   }

   private static float max(float[] v) {
      float m = 0.0F;

      for (float f : v) {
         m = Math.max(m, f);
      }

      return m;
   }

   private static float angle(float side, float ahead) {
      return Math.max(-1.0F, Math.min(1.0F, (float)(Math.atan2(side, ahead) * 4.0 / Math.PI)));
   }

   /** Unrolls the direction around a part: outer side back to front, front, inner side front to back, back. */
   private static float column(float a, float f, int d, int w) {
      float c;
      if (Math.abs(a) >= Math.abs(f)) {
         float t = angle(f, Math.abs(a));
         c = a >= 0.0F ? d * (t + 1.0F) * 0.5F : d + w + d * (1.0F - t) * 0.5F;
      } else {
         float t = angle(a, Math.abs(f));
         c = f >= 0.0F ? d + w * (1.0F - t) * 0.5F : 2 * d + w + w * (t + 1.0F) * 0.5F;
      }

      return Math.min(c, 2 * (d + w) - 0.001F);
   }

   private float row(Group k, float s, float t, ArmorWrap wrap) {
      if (wrap.waistRows > 0) {
         float hip = Float.isNaN(k.hip) ? k.min + (k.max - k.min) * 0.15F : k.hip;
         if (hip > k.min && s < hip) {
            return k.part == Part.LEG ? wrap.waistRows : Math.min(wrap.waistRows - 0.001F, (s - k.min) / (hip - k.min) * wrap.waistRows);
         }

         float from = Math.max(hip, k.min);
         float f = (s - from) / Math.max(1.0E-4F, k.max - from);
         return wrap.waistRows + spread(f, k.max - from, k.girth / wrap.perimeter(), wrap.rows - wrap.waistRows);
      }

      return spread(t, k.max - k.min, k.girth / wrap.perimeter(), wrap.rows);
   }

   /** Lays {@code rows} over a length once if the texels stay reasonably square, and mirrors them back and forth if it is much longer than that. */
   private static float spread(float t, float length, float texel, int rows) {
      float wanted = length / Math.max(1.0E-5F, texel) / MAX_STRETCH;
      float r = Math.max(0.0F, Math.min(1.0F, t)) * Math.max(rows, wanted);
      r %= 2.0F * rows;
      return Math.min(rows - 0.001F, r >= rows ? 2.0F * rows - r : r);
   }
}
