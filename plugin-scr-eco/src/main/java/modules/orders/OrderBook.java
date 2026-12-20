import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import java.util.function.ToIntFunction;

final class OrderBook<T> {
   final Map<UUID, OrderBook.Entry<T>> entries = new LinkedHashMap<>();

   static <T> Comparator<OrderBook.Entry<T>> order(int var0) {
      Comparator<OrderBook.Entry<T>> var1 = switch (var0) {
         case 1 -> Comparator.comparing((OrderBook.Entry<T> var0x) -> var0x.total()).reversed();
         case 2 -> Comparator.comparingLong((OrderBook.Entry<T> var0x) -> var0x.listed()).reversed();
         default -> Comparator.comparing((OrderBook.Entry<T> var0x) -> var0x.price()).reversed();
      };
      return var1.thenComparing(var0x -> var0x.id());
   }

   Map<UUID, OrderBook.Entry<T>> snapshot() {
      return new LinkedHashMap<>(this.entries);
   }

   void restore(Map<UUID, OrderBook.Entry<T>> var1) {
      this.entries.clear();
      this.entries.putAll(var1);
   }

   long activeCount(UUID var1) {
      return this.entries.values().stream().filter(var1x -> var1x.owner.equals(var1) && var1x.status == OrderBook.Status.ACTIVE).count();
   }

   OrderBook.Entry<T> owned(UUID var1, UUID var2) {
      OrderBook.Entry<T> var3 = this.entries.get(var1);
      if (var3 != null && var3.owner.equals(var2)) {
         return var3;
      } else {
         throw new IllegalArgumentException("This order is no longer available.");
      }
   }

   void create(OrderBook.Entry<T> var1, int var2, Consumer<BigDecimal> var3) {
      if (this.entries.containsKey(var1.id)) {
         throw new IllegalStateException("Duplicate order ID: " + var1.id);
      }

      if (this.activeCount(var1.owner) >= var2) {
         throw new IllegalArgumentException("listing-limit");
      }

      var3.accept(var1.total());
      this.entries.put(var1.id, var1);
   }

   long deliver(UUID var1, long var2, List<OrderBook.Batch<T>> var4, BiConsumer<UUID, BigDecimal> var5, UUID var6, BiPredicate<T, T> var7, long var8) {
      OrderBook.Entry<T> var10 = this.entries.get(var1);
      if (var10 != null && var10.status == OrderBook.Status.ACTIVE && var2 < var10.expires) {
         long var11 = 0L;

         for (OrderBook.Batch<T> var14 : var4) {
            var11 = Math.addExact(var11, var14.count);
         }

         var11 = Math.min(var11, var10.remaining());
         if (var11 < 1L) {
            throw new IllegalArgumentException("You have no matching items to deliver.");
         }

         long var24 = var11;
         ArrayList<OrderBook.Batch<T>> var15 = new ArrayList<>(var10.items);

         for (OrderBook.Batch<T> var17 : var4) {
            if (var24 == 0L) {
               break;
            }

            long var18 = Math.min(var24, var17.count);
            boolean var20 = false;
            int var21 = 0;

            while (true) {
               if (var21 < var15.size()) {
                  OrderBook.Batch<T> var22 = var15.get(var21);
                  if (!var7.test(var22.item, var17.item)) {
                     var21++;
                     continue;
                  }

                  var15.set(var21, new OrderBook.Batch<>(var22.id, var22.item, Math.addExact(var22.count, var18)));
                  var20 = true;
               }

               if (!var20) {
                  var15.add(new OrderBook.Batch<>(UUID.randomUUID(), var17.item, var18));
               }

               var24 -= var18;
               break;
            }
         }

         long var25 = var10.delivered + var11;
         OrderBook.Status var26 = var25 == var10.requested ? OrderBook.Status.COMPLETE : OrderBook.Status.ACTIVE;
         var5.accept(var6, var10.price.multiply(BigDecimal.valueOf(var11)));
         this.entries.put(var1, var10.update(var25, var26 == OrderBook.Status.COMPLETE ? Math.addExact(var2, var8) : 0L, var26, var15));
         return var11;
      } else {
         throw new IllegalArgumentException("This order is no longer accepting items.");
      }
   }

