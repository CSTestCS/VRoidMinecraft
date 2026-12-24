package net.vroidmodel.client;

import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

public final class Cmd {
   private static final Cmd.Source CHAT = new Cmd.Source() {
      @Override
      public void sendFeedback(Component message) {
         Cmd.show(message);
      }

      @Override
      public void sendError(Component message) {
         Cmd.show(message.copy().withStyle(ChatFormatting.RED));
      }
   };

   private Cmd() {
   }

   private static void show(Component message) {
      Minecraft mc = Minecraft.getInstance();
      if (mc.player != null) {
         mc.player.sendSystemMessage(message);
      } else {
         VRoidModelClient.LOGGER.info("[vroidmodel] {}", message.getString());
      }
   }

   public static Cmd.Source src(CommandContext<Object> c) {
      return CHAT;
   }

   public static LiteralArgumentBuilder<Object> literal(String name) {
      return LiteralArgumentBuilder.literal(name);
   }

   public static <T> RequiredArgumentBuilder<Object, T> argument(String name, ArgumentType<T> type) {
      return RequiredArgumentBuilder.argument(name, type);
   }

   public interface Source {
      void sendFeedback(Component var1);

      void sendError(Component var1);
   }
}
