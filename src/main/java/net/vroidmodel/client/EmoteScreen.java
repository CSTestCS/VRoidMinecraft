package net.vroidmodel.client;

import java.util.List;
import java.util.Locale;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.vroidmodel.core.AvatarManager;
import net.vroidmodel.core.anim.EmoteSet;

public final class EmoteScreen extends Screen {
   private static final int COLS = 3;
   private static final int ROWS = 6;
   private static final int BW = 132;
   private static final int BH = 20;
   private static final int GAP = 4;
   private static final int LW = 20;
   private int page;
   private List<String> names;

   public EmoteScreen() {
      super(Component.literal("Emotes"));
   }

   protected void init() {
      this.names = EmotePlayer.available().names();
      int perPage = 18;
      int pages = Math.max(1, (this.names.size() + perPage - 1) / perPage);
      this.page = Math.max(0, Math.min(this.page, pages - 1));
      int gridW = 404;
      int x0 = (this.width - gridW) / 2;
      int y0 = Math.max(30, this.height / 2 - 72 - 10);

      for (int i = 0; i < perPage; i++) {
         int idx = this.page * perPage + i;
         if (idx >= this.names.size()) {
            break;
         }

         String n = this.names.get(idx);
         int cx = x0 + i % 3 * 136;
         int cy = y0 + i / 3 * 24;
         boolean playing = n.equalsIgnoreCase(EmotePlayer.current());
         this.addRenderableWidget(Button.builder(Component.literal((playing ? "> " : "") + n), b -> {
            EmotePlayer.play(n);
            this.onClose();
         }).bounds(cx, cy, 110, 20).build());
         EmoteSet.Emote em = EmotePlayer.available().get(n);
         boolean loop = em != null && EmotePlayer.loops(em);
         this.addRenderableWidget(
            Button.builder(loopLabel(loop), b -> {
                  toggleLoop(n);
                  this.rebuildWidgets();
               })
               .bounds(cx + 132 - 20, cy, 20, 20)
               .tooltip(
                  Tooltip.create(
                     Component.literal(loop ? "Loops: on (repeats until you move)\nClick to play once" : "Loops: off (plays once)\nClick to repeat")
                  )
               )
               .build()
         );
      }

      int by = y0 + 144 + 6;
      if (pages > 1) {
         this.addRenderableWidget(Button.builder(Component.literal("<"), b -> {
            this.page = (this.page - 1 + pages) % pages;
            this.rebuildWidgets();
         }).bounds(x0, by, 40, 20).build());
         this.addRenderableWidget(Button.builder(Component.literal(">"), b -> {
            this.page = (this.page + 1) % pages;
            this.rebuildWidgets();
         }).bounds(x0 + gridW - 40, by, 40, 20).build());
      }

      this.addRenderableWidget(Button.builder(Component.literal("Stop emote"), b -> {
         EmotePlayer.stop();
         this.onClose();
      }).bounds(this.width / 2 - 50, by, 100, 20).build());
   }

   private static Component loopLabel(boolean loop) {
      return Component.literal("↻").withStyle(loop ? ChatFormatting.GREEN : ChatFormatting.DARK_GRAY);
   }

   private static void toggleLoop(String name) {
      AvatarManager mgr = VRoidModelClient.manager();
      EmoteSet.Emote em = EmotePlayer.available().get(name);
      if (mgr != null && em != null) {
         boolean now = EmotePlayer.loops(em);
         String key = name.toLowerCase(Locale.ROOT);
         if (!now == em.loop()) {
            mgr.config().emoteLoop.remove(key);
         } else {
            mgr.config().emoteLoop.put(key, !now);
         }

         try {
            VRoidModelClient.saveConfig();
         } catch (RuntimeException var6) {
         }
      }
   }

   public void extractRenderState(GuiGraphicsExtractor g) {
      super.extractRenderState(g);
      int perPage = 18;
      int pages = Math.max(1, (this.names.size() + perPage - 1) / perPage);
      String title = this.names.isEmpty()
         ? "No emotes yet - put Mixamo .fbx files in config/vroidmodel/emotes/ and /vroid reload"
         : "Emotes" + (pages > 1 ? "  (" + (this.page + 1) + "/" + pages + ")" : "");
      g.centeredText(this.font, title, this.width / 2, 12, -1);
   }

   public boolean isPauseScreen() {
      return false;
   }
}
