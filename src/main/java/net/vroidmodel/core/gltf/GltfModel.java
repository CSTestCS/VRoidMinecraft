package net.vroidmodel.core.gltf;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import net.vroidmodel.core.math.VMath;

public final class GltfModel {
   public JsonObject json;
   public final List<GltfModel.Node> nodes = new ArrayList<>();
   public final List<GltfModel.Mesh> meshes = new ArrayList<>();
   public final List<GltfModel.Skin> skins = new ArrayList<>();
   public final List<GltfModel.Material> materials = new ArrayList<>();
   public final List<GltfModel.Image> images = new ArrayList<>();
   public final List<Integer> textureSources = new ArrayList<>();
   public int[] sceneRoots = new int[0];
   private ByteBuffer bin;
   private final List<ByteBuffer> buffers = new ArrayList<>();

   public static GltfModel load(byte[] bytes) throws IOException {
      GltfModel m = new GltfModel();
      ByteBuffer bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
      if (bytes.length >= 12 && bb.getInt(0) == 1179937895) {
         int version = bb.getInt(4);
         if (version != 2) {
            throw new IOException("Unsupported GLB version " + version);
         }

         int total = Math.min(bb.getInt(8), bytes.length);
         int off = 12;
         String jsonText = null;

         while (off + 8 <= total) {
            int len = bb.getInt(off);
            int type = bb.getInt(off + 4);
            int start = off + 8;
            if (start + len > total) {
               throw new IOException("Truncated GLB chunk");
            }

            if (type == 1313821514) {
               jsonText = new String(bytes, start, len, StandardCharsets.UTF_8);
            } else if (type == 5130562) {
               m.bin = ByteBuffer.wrap(bytes, start, len).slice().order(ByteOrder.LITTLE_ENDIAN);
            }

            off = start + (len + 3 & -4);
         }

         if (jsonText == null) {
            throw new IOException("GLB has no JSON chunk");
         }

         m.json = JsonParser.parseString(jsonText.trim()).getAsJsonObject();
      } else {
         m.json = JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject();
      }

      m.parse();
      NormalSmoother.apply(m);
      return m;
   }

