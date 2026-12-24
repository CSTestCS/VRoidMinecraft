package net.vroidmodel.core;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import net.vroidmodel.core.gltf.GltfModel;
import net.vroidmodel.core.skeleton.Skeleton;
import net.vroidmodel.core.vrm.VrmData;

public final class AvatarModel implements TexturedModel {
   public final String name;
   public final GltfModel gltf;
   public final VrmData vrm;
   public final Skeleton skeletonTemplate;
   public final Map<Integer, float[]> bindMatrices = new HashMap<>();
   public final float height;
   private final Object[] textures;
   public float opacity = 1.0F;
   public float glow = 0.0F;
   public String metallic;
   public static final String DEFAULT_METAL = "#E6EBF0";

   private AvatarModel(String name, GltfModel gltf) {
      this.name = name;
      this.gltf = gltf;
      this.vrm = VrmData.read(gltf);
      this.skeletonTemplate = Skeleton.fromGltf(gltf);

      for (GltfModel.Skin s : gltf.skins) {
         for (int j = 0; j < s.joints.length; j++) {
            float[] m = new float[16];
            System.arraycopy(s.inverseBindMatrices, j * 16, m, 0, 16);
            this.bindMatrices.putIfAbsent(s.joints[j], m);
         }
      }

      this.height = measureHeight(gltf, this.skeletonTemplate);
      this.textures = new Object[gltf.images.size()];
   }

   public static AvatarModel load(Path file) throws IOException {
      return new AvatarModel(file.getFileName().toString(), GltfModel.load(Files.readAllBytes(file)));
   }

   public static AvatarModel load(String name, byte[] data) throws IOException {
      return new AvatarModel(name, GltfModel.load(data));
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
      return "avatar/" + this.name;
   }

   private static float measureHeight(GltfModel g, Skeleton skel) {
      float max = 0.0F;

      for (int n = 0; n < g.nodes.size(); n++) {
         GltfModel.Node node = g.nodes.get(n);
         if (node.mesh >= 0) {
            for (GltfModel.Primitive p : g.meshes.get(node.mesh).primitives) {
               for (int i = 1; i < p.positions.length; i += 3) {
                  max = Math.max(max, p.positions[i]);
               }
            }
         }
      }

      if (max <= 0.01F) {
         for (Skeleton.Bone b : skel.bones) {
            max = Math.max(max, b.restModel[13]);
         }
      }

      return max <= 0.01F ? 1.6F : max;
   }
}
