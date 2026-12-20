import java.math.BigDecimal;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

final class AuctionBook<T> {
   final LinkedHashMap<UUID, AuctionBook.Entry<T>> entries = new LinkedHashMap<>();

   Map<UUID, AuctionBook.Entry<T>> snapshot() {
      return new LinkedHashMap<>(this.entries);
   }

   void restore(Map<UUID, AuctionBook.Entry<T>> var1) {
      this.entries.clear();
      this.entries.putAll(var1);
   }

   boolean needsSweep(long var1) {
      return this.entries.values().stream().anyMatch(var2 -> var2.active && var2.expires <= var1 || !var2.active && var2.collectUntil <= var1);
   }

   int sweep(long var1, long var3) {
      int var5 = 0;
      Iterator var6 = this.entries.entrySet().iterator();

      while (var6.hasNext()) {
         Map.Entry var7 = (Map.Entry)var6.next();
         AuctionBook.Entry var8 = (AuctionBook.Entry)var7.getValue();
         if (var8.active && var8.expires <= var1) {
            var8 = var8.returned(Math.addExact(var8.expires, var3));
            var7.setValue(var8);
         }

         if (!var8.active && var8.collectUntil <= var1) {
            var6.remove();
            var5++;
         }
      }

      return var5;
   }

   AuctionBook.Entry<T> active(UUID var1, long var2) {
      AuctionBook.Entry var4 = this.entries.get(var1);
      if (var4 != null && var4.active && var4.expires > var2) {
         return var4;
      } else {
         throw new IllegalArgumentException("unavailable");
      }
   }

   AuctionBook.Entry<T> buy(UUID var1, UUID var2, long var3, Consumer<AuctionBook.Entry<T>> var5) {
      AuctionBook.Entry var6 = this.active(var1, var3);
      if (var6.owner.equals(var2)) {
         throw new IllegalArgumentException("self-payment");
      }

      var5.accept(var6);
      this.entries.remove(var1);
      return var6;
   }

   long activeCount(UUID var1, long var2) {
      return this.entries.values().stream().filter(var3 -> var3.owner.equals(var1) && var3.active && var3.expires > var2).count();
   }

   void cancel(UUID var1, UUID var2, long var3, long var5) {
      AuctionBook.Entry var7 = this.active(var1, var3);
      if (!var7.owner.equals(var2)) {
         throw new IllegalArgumentException("not-owner");
      }

      this.entries.put(var1, var7.returned(Math.addExact(var3, var5)));
   }

   AuctionBook.Entry<T> claimable(UUID var1, UUID var2, long var3) {
      AuctionBook.Entry var5 = this.entries.get(var1);
      if (var5 != null && var5.owner.equals(var2) && !var5.active && var5.collectUntil > var3) {
         return var5;
      } else {
         throw new IllegalArgumentException("unavailable");
      }
   }

   static <T> Comparator<AuctionBook.Entry<T>> order(int var0) {
      Comparator var1 = switch (var0) {
         case 1 -> Comparator.<AuctionBook.Entry, BigDecimal>comparing(var0x -> var0x.price).reversed();
         case 2 -> Comparator.<AuctionBook.Entry>comparingLong(var0x -> var0x.listed).reversed();
         default -> Comparator.comparing(var0x -> var0x.price);
      };
      return var1.thenComparing(var0x -> var0x.id.toString());
   }

   record Entry<T>(UUID id, UUID owner, String ownerName, T item, BigDecimal price, long listed, long expires, long collectUntil, boolean active) {
      AuctionBook.Entry<T> returned(long var1) {
         return new AuctionBook.Entry<>(this.id, this.owner, this.ownerName, this.item, this.price, this.listed, this.expires, var1, false);
      }
   }
}