   private void parse() throws IOException {
      JsonArray bufs = arr(this.json, "buffers");

      for (int i = 0; i < bufs.size(); i++) {
         JsonObject b = bufs.get(i).getAsJsonObject();
         if (b.has("uri")) {
            String uri = b.get("uri").getAsString();
            if (!uri.startsWith("data:")) {
               throw new IOException("External buffer URIs are not supported (use .glb/.vrm): " + uri);
            }

            byte[] d = Base64.getDecoder().decode(uri.substring(uri.indexOf(44) + 1));
            this.buffers.add(ByteBuffer.wrap(d).order(ByteOrder.LITTLE_ENDIAN));
         } else {
            if (this.bin == null) {
               throw new IOException("Buffer " + i + " references missing GLB BIN chunk");
            }

            this.buffers.add(this.bin);
         }
      }

      JsonArray ns = arr(this.json, "nodes");

      for (int i = 0; i < ns.size(); i++) {
         JsonObject o = ns.get(i).getAsJsonObject();
         GltfModel.Node n = new GltfModel.Node();
         n.name = o.has("name") ? o.get("name").getAsString() : "node" + i;
         if (o.has("matrix")) {
            float[] mtx = floats(o.getAsJsonArray("matrix"));
            VMath.decompose(mtx, n.t, n.r, n.s);
         } else {
            if (o.has("translation")) {
               n.t = floats(o.getAsJsonArray("translation"));
            }

            if (o.has("rotation")) {
               n.r = floats(o.getAsJsonArray("rotation"));
            }

            if (o.has("scale")) {
               n.s = floats(o.getAsJsonArray("scale"));
            }
         }

         if (o.has("mesh")) {
            n.mesh = o.get("mesh").getAsInt();
         }

         if (o.has("skin")) {
            n.skin = o.get("skin").getAsInt();
         }

         if (o.has("children")) {
            n.children = ints(o.getAsJsonArray("children"));
         }

         if (o.has("weights")) {
            n.morphWeights = floats(o.getAsJsonArray("weights"));
         }

         this.nodes.add(n);
      }

      for (int i = 0; i < this.nodes.size(); i++) {
         for (int c : this.nodes.get(i).children) {
            if (c >= 0 && c < this.nodes.size()) {
               this.nodes.get(c).parent = i;
            }
         }
      }

      int sceneIdx = this.json.has("scene") ? this.json.get("scene").getAsInt() : 0;
      JsonArray scenes = arr(this.json, "scenes");
      if (scenes.size() > sceneIdx && scenes.get(sceneIdx).getAsJsonObject().has("nodes")) {
         this.sceneRoots = ints(scenes.get(sceneIdx).getAsJsonObject().getAsJsonArray("nodes"));
      } else {
         List<Integer> roots = new ArrayList<>();

         for (int i = 0; i < this.nodes.size(); i++) {
            if (this.nodes.get(i).parent < 0) {
               roots.add(i);
            }
         }

         this.sceneRoots = roots.stream().mapToInt(Integer::intValue).toArray();
      }

      JsonArray imgs = arr(this.json, "images");

      for (int i = 0; i < imgs.size(); i++) {
         JsonObject o = imgs.get(i).getAsJsonObject();
         GltfModel.Image img = new GltfModel.Image();
         img.name = o.has("name") ? o.get("name").getAsString() : "image" + i;
         if (o.has("mimeType")) {
            img.mimeType = o.get("mimeType").getAsString();
         }

         if (o.has("bufferView")) {
            img.data = this.bufferViewBytes(o.get("bufferView").getAsInt());
         } else if (o.has("uri") && o.get("uri").getAsString().startsWith("data:")) {
            String uri = o.get("uri").getAsString();
            img.data = Base64.getDecoder().decode(uri.substring(uri.indexOf(44) + 1));
            if (uri.startsWith("data:image/jpeg")) {
               img.mimeType = "image/jpeg";
            }
         }

         this.images.add(img);
      }

      JsonArray texs = arr(this.json, "textures");

      for (int i = 0; i < texs.size(); i++) {
         JsonObject o = texs.get(i).getAsJsonObject();
         this.textureSources.add(o.has("source") ? o.get("source").getAsInt() : -1);
      }

      JsonArray mats = arr(this.json, "materials");

      for (int i = 0; i < mats.size(); i++) {
         JsonObject o = mats.get(i).getAsJsonObject();
         GltfModel.Material mat = new GltfModel.Material();
         mat.name = o.has("name") ? o.get("name").getAsString() : "material" + i;
         if (o.has("pbrMetallicRoughness")) {
            JsonObject pbr = o.getAsJsonObject("pbrMetallicRoughness");
            if (pbr.has("baseColorTexture")) {
               mat.baseColorTexture = pbr.getAsJsonObject("baseColorTexture").get("index").getAsInt();
            }

            if (pbr.has("baseColorFactor")) {
               mat.baseColorFactor = floats(pbr.getAsJsonArray("baseColorFactor"));
            }
         }

         if (o.has("alphaMode")) {
            mat.alphaMode = o.get("alphaMode").getAsString();
         }

         if (o.has("alphaCutoff")) {
            mat.alphaCutoff = o.get("alphaCutoff").getAsFloat();
         }

         if (o.has("doubleSided")) {
            mat.doubleSided = o.get("doubleSided").getAsBoolean();
         }

         this.materials.add(mat);
      }

      JsonArray sks = arr(this.json, "skins");

      for (int i = 0; i < sks.size(); i++) {
         JsonObject o = sks.get(i).getAsJsonObject();
         GltfModel.Skin s = new GltfModel.Skin();
         s.name = o.has("name") ? o.get("name").getAsString() : "skin" + i;
         s.joints = ints(o.getAsJsonArray("joints"));
         if (o.has("inverseBindMatrices")) {
            s.inverseBindMatrices = this.readFloats(o.get("inverseBindMatrices").getAsInt());
         } else {
            s.inverseBindMatrices = new float[16 * s.joints.length];

            for (int j = 0; j < s.joints.length; j++) {
               int b = j * 16;
               s.inverseBindMatrices[b] = s.inverseBindMatrices[b + 5] = s.inverseBindMatrices[b + 10] = s.inverseBindMatrices[b + 15] = 1.0F;
            }
         }

         this.skins.add(s);
      }

      JsonArray ms = arr(this.json, "meshes");

      for (int i = 0; i < ms.size(); i++) {
         JsonObject o = ms.get(i).getAsJsonObject();
         GltfModel.Mesh mesh = new GltfModel.Mesh();
         mesh.name = o.has("name") ? o.get("name").getAsString() : "mesh" + i;
         if (o.has("weights")) {
            mesh.defaultWeights = floats(o.getAsJsonArray("weights"));
         }

         for (JsonElement pe : arr(o, "primitives")) {
            JsonObject p = pe.getAsJsonObject();
            int mode = p.has("mode") ? p.get("mode").getAsInt() : 4;
            if (mode == 4 || mode == 5) {
               JsonObject attrs = p.getAsJsonObject("attributes");
               if (attrs != null && attrs.has("POSITION")) {
                  GltfModel.Primitive prim = new GltfModel.Primitive();
                  prim.positions = this.readFloats(attrs.get("POSITION").getAsInt());
                  prim.vertexCount = prim.positions.length / 3;
                  prim.normals = attrs.has("NORMAL") ? this.readFloats(attrs.get("NORMAL").getAsInt()) : null;
                  prim.uvs = attrs.has("TEXCOORD_0") ? this.readFloats(attrs.get("TEXCOORD_0").getAsInt()) : new float[prim.vertexCount * 2];
                  if (attrs.has("JOINTS_0") && attrs.has("WEIGHTS_0")) {
                     prim.joints = this.readInts(attrs.get("JOINTS_0").getAsInt());
                     prim.weights = this.readFloats(attrs.get("WEIGHTS_0").getAsInt());
                     normalizeWeights(prim.weights);
                  }

                  int[] idx;
                  if (p.has("indices")) {
                     idx = this.readInts(p.get("indices").getAsInt());
                  } else {
                     idx = new int[prim.vertexCount];
                     int k = 0;

                     while (k < idx.length) {
                        idx[k] = k++;
                     }
                  }

                  if (mode == 5) {
                     idx = stripToList(idx);
                  }

                  prim.indices = idx;
                  if (p.has("material")) {
                     prim.material = p.get("material").getAsInt();
                  }

                  if (p.has("targets")) {
                     for (JsonElement te : p.getAsJsonArray("targets")) {
                        JsonObject t = te.getAsJsonObject();
                        prim.targetPositions.add(t.has("POSITION") ? this.readFloats(t.get("POSITION").getAsInt()) : null);
                        prim.targetNormals.add(t.has("NORMAL") ? this.readFloats(t.get("NORMAL").getAsInt()) : null);
                     }
                  }

                  if (prim.normals == null) {
                     prim.normals = generateNormals(prim.positions, prim.indices);
                  }

                  mesh.primitives.add(prim);
               }
            }
         }

         this.meshes.add(mesh);
      }
   }

