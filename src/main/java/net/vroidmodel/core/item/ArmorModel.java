package net.vroidmodel.core.item;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.Map.Entry;
import java.util.regex.Pattern;
import javax.imageio.ImageIO;
import net.vroidmodel.core.TexturedModel;
import net.vroidmodel.core.gltf.GltfModel;
import net.vroidmodel.core.vrm.VrmData;

public final class ArmorModel implements TexturedModel {
   public final String id;
   public final String fileName;
   public String label = "";
   public ArmorModel.Attachment attachment = ArmorModel.Attachment.SKINNED;
   public String bone = "head";
   public float[] offset = new float[]{0.0F, 0.0F, 0.0F};
   public float[] rotationDeg = new float[]{0.0F, 0.0F, 0.0F};
   public float[] scale = new float[]{1.0F, 1.0F, 1.0F};
   public ArmorModel.BindPose bindPose = ArmorModel.BindPose.AUTO;
   public boolean autoPhysics = true;
   public boolean stripVroidBody = true;
   public boolean dyeable = true;
   public boolean dyeGrayscale = true;
   private Object[] grayTextures = new Object[0];
   public final List<String> hideMeshes = new ArrayList<>();
   public final List<String> hideMaterials = new ArrayList<>();
   public final Map<String, String> boneMap = new HashMap<>();
   public final List<VrmData.SpringDef> springs = new ArrayList<>();
   public float[] tint = new float[]{1.0F, 1.0F, 1.0F, 1.0F};
   public String metallic;
   public boolean fitToAvatar = true;
   public boolean hideAvatarHair;
   public boolean keepHair;
   public float glow;
   public boolean glowDefined;
   public Float opacity;
   public GltfModel gltf;
   public VrmData vrm;
   private Object[] textures = new Object[0];
   private int trimMaterial = -2;
   private static final Pattern HAIR_WORD = Pattern.compile("(?<![a-z])hair(?!pin|clip|band|tie)");

   public Object[] grayTextureHandles() {
      return this.grayTextures;
   }

   public Object grayTextureForMaterial(int material) {
      int img = this.imageForMaterial(material);
      if (img >= 0 && img < this.grayTextures.length) {
         Object t = this.grayTextures[img];
         if (t == null && REQUESTER[0] != null) {
            REQUESTER[0].request(this, img, true);
         }

         return t;
      } else {
         return null;
      }
   }

   private ArmorModel(String fileName) {
      this.fileName = fileName.toLowerCase(Locale.ROOT);
      this.id = fileName.contains(".") ? fileName.substring(0, fileName.lastIndexOf(46)) : fileName;
   }

   @Override
   public GltfModel gltf() {
      return this.gltf;
   }

   @Override
   public Object[] textureHandles() {
      return this.textures;
   }

   @Override
   public String textureNamespace() {
      return "armor/" + this.label + "/" + this.id;
   }

   public static boolean isModelFile(String name) {
      String n = name.toLowerCase(Locale.ROOT);
      return n.endsWith(".vrm") || n.endsWith(".glb");
   }

   public static ArmorModel load(Path file, JsonObject settings) throws IOException {
      ArmorModel a = new ArmorModel(file.getFileName().toString());
      a.gltf = GltfModel.load(Files.readAllBytes(file));
      a.vrm = VrmData.read(a.gltf);
      a.textures = new Object[a.gltf.images.size()];
      a.grayTextures = new Object[a.gltf.images.size()];
      if (settings != null) {
         a.apply(settings);
      }

      return a;
   }

   public static ArmorModel fromBytes(String fileName, byte[] data, JsonObject settings) throws IOException {
      ArmorModel a = new ArmorModel(fileName);
      a.gltf = GltfModel.load(data);
      a.vrm = VrmData.read(a.gltf);
      a.textures = new Object[a.gltf.images.size()];
      a.grayTextures = new Object[a.gltf.images.size()];
      if (settings != null) {
         a.apply(settings);
      }

      return a;
   }

