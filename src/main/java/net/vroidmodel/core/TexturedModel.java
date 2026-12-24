package net.vroidmodel.core;

import net.vroidmodel.core.gltf.GltfModel;

public interface TexturedModel {
   TexturedModel.Requester[] REQUESTER = new TexturedModel.Requester[1];

   GltfModel gltf();

   Object[] textureHandles();

   String textureNamespace();

   default int imageForMaterial(int material) {
      GltfModel g = this.gltf();
      if (material >= 0 && material < g.materials.size()) {
         int tex = g.materials.get(material).baseColorTexture;
         if (tex >= 0 && tex < g.textureSources.size()) {
            int img = g.textureSources.get(tex);
            return img >= 0 && img < g.images.size() && g.images.get(img).data != null ? img : -1;
         } else {
            return -1;
         }
      } else {
         return -1;
      }
   }

   default Object textureForMaterial(int material) {
      int img = this.imageForMaterial(material);
      if (img < 0) {
         return null;
      }

      Object[] h = this.textureHandles();
      Object t = img < h.length ? h[img] : null;
      if (t == null && REQUESTER[0] != null) {
         REQUESTER[0].request(this, img, false);
      }

      return t;
   }

   default boolean texturePending(int material) {
      int img = this.imageForMaterial(material);
      if (img < 0) {
         return false;
      }

      Object[] h = this.textureHandles();
      boolean pending = img < h.length && h[img] == null;
      if (pending && REQUESTER[0] != null) {
         REQUESTER[0].request(this, img, false);
      }

      return pending && REQUESTER[0] != null;
   }

   interface Requester {
      void request(TexturedModel var1, int var2, boolean var3);
   }
}