   private static int componentCount(String type) {
      return switch (type) {
         case "SCALAR" -> 1;
         case "VEC2" -> 2;
         case "VEC3" -> 3;
         case "VEC4" -> 4;
         case "MAT2" -> 4;
         case "MAT3" -> 9;
         case "MAT4" -> 16;
         default -> throw new IllegalArgumentException("Bad accessor type " + type);
      };
   }

   private static int componentSize(int ct) {
      return switch (ct) {
         case 5120, 5121 -> 1;
         case 5122, 5123 -> 2;
         default -> throw new IllegalArgumentException("Bad componentType " + ct);
         case 5125, 5126 -> 4;
      };
   }

   private byte[] bufferViewBytes(int view) {
      JsonObject bv = arr(this.json, "bufferViews").get(view).getAsJsonObject();
      ByteBuffer buf = this.buffers.get(bv.get("buffer").getAsInt());
      int off = bv.has("byteOffset") ? bv.get("byteOffset").getAsInt() : 0;
      int len = bv.get("byteLength").getAsInt();
      byte[] out = new byte[len];
      ByteBuffer dup = buf.duplicate();
      dup.position(off);
      dup.get(out);
      return out;
   }

   private static float readComponent(ByteBuffer buf, int pos, int ct, boolean normalized) {
      switch (ct) {
         case 5120: {
            byte v = buf.get(pos);
            return normalized ? Math.max(v / 127.0F, -1.0F) : v;
         }
         case 5121: {
            int v = buf.get(pos) & 255;
            return normalized ? v / 255.0F : v;
         }
         case 5122: {
            short v = buf.getShort(pos);
            return normalized ? Math.max(v / 32767.0F, -1.0F) : v;
         }
         case 5123: {
            int v = buf.getShort(pos) & '\uffff';
            return normalized ? v / 65535.0F : v;
         }
         case 5124:
         default:
            throw new IllegalArgumentException("componentType " + ct);
         case 5125:
            return (float)(buf.getInt(pos) & 4294967295L);
         case 5126:
            return buf.getFloat(pos);
      }
   }