   private void apply(JsonObject o) {
      if (o.has("attachment")) {
         this.attachment = o.get("attachment").getAsString().equalsIgnoreCase("bone") ? ArmorModel.Attachment.BONE : ArmorModel.Attachment.SKINNED;
      }

      if (o.has("bone")) {
         this.bone = o.get("bone").getAsString();
         if (!o.has("attachment")) {
            this.attachment = ArmorModel.Attachment.BONE;
         }
      }

      if (o.has("offset")) {
         this.offset = vec(o.get("offset"), 0.0F);
      }

      if (o.has("rotation")) {
         this.rotationDeg = vec(o.get("rotation"), 0.0F);
      }

      if (o.has("scale")) {
         this.scale = vec(o.get("scale"), 1.0F);
      }

      if (o.has("bindPose")) {
         this.bindPose = o.get("bindPose").getAsString().equalsIgnoreCase("item") ? ArmorModel.BindPose.ITEM : ArmorModel.BindPose.AUTO;
      }

      if (o.has("autoPhysics")) {
         this.autoPhysics = o.get("autoPhysics").getAsBoolean();
      }

      if (o.has("keepVroidBody")) {
         this.stripVroidBody = !o.get("keepVroidBody").getAsBoolean();
      }

      if (o.has("dyeable")) {
         this.dyeable = o.get("dyeable").getAsBoolean();
      }

      if (o.has("dyeMode")) {
         this.dyeGrayscale = !o.get("dyeMode").getAsString().equalsIgnoreCase("multiply");
      }

      if (o.has("opacity")) {
         this.opacity = o.get("opacity").getAsFloat();
      }

      if (o.has("fit")) {
         this.fitToAvatar = o.get("fit").getAsBoolean();
      }

      if (o.has("hideHair")) {
         this.hideAvatarHair = o.get("hideHair").getAsBoolean();
      }

      if (o.has("keepHair")) {
         this.keepHair = o.get("keepHair").getAsBoolean();
      }

      if (o.has("glow")) {
         this.glow = glowValue(o.get("glow"));
         this.glowDefined = true;
      }

      if (o.has("metallic")) {
         JsonElement e = o.get("metallic");
         if (e.isJsonPrimitive() && e.getAsJsonPrimitive().isBoolean()) {
            this.metallic = e.getAsBoolean() ? null : "none";
         } else {
            this.metallic = e.getAsString().trim();
         }
      }

      if (o.has("tint")) {
         float[] t = GltfModel.floats(o.getAsJsonArray("tint"));
         System.arraycopy(t, 0, this.tint, 0, Math.min(4, t.length));
      }

      for (JsonElement e : GltfModel.arr(o, "hideAvatarMeshes")) {
         this.hideMeshes.add(e.getAsString().toLowerCase(Locale.ROOT));
      }

      for (JsonElement e : GltfModel.arr(o, "hideAvatarMaterials")) {
         this.hideMaterials.add(e.getAsString().toLowerCase(Locale.ROOT));
      }

      if (o.has("boneMap")) {
         for (Entry<String, JsonElement> e : o.getAsJsonObject("boneMap").entrySet()) {
            this.boneMap.put(e.getKey(), e.getValue().getAsString());
         }
      }
   }

   public static float glowValue(JsonElement e) {
      if (e == null || !e.isJsonPrimitive()) {
         return 0.0F;
      }

      if (e.getAsJsonPrimitive().isBoolean()) {
         return e.getAsBoolean() ? 1.0F : 0.0F;
      }

      try {
         return Math.max(0.0F, Math.min(1.0F, e.getAsFloat()));
      } catch (Exception ex) {
         return 0.0F;
      }
   }

   private static float[] vec(JsonElement e, float def) {
      if (e.isJsonPrimitive()) {
         float f = e.getAsFloat();
         return new float[]{f, f, f};
      } else {
         float[] f = GltfModel.floats(e.getAsJsonArray());
         float[] out = new float[]{def, def, def};
         System.arraycopy(f, 0, out, 0, Math.min(3, f.length));
         return out;
      }
   }

   public boolean hides(String meshOrNodeName, String materialName) {
      String m = meshOrNodeName.toLowerCase(Locale.ROOT);

      for (String h : this.hideMeshes) {
         if (m.contains(h)) {
            return true;
         }
      }

      String mat = materialName.toLowerCase(Locale.ROOT);

      for (String h : this.hideMaterials) {
         if (mat.contains(h)) {
            return true;
         }
      }

      return false;
   }

   public synchronized int dropUnusedImages() {
      if (!this.stripVroidBody) {
         return 0;
      }

      Set<Integer> usedImages = new HashSet<>();
      boolean anyKept = false;

      for (GltfModel.Mesh m : this.gltf.meshes) {
         for (GltfModel.Primitive p : m.primitives) {
            if (p.material >= 0 && p.material < this.gltf.materials.size()) {
               String mn = this.gltf.materials.get(p.material).name;
               if (!this.stripsPart(m.name, mn) && (this.keepHair || !isHair(m.name, null, mn))) {
                  anyKept = true;
                  int img = this.imageForMaterial(p.material);
                  if (img >= 0) {
                     usedImages.add(img);
                  }
               }
            } else {
               anyKept = true;
            }
         }
      }

      if (!anyKept) {
         return 0;
      }

      int n = 0;

      for (int i = 0; i < this.gltf.images.size(); i++) {
         if (!usedImages.contains(i) && this.gltf.images.get(i).data != null) {
            this.gltf.images.get(i).data = null;
            n++;
         }
      }

      return n;
   }