   void close(UUID var1, UUID var2, long var3, long var5, OrderBook.Status var7, BiConsumer<UUID, BigDecimal> var8) {
      OrderBook.Entry<T> var9 = this.owned(var1, var2);
      if (var9.status != OrderBook.Status.ACTIVE) {
         throw new IllegalArgumentException("This order has already closed.");
      }

      var8.accept(var9.owner, var9.escrow());
      OrderBook.Entry<T> var10 = var9.update(var9.delivered, Math.addExact(var3, var5), var7, var9.items);
      if (var10.items.isEmpty()) {
         this.entries.remove(var1);
      } else {
         this.entries.put(var1, var10);
      }
   }

   boolean needsSweep(long var1) {
      return this.entries
         .values()
         .stream()
         .anyMatch(var2 -> var2.status == OrderBook.Status.ACTIVE ? var2.expires <= var1 : var2.deleteAt <= var1 || var2.items.isEmpty());
   }

   void sweep(long var1, long var3, BiConsumer<UUID, BigDecimal> var5) {
      for (OrderBook.Entry<T> var7 : new ArrayList<>(this.entries.values())) {
         if (var7.status == OrderBook.Status.ACTIVE && var7.expires <= var1) {
            this.close(var7.id, var7.owner, var7.expires, var3, OrderBook.Status.EXPIRED, var5);
         }

         OrderBook.Entry<T> var8 = this.entries.get(var7.id);
         if (var8 != null && var8.status != OrderBook.Status.ACTIVE && (var8.deleteAt <= var1 || var8.items.isEmpty())) {
            this.entries.remove(var7.id);
         }
      }
   }

   long pages(OrderBook.Entry<T> var1, ToIntFunction<T> var2) {
      long var3 = 0L;

      for (OrderBook.Batch<T> var6 : var1.items) {
         int var7 = Math.max(1, var2.applyAsInt(var6.item));
         var3 = Math.addExact(var3, (var6.count + var7 - 1L) / var7);
      }

      return Math.max(1L, (var3 + 44L) / 45L);
   }

   List<OrderBook.Portion<T>> page(OrderBook.Entry<T> var1, long var2, ToIntFunction<T> var4) {
      if (var2 < 0L) {
         return List.of();
      }

      long var5 = Math.multiplyExact(var2, 45);
      ArrayList<OrderBook.Portion<T>> var7 = new ArrayList<>();

      for (OrderBook.Batch<T> var9 : var1.items) {
         int var10 = Math.max(1, var4.applyAsInt(var9.item));
         long var11 = (var9.count + var10 - 1L) / var10;
         if (var5 >= var11) {
            var5 -= var11;
         } else {
            long var13 = var5;
            var5 = 0L;

            for (long var15 = var13; var15 < var11 && var7.size() < 45; var15++) {
               var7.add(new OrderBook.Portion<>(var9.id, var9.item, (int)Math.min(var10, var9.count - var15 * var10)));
            }

            if (var7.size() == 45) {
               break;
            }
         }
      }

      return List.copyOf(var7);
   }

   void take(UUID var1, UUID var2, List<OrderBook.Portion<T>> var3) {
      OrderBook.Entry<T> var4 = this.owned(var1, var2);
      HashMap<UUID, Long> var5 = new HashMap<>();

      for (OrderBook.Portion<T> var7 : var3) {
         if (var7.count <= 0) {
            throw new IllegalArgumentException("Invalid collection");
         }

         var5.merge(var7.batch, (long)var7.count, Math::addExact);
      }

      ArrayList<OrderBook.Batch<T>> var11 = new ArrayList<>();

      for (OrderBook.Batch<T> var8 : var4.items) {
         long var9 = var5.getOrDefault(var8.id, 0L);
         if (var9 > var8.count) {
            throw new IllegalArgumentException("These items have already been collected.");
         }

         var5.remove(var8.id);
         if (var9 < var8.count) {
            var11.add(new OrderBook.Batch<>(var8.id, var8.item, var8.count - var9));
         }
      }

      if (!var5.isEmpty()) {
         throw new IllegalArgumentException("These items have already been collected.");
      }

      if (var11.isEmpty() && var4.status != OrderBook.Status.ACTIVE) {
         this.entries.remove(var1);
      } else {
         this.entries.put(var1, var4.update(var4.delivered, var4.deleteAt, var4.status, var11));
      }
   }