   private static int readIntComponent(ByteBuffer buf, int pos, int ct) {
      return switch (ct) {
         case 5120 -> buf.get(pos);
         case 5121 -> buf.get(pos) & 0xFF;
         case 5122 -> buf.getShort(pos);
         case 5123 -> buf.getShort(pos) & 65535;
         default -> throw new IllegalArgumentException("componentType " + ct);
         case 5125 -> buf.getInt(pos);
         case 5126 -> (int)buf.getFloat(pos);
      };
   }

   public float[] readFloats(int accessor) {
      JsonObject a = arr(this.json, "accessors").get(accessor).getAsJsonObject();
      int count = a.get("count").getAsInt();
      int nc = componentCount(a.get("type").getAsString());
      int ct = a.get("componentType").getAsInt();
      boolean norm = a.has("normalized") && a.get("normalized").getAsBoolean();
      float[] out = new float[count * nc];
      if (a.has("bufferView")) {
         JsonObject bv = arr(this.json, "bufferViews").get(a.get("bufferView").getAsInt()).getAsJsonObject();
         ByteBuffer buf = this.buffers.get(bv.get("buffer").getAsInt());
         int base = (bv.has("byteOffset") ? bv.get("byteOffset").getAsInt() : 0) + (a.has("byteOffset") ? a.get("byteOffset").getAsInt() : 0);
         int cs = componentSize(ct);
         int stride = bv.has("byteStride") ? bv.get("byteStride").getAsInt() : cs * nc;

         for (int i = 0; i < count; i++) {
            for (int c = 0; c < nc; c++) {
               out[i * nc + c] = readComponent(buf, base + i * stride + c * cs, ct, norm);
            }
         }
      }

      if (a.has("sparse")) {
         this.applySparse(a.getAsJsonObject("sparse"), out, nc, ct, norm);
      }

      return out;
   }

   public int[] readInts(int accessor) {
      JsonObject a = arr(this.json, "accessors").get(accessor).getAsJsonObject();
      int count = a.get("count").getAsInt();
      int nc = componentCount(a.get("type").getAsString());
      int ct = a.get("componentType").getAsInt();
      int[] out = new int[count * nc];
      if (a.has("bufferView")) {
         JsonObject bv = arr(this.json, "bufferViews").get(a.get("bufferView").getAsInt()).getAsJsonObject();
         ByteBuffer buf = this.buffers.get(bv.get("buffer").getAsInt());
         int base = (bv.has("byteOffset") ? bv.get("byteOffset").getAsInt() : 0) + (a.has("byteOffset") ? a.get("byteOffset").getAsInt() : 0);
         int cs = componentSize(ct);
         int stride = bv.has("byteStride") ? bv.get("byteStride").getAsInt() : cs * nc;

         for (int i = 0; i < count; i++) {
            for (int c = 0; c < nc; c++) {
               out[i * nc + c] = readIntComponent(buf, base + i * stride + c * cs, ct);
            }
         }
      }

      if (a.has("sparse")) {
         float[] tmp = new float[out.length];

         for (int i = 0; i < out.length; i++) {
            tmp[i] = out[i];
         }

         this.applySparse(a.getAsJsonObject("sparse"), tmp, nc, ct, false);

         for (int i = 0; i < out.length; i++) {
            out[i] = (int)tmp[i];
         }
      }

      return out;
   }