   public synchronized int trimFallbackMaterial() {
      if (this.trimMaterial != -2) {
         return this.trimMaterial;
      }

      Set<Integer> used = new TreeSet<>();

      for (GltfModel.Mesh m : this.gltf.meshes) {
         for (GltfModel.Primitive p : m.primitives) {
            if (p.material >= 0 && p.material < this.gltf.materials.size()) {
               String mn = this.gltf.materials.get(p.material).name;
               if ((!this.stripVroidBody || !this.stripsPart(m.name, mn)) && (this.keepHair || !isHair(m.name, null, mn))) {
                  used.add(p.material);
               }
            }
         }
      }

      int best = -1;
      float bestV = -1.0F;
      if (used.size() >= 2) {
         for (int i : used) {
            GltfModel.Material mat = this.gltf.materials.get(i);
            float[] c = new float[]{mat.baseColorFactor[0], mat.baseColorFactor[1], mat.baseColorFactor[2]};
            float[] avg = this.averageTextureColor(mat.baseColorTexture);
            if (avg != null) {
               c[0] *= avg[0];
               c[1] *= avg[1];
               c[2] *= avg[2];
            }

            float max = Math.max(c[0], Math.max(c[1], c[2]));
            float min = Math.min(c[0], Math.min(c[1], c[2]));
            float v = max - min + 0.15F * max;
            if (v > bestV) {
               bestV = v;
               best = i;
            }
         }
      }

      this.trimMaterial = best;
      return best;
   }

   private float[] averageTextureColor(int texture) {
      if (texture >= 0 && texture < this.gltf.textureSources.size()) {
         int img = this.gltf.textureSources.get(texture);
         if (img >= 0 && img < this.gltf.images.size() && this.gltf.images.get(img).data != null) {
            try {
               BufferedImage bi = ImageIO.read(new ByteArrayInputStream(this.gltf.images.get(img).data));
               if (bi == null) {
                  return null;
               }

               double r = 0.0;
               double g = 0.0;
               double b = 0.0;
               int n = 0;
               int step = Math.max(1, bi.getWidth() * bi.getHeight() / 65536);
               int[] px = bi.getRGB(0, 0, bi.getWidth(), bi.getHeight(), null, 0, bi.getWidth());

               for (int i = 0; i < px.length; i += step) {
                  int c = px[i];
                  if ((c >>> 24 & 0xFF) >= 32) {
                     r += c >> 16 & 0xFF;
                     g += c >> 8 & 0xFF;
                     b += c & 0xFF;
                     n++;
                  }
               }

               return n == 0 ? null : new float[]{(float)(r / n / 255.0), (float)(g / n / 255.0), (float)(b / n / 255.0)};
            } catch (Exception e) {
               return null;
            }
         } else {
            return null;
         }
      } else {
         return null;
      }
   }

   public static boolean isHair(String meshName, String nodeName, String materialName) {
      String mat = materialName == null ? "" : materialName.toLowerCase(Locale.ROOT).replace(" (instance)", "").trim();
      if (mat.endsWith("_cloth") || mat.contains("_cloth ") || mat.contains("accessory") || mat.contains("ornament")) {
         return false;
      } else {
         return !mat.endsWith("_hair") && !mat.contains("_hair ") && !mat.contains("hairback")
            ? HAIR_WORD.matcher(mat).find()
               || meshName != null && HAIR_WORD.matcher(meshName.toLowerCase(Locale.ROOT)).find() && !meshName.toLowerCase(Locale.ROOT).contains("accessor")
               || nodeName != null && HAIR_WORD.matcher(nodeName.toLowerCase(Locale.ROOT)).find() && !nodeName.toLowerCase(Locale.ROOT).contains("accessor")
            : true;
      }
   }

   public boolean stripsPart(String meshName, String materialName) {
      return !isVroidBodyPart(meshName, materialName) ? false : !this.keepHair || !isHair(meshName, null, materialName);
   }

   public static boolean isVroidBodyPart(String meshName, String materialName) {
      String mat = materialName.toLowerCase(Locale.ROOT).replace(" (instance)", "").trim();
      if (mat.endsWith("_skin") || mat.endsWith("_face") || mat.endsWith("_eye") || mat.endsWith("_hair")) {
         return true;
      }

      if (!mat.contains("_skin ") && !mat.contains("_face ") && !mat.contains("_eye ") && !mat.contains("_hair ")) {
         for (String k : new String[]{"eyewhite", "eyeiris", "eyehighlight", "faceeyeline", "faceeyelash", "facebrow", "facemouth", "hairback", "eyeextra"}) {
            if (mat.contains(k)) {
               return true;
            }
         }

         String mesh = meshName.toLowerCase(Locale.ROOT);
         return mat.isEmpty() && (mesh.equals("face") || mesh.equals("hair") || mesh.startsWith("hair0"));
      } else {
         return true;
      }
   }

   public enum Attachment {
      SKINNED,
      BONE;
   }

   public enum BindPose {
      AUTO,
      ITEM;
   }
}