   record Batch<T>(UUID id, T item, long count) {
      Batch(UUID id, T item, long count) {
         Objects.requireNonNull(id);
         Objects.requireNonNull(item);
         if (count <= 0L) {
            throw new IllegalArgumentException("Invalid collection count");
         }

         this.id = id;
         this.item = (T)item;
         this.count = count;
      }
   }

   record Entry<T>(
      UUID id,
      UUID owner,
      String ownerName,
      String material,
      Map<String, Integer> enchantments,
      long requested,
      long delivered,
      BigDecimal price,
      long listed,
      long expires,
      long deleteAt,
      OrderBook.Status status,
      List<OrderBook.Batch<T>> items
   ) {
      Entry(
         UUID id,
         UUID owner,
         String ownerName,
         String material,
         Map<String, Integer> enchantments,
         long requested,
         long delivered,
         BigDecimal price,
         long listed,
         long expires,
         long deleteAt,
         OrderBook.Status status,
         List<OrderBook.Batch<T>> items
      ) {
         items = List.copyOf(items);
         enchantments = Map.copyOf(enchantments);
         if (enchantments.values().stream().anyMatch(var0 -> var0 == null || var0 < 1)) {
            throw new IllegalArgumentException("Invalid order enchantments");
         }
         if (requested >= 1L && delivered >= 0L && delivered <= requested && price.signum() > 0 && price.scale() <= 2) {
            if (status != OrderBook.Status.ACTIVE || delivered != requested && deleteAt == 0L) {
               if (status == OrderBook.Status.COMPLETE && delivered != requested) {
                  throw new IllegalArgumentException("Invalid completed order");
               }

               if (expires > listed && listed >= 0L && deleteAt >= 0L && (status == OrderBook.Status.ACTIVE || deleteAt != 0L)) {
                  long var18 = 0L;
                  HashSet<UUID> var20 = new HashSet<>();

                  for (OrderBook.Batch<T> var22 : items) {
                     var18 = Math.addExact(var18, var22.count);
                     if (!var20.add(var22.id)) {
                        throw new IllegalArgumentException("Duplicate collection batch");
                     }
                  }

                  if (var18 > delivered) {
                     throw new IllegalArgumentException("Collection exceeds deliveries");
                  }

                  this.id = id;
                  this.owner = owner;
                  this.ownerName = ownerName;
                  this.material = material;
                  this.enchantments = enchantments;
                  this.requested = requested;
                  this.delivered = delivered;
                  this.price = price;
                  this.listed = listed;
                  this.expires = expires;
                  this.deleteAt = deleteAt;
                  this.status = status;
                  this.items = items;
               } else {
                  throw new IllegalArgumentException("Invalid order dates");
               }
            } else {
               throw new IllegalArgumentException("Invalid active order");
            }
         } else {
            throw new IllegalArgumentException("Invalid order");
         }
      }

      long remaining() {
         return this.requested - this.delivered;
      }

      BigDecimal total() {
         return this.price.multiply(BigDecimal.valueOf(this.requested));
      }

      BigDecimal escrow() {
         return this.status == OrderBook.Status.ACTIVE ? this.price.multiply(BigDecimal.valueOf(this.remaining())) : BigDecimal.ZERO;
      }

      OrderBook.Entry<T> update(long var1, long var3, OrderBook.Status var5, List<OrderBook.Batch<T>> var6) {
         return new OrderBook.Entry<>(
            this.id, this.owner, this.ownerName, this.material, this.enchantments, this.requested, var1, this.price, this.listed, this.expires, var3, var5, var6
         );
      }
   }

   record Portion<T>(UUID batch, T item, int count) {
   }

   enum Status {
      ACTIVE,
      COMPLETE,
      CANCELLED,
      EXPIRED;
   }
}
