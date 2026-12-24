package net.vroidmodel.core.item;

/**
 * What to paint onto a worn VRoid piece.
 *
 * @param slot  head, chest, legs or feet
 * @param armor the Minecraft armor layers, as {@code main;leggings}. Each side is a {@code +} separated stack of texture ids, bottom first,
 *              with an optional {@code #RRGGBB} tint. Null when the item has no known armor texture.
 * @param trim  the armor trim layers, as {@code main@palette;leggings@palette}, or null
 * @param paint whether the armor texture itself is painted on; when false only the trim is, and {@code armor} just says where it belongs
 */
public record ArmorSkin(String slot, String armor, String trim, boolean paint) {
   public boolean isEmpty() {
      return this.trim == null && (!this.paint || this.armor == null);
   }
}
