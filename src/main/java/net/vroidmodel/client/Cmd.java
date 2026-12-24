package net.vroidmodel.client;

import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import java.util.concurrent.CompletableFuture;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.suggestions.SerializableCustomSuggestion;
import net.minecraft.commands.suggestions.SuggestionContext;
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

   /**
    * Minecraft only accepts suggestions through its own wrapper; a plain provider fails when a world is joined. These never leave the client,
    * so the network type is a dummy, but it must not be "ask the server": NeoForge would then run them without a suggestion context.
    */
   public static SuggestionProvider<Object> suggestions(SuggestionProvider<Object> provider) {
      return new ClientSuggestion(provider).toBrigadier();
   }

   private record ClientSuggestion(SuggestionProvider<Object> provider) implements SerializableCustomSuggestion {
      private static final SerializableCustomSuggestion.Type<ClientSuggestion> TYPE = SerializableCustomSuggestion.singletonType(
         new ClientSuggestion((context, builder) -> builder.buildFuture())
      );

      @Override
      @SuppressWarnings("unchecked")
      public CompletableFuture<Suggestions> generate(CommandContext<? extends SuggestionContext> context, SuggestionsBuilder builder)
         throws CommandSyntaxException {
         return this.provider.getSuggestions((CommandContext<Object>)(CommandContext<?>)context, builder);
      }

      @Override
      public SerializableCustomSuggestion.Type<ClientSuggestion> type() {
         return TYPE;
      }
   }

   public interface Source {
      void sendFeedback(Component var1);

      void sendError(Component var1);
   }
}