   private void applySparse(JsonObject sp, float[] out, int nc, int ct, boolean norm) {
      int count = sp.get("count").getAsInt();
      JsonObject ind = sp.getAsJsonObject("indices");
      JsonObject val = sp.getAsJsonObject("values");
      JsonObject ibv = arr(this.json, "bufferViews").get(ind.get("bufferView").getAsInt()).getAsJsonObject();
      JsonObject vbv = arr(this.json, "bufferViews").get(val.get("bufferView").getAsInt()).getAsJsonObject();
      ByteBuffer ib = this.buffers.get(ibv.get("buffer").getAsInt());
      ByteBuffer vb = this.buffers.get(vbv.get("buffer").getAsInt());
      int ibase = (ibv.has("byteOffset") ? ibv.get("byteOffset").getAsInt() : 0) + (ind.has("byteOffset") ? ind.get("byteOffset").getAsInt() : 0);
      int vbase = (vbv.has("byteOffset") ? vbv.get("byteOffset").getAsInt() : 0) + (val.has("byteOffset") ? val.get("byteOffset").getAsInt() : 0);
      int ict = ind.get("componentType").getAsInt();
      int ics = componentSize(ict);
      int vcs = componentSize(ct);

      for (int i = 0; i < count; i++) {
         int target = readIntComponent(ib, ibase + i * ics, ict);

         for (int c = 0; c < nc; c++) {
            out[target * nc + c] = readComponent(vb, vbase + (i * nc + c) * vcs, ct, norm);
         }
      }
   }

   private static void normalizeWeights(float[] w) {
      for (int v = 0; v < w.length; v += 4) {
         float s = w[v] + w[v + 1] + w[v + 2] + w[v + 3];
         if (s > 1.0E-6F) {
            w[v] /= s;
            w[v + 1] = w[v + 1] / s;
            w[v + 2] = w[v + 2] / s;
            w[v + 3] = w[v + 3] / s;
         } else {
            w[v] = 1.0F;
         }
      }
   }

   private static int[] stripToList(int[] s) {
      if (s.length < 3) {
         return new int[0];
      }

      int[] out = new int[(s.length - 2) * 3];

      for (int i = 0; i < s.length - 2; i++) {
         if ((i & 1) == 0) {
            out[i * 3] = s[i];
            out[i * 3 + 1] = s[i + 1];
         } else {
            out[i * 3] = s[i + 1];
            out[i * 3 + 1] = s[i];
         }

         out[i * 3 + 2] = s[i + 2];
      }

      return out;
   }

   public static float[] generateNormals(float[] pos, int[] idx) {
      float[] n = new float[pos.length];

      for (int i = 0; i + 2 < idx.length; i += 3) {
         int a = idx[i] * 3;
         int b = idx[i + 1] * 3;
         int c = idx[i + 2] * 3;
         float ux = pos[b] - pos[a];
         float uy = pos[b + 1] - pos[a + 1];
         float uz = pos[b + 2] - pos[a + 2];
         float vx = pos[c] - pos[a];
         float vy = pos[c + 1] - pos[a + 1];
         float vz = pos[c + 2] - pos[a + 2];
         float nx = uy * vz - uz * vy;
         float ny = uz * vx - ux * vz;
         float nz = ux * vy - uy * vx;

         for (int k : new int[]{a, b, c}) {
            n[k] += nx;
            n[k + 1] = n[k + 1] + ny;
            n[k + 2] = n[k + 2] + nz;
         }
      }

      for (int i = 0; i < n.length; i += 3) {
         float l = (float)Math.sqrt(n[i] * n[i] + n[i + 1] * n[i + 1] + n[i + 2] * n[i + 2]);
         if (l > 1.0E-8F) {
            n[i] /= l;
            n[i + 1] = n[i + 1] / l;
            n[i + 2] = n[i + 2] / l;
         } else {
            n[i + 1] = 1.0F;
         }
      }

      return n;
   }

