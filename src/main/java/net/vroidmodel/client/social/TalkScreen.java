package net.vroidmodel.client.social;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.LivingEntity;
import net.vroidmodel.core.social.Persona;
import net.vroidmodel.core.social.SocialState;
import net.vroidmodel.core.social.Talk;

public final class TalkScreen extends Screen {
   private final LivingEntity who;
   private final List<TalkScreen.Entry> log = new ArrayList<>();
   private EditBox input;
   private int px;
   private int py;
   private int pw;
   private int ph;
   private static final String[][] BUTTONS = new String[][]{
      {"Hello", "greet"},
      {"How are you?", "howareyou"},
      {"About you", "self"},
      {"This place", "place"},
      {"The weather", "weather"},
      {"Memories", "memories"},
      {"Others", "others"},
      {"Compliment", "compliment"},
      {"Insult", "insult"},
      {"Goodbye", "bye"}
   };

   public TalkScreen(LivingEntity who) {
      super(Component.literal("Talk"));
      this.who = who;
      this.log.add(new TalkScreen.Entry(true, SocialEngine.greet(who)));
   }

   protected void init() {
      this.pw = Math.min(this.width - 16, 400);
      this.ph = Math.min(this.height - 16, 250);
      this.px = (this.width - this.pw) / 2;
      this.py = (this.height - this.ph) / 2;
      int cols = 5;
      int gap = 3;
      int bw = (this.pw - 12 - gap * (cols - 1)) / cols;
      int bh = 18;
      int by = this.py + this.ph - 6 - 20 - 6 - 2 * bh - gap;

      for (int i = 0; i < BUTTONS.length; i++) {
         String label = BUTTONS[i][0];
         String topic = BUTTONS[i][1];
         int bx = this.px + 6 + i % cols * (bw + gap);
         int yy = by + i / cols * (bh + gap);
         this.addRenderableWidget(Button.builder(Component.literal(label), b -> this.ask(label, topic, null)).bounds(bx, yy, bw, bh).build());
      }

      int iy = this.py + this.ph - 6 - 20;
      this.input = new EditBox(this.font, this.px + 6, iy, this.pw - 12 - 56, 20, Component.literal("Say something"));
      this.input.setMaxLength(160);
      this.input.setHint(Component.literal("Say something..."));
      this.addRenderableWidget(this.input);
      this.addRenderableWidget(Button.builder(Component.literal("Say"), b -> this.sayTyped()).bounds(this.px + this.pw - 6 - 52, iy, 52, 20).build());
      this.setInitialFocus(this.input);
   }

   private void ask(String said, String topic, String target) {
      if (!this.who.isAlive()) {
         this.log.add(new TalkScreen.Entry(true, "..."));
      } else {
         this.log.add(new TalkScreen.Entry(false, said));
         this.log.add(new TalkScreen.Entry(true, SocialEngine.talk(this.who, topic, target)));
         if (topic.equals("bye")) {
            this.onClose();
         }
      }
   }

   private void sayTyped() {
      String text = this.input.getValue().trim();
      if (!text.isEmpty()) {
         this.input.setValue("");
         Talk.Intent in = Talk.parse(text, SocialEngine.knownNames(this.who), SocialEngine.persona(this.who).name());
         this.ask(text, in.topic(), in.target());
      }
   }

   public boolean keyPressed(KeyEvent e) {
      if (e.isConfirmation() && this.input != null && this.input.isFocused()) {
         this.sayTyped();
         return true;
      } else {
         return super.keyPressed(e);
      }
   }

   public void tick() {
      Minecraft mc = Minecraft.getInstance();
      if (mc.player == null || !this.who.isAlive() || this.who.distanceToSqr(mc.player) > 144.0 || !SocialEngine.isFriendly(this.who)) {
         this.onClose();
      }
   }

   public void onClose() {
      SocialEngine.endTalk();
      super.onClose();
   }

   public void extractRenderState(GuiGraphicsExtractor g) {
      g.fill(this.px, this.py, this.px + this.pw, this.py + this.ph, -804253672);
      g.outline(this.px, this.py, this.pw, this.ph, -7701304);
      Persona p = SocialEngine.persona(this.who);
      SocialState s = SocialEngine.state(this.who);
      Minecraft mc = Minecraft.getInstance();
      int aff = mc.player != null ? s.affinityOf(mc.player.getUUID().toString()) : 0;
      g.text(this.font, Component.literal(p.name()), this.px + 8, this.py + 7, -8054);
      String sub = p.archetype().id + "  -  feeling " + SocialEngine.moodOf(this.who).id();
      g.text(this.font, sub, this.px + 8 + this.font.width(p.name()) + 8, this.py + 7, -4671288);
      int hearts = Math.round((aff + 100) / 20.0F);
      StringBuilder hb = new StringBuilder();

      for (int i = 0; i < 10; i++) {
         hb.append(i < hearts ? "❤" : "♡");
      }

      String rel = aff >= 30 ? "friend" : (aff <= -20 ? "dislikes you" : (aff == 0 ? "new" : "acquaintance"));
      g.text(this.font, hb + "  " + rel, this.px + 8, this.py + 19, aff <= -20 ? -6645080 : -38272);
      g.horizontalLine(this.px + 6, this.px + this.pw - 7, this.py + 31, 1627389951);
      int top = this.py + 35;
      int bottom = this.py + this.ph - 6 - 20 - 6 - 36 - 3 - 6;
      int textW = this.pw - 20;
      List<FormattedCharSequence> lines = new ArrayList<>();
      List<Integer> colors = new ArrayList<>();

      for (TalkScreen.Entry en : this.log) {
         String prefix = en.npc ? p.name() + ": " : "You: ";

         for (FormattedCharSequence l : this.font.split(FormattedText.of(prefix + en.text), textW)) {
            lines.add(l);
            colors.add(en.npc ? -1 : -6301441);
         }

         lines.add(FormattedCharSequence.EMPTY);
         colors.add(0);
      }

      int lh = 9 + 1;
      int maxLines = Math.max(1, (bottom - top) / lh);
      int start = Math.max(0, lines.size() - maxLines);
      int y = top;

      for (int i = start; i < lines.size(); y += lh) {
         g.text(this.font, lines.get(i), this.px + 10, y, colors.get(i));
         i++;
      }

      super.extractRenderState(g);
   }

   public boolean isPauseScreen() {
      return false;
   }

   private record Entry(boolean npc, String text) {
   }
}
