package net.vroidmodel.core.social;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class SocialState {
   public String name;
   public Map<String, Integer> affinity = new LinkedHashMap<>();
   public Map<String, String> known = new LinkedHashMap<>();
   public List<SocialState.Memory> memories = new ArrayList<>();
   public Map<String, Long> lastTalk = new LinkedHashMap<>();
   public static final int MAX_MEMORIES = 24;

   public int affinityOf(String id) {
      Integer v = this.affinity.get(id);
      return v == null ? 0 : v;
   }

   public int addAffinity(String id, int delta) {
      int v = Math.max(-100, Math.min(100, this.affinityOf(id) + delta));
      this.affinity.put(id, v);
      return v;
   }

   public void remember(SocialState.Memory m) {
      for (SocialState.Memory o : this.memories) {
         if (o.day == m.day && o.kind.equals(m.kind) && o.who.equals(m.who) && o.what.equals(m.what)) {
            return;
         }
      }

      this.memories.add(m);

      while (this.memories.size() > 24) {
         int drop = 0;

         for (int i = 0; i < this.memories.size(); i++) {
            if (!this.memories.get(i).kind.equals("friend_died")) {
               drop = i;
               break;
            }
         }

         this.memories.remove(drop);
      }
   }

   public SocialState.Memory latest(String... kinds) {
      for (int i = this.memories.size() - 1; i >= 0; i--) {
         SocialState.Memory m = this.memories.get(i);

         for (String k : kinds) {
            if (m.kind.equals(k)) {
               return m;
            }
         }
      }

      return null;
   }

   public void know(String id, String name) {
      if (id != null && !id.isEmpty()) {
         this.known.put(id, name == null ? "" : name);
      }
   }

   public static final class Memory {
      public long day;
      public String kind = "";
      public String who = "";
      public String whoName = "";
      public String what = "";
      public String where = "";

      public Memory() {
      }

      public Memory(long day, String kind, String who, String whoName, String what, String where) {
         this.day = day;
         this.kind = kind;
         this.who = who == null ? "" : who;
         this.whoName = whoName == null ? "" : whoName;
         this.what = what == null ? "" : what;
         this.where = where == null ? "" : where;
      }
   }
}