   public static JsonArray arr(JsonObject o, String key) {
      return o != null && o.has(key) && o.get(key).isJsonArray() ? o.getAsJsonArray(key) : new JsonArray();
   }

   public static float[] floats(JsonArray a) {
      float[] f = new float[a.size()];

      for (int i = 0; i < f.length; i++) {
         f[i] = a.get(i).getAsFloat();
      }

      return f;
   }

   public static int[] ints(JsonArray a) {
      int[] f = new int[a.size()];

      for (int i = 0; i < f.length; i++) {
         f[i] = a.get(i).getAsInt();
      }

      return f;
   }

   public JsonObject extension(String name) {
      JsonObject ext = this.json.has("extensions") ? this.json.getAsJsonObject("extensions") : null;
      return ext != null && ext.has(name) ? ext.getAsJsonObject(name) : null;
   }

   public int findNode(String name) {
      for (int i = 0; i < this.nodes.size(); i++) {
         if (this.nodes.get(i).name.equals(name)) {
            return i;
         }
      }

      return -1;
   }

   public static final class Image {
      /** Set once the image has been decoded; null until then or when nothing in it is see-through. */
      public volatile Coverage coverage;
      public byte[] data;
      public String mimeType = "image/png";
      public String name = "";
   }

   public static final class Material {
      public String name = "";
      public int baseColorTexture = -1;
      public float[] baseColorFactor = new float[]{1.0F, 1.0F, 1.0F, 1.0F};
      public String alphaMode = "OPAQUE";
      public float alphaCutoff = 0.5F;
      public boolean doubleSided;
   }

   public static final class Mesh {
      public String name = "";
      public List<GltfModel.Primitive> primitives = new ArrayList<>();
      public float[] defaultWeights = new float[0];
   }

   public static final class Node {
      public String name = "";
      public float[] t = new float[]{0.0F, 0.0F, 0.0F};
      public float[] r = new float[]{0.0F, 0.0F, 0.0F, 1.0F};
      public float[] s = new float[]{1.0F, 1.0F, 1.0F};
      public int mesh = -1;
      public int skin = -1;
      public int parent = -1;
      public int[] children = new int[0];
      public float[] morphWeights;
   }

   /** A coarse picture of where an image is see-through, for effects that can't sample it. */
   public static final class Coverage {
      private static final int N = 256;
      private final boolean[] solid = new boolean[N * N];

      public Coverage(int[] px, int w, int h) {
         for (int y = 0; y < N; y++) {
            for (int x = 0; x < N; x++) {
               this.solid[y * N + x] = px[(int)((y + 0.5F) * h / N) * w + (int)((x + 0.5F) * w / N)] >>> 24 >= 64;
            }
         }
      }

      public boolean solid(float u, float v) {
         return this.solid[Math.floorMod((int)Math.floor(v * N), N) * N + Math.floorMod((int)Math.floor(u * N), N)];
      }
   }

   public static final class Primitive {
      public int vertexCount;
      public float[] positions;
      public float[] normals;
      public float[] uvs;
      public int[] joints;
      public float[] weights;
      public int[] indices;
      public int material = -1;
      public List<float[]> targetPositions = new ArrayList<>();
      public List<float[]> targetNormals = new ArrayList<>();
      public volatile int[] quads;
      public volatile int[][] targetVerts;
      public volatile byte[] skinCount;
      public volatile int[] skinStart;
      public volatile int[] skinJoint;
      public volatile float[] skinWeight;
      public volatile int skinNj = -1;
   }

   public static final class Skin {
      public String name = "";
      public int[] joints;
      public float[] inverseBindMatrices;
   }
}
