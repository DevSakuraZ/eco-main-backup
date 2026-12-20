import java.io.File;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.Map.Entry;
import java.util.logging.Level;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.DialogBase.DialogAfterAction;
import io.papermc.paper.registry.data.dialog.DialogRegistryEntry.Builder;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.input.TextDialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback.Options;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.Plugin;

public final class SakuraZRedeem extends SakuraZSuiteModule implements Listener {
   private static final Pattern CODE_PATTERN = Pattern.compile("[A-Za-z0-9_-]{3,32}");
   private static final Pattern AMOUNT_PATTERN = Pattern.compile("([0-9]+(?:\\.[0-9]{1,2})?)([KMBT]?)", 2);
   private static final Pattern LIMIT_TIME_PATTERN = Pattern.compile("([0-9]+)([dhms])", Pattern.CASE_INSENSITIVE);
   private static final int PAGE_SIZE = 45;
   private static final List<Integer> DEFAULT_PAGE_SLOTS = defaultSlots(45);
   private static final List<Integer> DEFAULT_ITEM_EDITOR_SLOTS = defaultSlots(45);
   private static final int MAX_CRATE_KEY_AMOUNT = 100000;
   private static final List<Integer> DEFAULT_CRATE_KEY_SLOTS = List.of(10, 11, 12, 13, 14, 15, 16);
   private static final String MANAGER_PERMISSION = "sakurazmanager.admin";
   private static final String MANAGERACCESS_PERMISSION = "manageraccess";
   private static final String CODE_ACCESS_PERMISSION = "code-access";
   private final Map<String, SakuraZRedeem.RedeemCode> codes = new LinkedHashMap<>();
   private File storeFile;

   private void openCrateKeyPicker(Player var1, String var2, int var3) {
      SakuraZRedeem.RedeemCode var4 = this.codes.get(var2);
      if (var4 == null) {
         this.send(var1, "not-found");
         this.openManager(var1);
      } else {
         List var5;
         try {
            var5 = this.loadCrateKeyOptions();
         } catch (RuntimeException var19) {
            this.getLogger().log(Level.SEVERE, "Could not load crate keys from SakuraZCrates.", var19);
            this.send(var1, "crate-key-unavailable");
            this.openRewardMenu(var1, var2);
            return;
         }

         if (var5.isEmpty()) {
            this.send(var1, "no-crate-keys");
            this.openRewardMenu(var1, var2);
         } else {
            int var6 = this.getConfig().getInt("gui.crate-key-picker.size", 27);
            if (var6 >= 27 && var6 <= 54 && var6 % 9 == 0) {
               List<Integer> var7 = this.getConfig().getIntegerList("gui.crate-key-picker.item-slots");
               if (var7.isEmpty()) {
                  var7 = DEFAULT_CRATE_KEY_SLOTS;
               }

               int var8 = this.getConfig().getInt("gui.crate-key-picker.previous.slot", 18);
               int var9 = this.getConfig().getInt("gui.crate-key-picker.back.slot", 22);
               int var10 = this.getConfig().getInt("gui.crate-key-picker.next.slot", 26);
               HashSet var11 = new HashSet();

               for (int var13 : var7) {
                  if (var13 < 0 || var13 >= var6 || !var11.add(var13)) {
                     throw new IllegalArgumentException("Invalid or duplicate Redeem crate-key item slot: " + var13);
                  }
               }

               for (int var22 : List.of(var8, var9, var10)) {
                  if (var22 < 0 || var22 >= var6 || !var11.add(var22)) {
                     throw new IllegalArgumentException("Invalid or duplicate Redeem crate-key control slot: " + var22);
                  }
               }

               int var21 = Math.max(1, (var5.size() + var7.size() - 1) / var7.size());
               int var23 = Math.max(0, Math.min(var3, var21 - 1));
               SakuraZRedeem.CrateKeyMenuHolder var14 = new SakuraZRedeem.CrateKeyMenuHolder(var1.getUniqueId(), var2, var23, var21, var8, var9, var10);
               var14.inventory = Bukkit.createInventory(var14, var6, this.component(this.text("gui.crate-key-picker.title", "&8Select Crate Key")));
               int var15 = var23 * var7.size();

               for (int var16 = var15; var16 < Math.min(var15 + var7.size(), var5.size()); var16++) {
                  int var17 = (Integer)var7.get(var16 - var15);
                  SakuraZRedeem.CrateKeyOption var18 = (SakuraZRedeem.CrateKeyOption)var5.get(var16);
                  var14.inventory.setItem(var17, this.crateKeyPickerItem(var18.displayItem(), var4.crateKeys.getOrDefault(var18.id(), 0)));
                  var14.keyIdsBySlot.put(var17, var18.id());
               }

               int var24 = var21;
               if (var23 > 0) {
                  this.setItem(
                     var14.inventory,
                     var8,
                     "gui.crate-key-picker.previous",
                     Material.ARROW,
                     "&ePrevious Page",
                     List.of("&7Page " + (var23 + 1) + " of " + var24)
                  );
               }

               this.setItem(var14.inventory, var9, "gui.crate-key-picker.back", Material.BARRIER, "&cBack", List.of("&7Return to Code Editor."));
               if (var23 + 1 < var21) {
                  this.setItem(
                     var14.inventory, var10, "gui.crate-key-picker.next", Material.ARROW, "&eNext Page", List.of("&7Page " + (var23 + 1) + " of " + var24)
                  );
               }

               var1.openInventory(var14.inventory);
            } else {
               throw new IllegalArgumentException("Redeem gui.crate-key-picker.size must be a multiple of 9 from 27 to 54.");
            }
         }
      }
   }

   private void promptCrateKeyAmount(Player var1, String var2, String var3) {
      SakuraZRedeem.RedeemCode var4 = this.codes.get(var2);
      if (var4 == null) {
         this.send(var1, "not-found");
         this.openManager(var1);
      } else {
         int var5 = var4.crateKeys.getOrDefault(var3, 0);
         this.suite
            .searchSignGui()
            .open(
               var1,
               Integer.toString(var5),
               this.getConfig().getStringList("gui.crate-key-amount-sign.lines"),
               this.text("messages.invalid-input", "&cInvalid input."),
               var5x -> {
                  Integer var6 = parseCrateKeyAmount(var5x);
                  if (var6 == null) {
                     this.send(var1, "invalid-crate-key-amount");
                     if (var1.isOnline()) {
                        this.promptCrateKeyAmount(var1, var2, var3);
                     }
                  } else {
                     Integer var7 = var4.crateKeys.get(var3);
                     if (var6 == 0) {
                        var4.crateKeys.remove(var3);
                     } else {
                        var4.crateKeys.put(var3, var6);
                     }

                     try {
                        this.saveCodes();
                        if (var6 == 0) {
                           this.send(var1, "crate-key-removed");
                        } else {
                           this.send(var1, "reward-saved", "%code%", var2);
                        }
                     } catch (IOException var9) {
                        if (var7 == null) {
                           var4.crateKeys.remove(var3);
                        } else {
                           var4.crateKeys.put(var3, var7);
                        }

                        this.getLogger().log(Level.SEVERE, "Could not save crate key reward for redeem code " + var2 + ".", var9);
                        this.send(var1, "save-failed");
                     }

                     if (var1.isOnline()) {
                        this.openRewardMenu(var1, var2);
                     }
                  }
               },
               () -> {
                  if (var1.isOnline()) {
                     this.openCrateKeyPicker(var1, var2, 0);
                  }
               }
            );
      }
   }

   public SakuraZRedeem(SakuraZSuite var1) {
      super(var1, "SakuraZRedeem");
   }

   @Override
   public void onEnable() {
      this.saveDefaultConfig();
      this.validateGuiSlotConfiguration();
      this.storeFile = new File(this.getDataFolder(), "codes.yml");
      this.loadCodes();
      PluginCommand var1 = this.getCommand("redeem");
      if (var1 == null) {
         throw new IllegalStateException("The redeem command is missing from plugin.yml.");
      }

      var1.setExecutor(this);
      this.getServer().getPluginManager().registerEvents(this, this.suite);
   }

   @Override
   void reloadModuleConfig() {
      super.reloadModuleConfig();
      this.validateGuiSlotConfiguration();
   }

   @Override
   public boolean onCommand(CommandSender var1, Command var2, String var3, String[] var4) {
      if (var1 instanceof Player var5) {
         if (var4.length != 1) {
            this.send(var5, "usage");
            return true;
         } else {
            String var6 = this.normalizeCode(var4[0]);
            if (var6 == null) {
               this.send(var5, "invalid-code");
               return true;
            } else {
               this.claim(var5, var6);
               return true;
            }
         }
      } else {
         this.send(var1, "player-only");
         return true;
      }
   }

   public void openManager(Player var1) {
      if (this.hasManagerAccess(var1)) {
         this.openCodeList(var1, 0);
      }
   }

   private void openCodeList(Player var1, int var2) {
      List var3 = this.codes.values().stream().sorted(Comparator.comparing(var0 -> var0.code)).toList();
      List var4 = this.configuredSlots("gui.codes.item-slots", DEFAULT_PAGE_SLOTS, 54);
      int var5 = this.configuredSlot("gui.codes.previous", 45, 54);
      int var6 = this.configuredSlot("gui.codes.create", 49, 54);
      int var7 = this.configuredSlot("gui.codes.back", 50, 54);
      int var8 = this.configuredSlot("gui.codes.next", 53, 54);
      validateGuiSlotLayout("gui.codes", 54, var4, List.of(var5, var6, var7, var8));
      int var9 = Math.max(1, (var3.size() + var4.size() - 1) / var4.size());
      int var10 = Math.max(0, Math.min(var2, var9 - 1));
      SakuraZRedeem.CodeListHolder var11 = new SakuraZRedeem.CodeListHolder(var10, var9, var5, var6, var7, var8);
      var11.inventory = Bukkit.createInventory(var11, 54, this.component(this.text("gui.codes.title", "&8Code Manager")));
      int var12 = var10 * var4.size();

      for (int var13 = 0; var13 < var4.size() && var12 + var13 < var3.size(); var13++) {
         int var14 = (Integer)var4.get(var13);
         SakuraZRedeem.RedeemCode var15 = (SakuraZRedeem.RedeemCode)var3.get(var12 + var13);
         String var16 = "gui.codes.item";
         Material var17 = !var15.items.isEmpty() ? var15.items.values().iterator().next().getType() : Material.PAPER;
         ItemStack var18 = this.createItem(
            var16,
            var17,
            this.text(var16 + ".name", "&e%code%").replace("%code%", var15.code),
            this.replace(
               this.textList(var16 + ".lore"), "code", var15.code, "reward", this.rewardName(var15), "claimed", Integer.toString(var15.claimedPlayers.size())
            )
         );
         var11.inventory.setItem(var14, var18);
         var11.codeBySlot.put(var14, var15.code);
      }

      this.setItem(var11.inventory, var5, "gui.codes.previous", Material.ARROW, "&ePrevious Page", List.of("&7Page " + (var10 + 1) + " of " + var9));
      this.setItem(var11.inventory, var6, "gui.codes.create", Material.EMERALD, "&aCreate Code", List.of("&7Create a code and choose its reward."));
      this.setItem(var11.inventory, var7, "gui.codes.back", Material.BARRIER, "&cBack", List.of("&7Return to the manager selector."));
      this.setItem(var11.inventory, var8, "gui.codes.next", Material.ARROW, "&eNext Page", List.of("&7Page " + (var10 + 1) + " of " + var9));
      var1.openInventory(var11.inventory);
   }

   private void openRewardMenu(Player var1, String var2) {
      SakuraZRedeem.RedeemCode var3 = this.codes.get(var2);
      if (var3 == null) {
         this.send(var1, "not-found");
         this.openManager(var1);
      } else {
         int var4 = this.configuredSlot("gui.reward.money", 10, 27);
         int var5 = this.configuredSlot("gui.reward.shard", 12, 27);
         int var6 = this.configuredSlot("gui.reward.candy", 14, 27);
         int var7 = this.configuredSlot("gui.reward.item", 16, 27);
         int var8 = this.configuredSlot("gui.reward.crate-key", 18, 27);
         int limitRedeemSlot = this.configuredSlot("gui.reward.limit-redeem", 20, 27);
         int limitTimeSlot = this.configuredSlot("gui.reward.limit-time", 24, 27);
         int var9 = this.configuredSlot("gui.reward.back", 22, 27);
         int var10 = this.configuredSlot("gui.reward.delete", 26, 27);
         List var11 = List.of(var4, var5, var6, var7);
         validateGuiSlotLayout("gui.reward", 27, var11, List.of(var8, limitRedeemSlot, limitTimeSlot, var9, var10));
         HashMap var12 = new HashMap();
         var12.put(var4, SakuraZRedeem.Reward.MONEY);
         var12.put(var5, SakuraZRedeem.Reward.SHARD);
         var12.put(var6, SakuraZRedeem.Reward.CANDY);
         var12.put(var7, SakuraZRedeem.Reward.ITEM);
         SakuraZRedeem.RewardHolder var13 = new SakuraZRedeem.RewardHolder(var2, var12, var8, limitRedeemSlot, limitTimeSlot, var9, var10);
         var13.inventory = Bukkit.createInventory(var13, 27, this.component(this.text("gui.reward.title", "&8Edit Code: %code%").replace("%code%", var2)));
         this.setLoreItem(
            var13.inventory,
            var4,
            "gui.reward.money",
            Material.GOLD_INGOT,
            "&6Money",
            List.of("&7Give a Money reward."),
            "money_amount",
            this.amountText(var3.money)
         );
         this.setLoreItem(
            var13.inventory,
            var5,
            "gui.reward.shard",
            Material.AMETHYST_SHARD,
            "&dShard",
            List.of("&7Give a Shard reward."),
            "shard_amount",
            this.amountText(var3.shards)
         );
         this.setLoreItem(
            var13.inventory,
            var6,
            "gui.reward.candy",
            Material.COOKIE,
            "&cCandy",
            List.of("&7Give a Candy reward."),
            "candy_amount",
            this.amountText(var3.candy)
         );
         this.setLoreItem(
            var13.inventory,
            var7,
            "gui.reward.item",
            Material.CHEST,
            "&eItem",
            List.of("&7Give the item in your main hand."),
            "item_amount",
            this.itemAmount(var3)
         );
         this.setLoreItem(
            var13.inventory,
            var8,
            "gui.reward.crate-key",
            Material.TRIPWIRE_HOOK,
            "&bCrate Key",
            List.of("&7Give an ExcellentCrates key."),
            "crate_key_amount",
            this.crateKeyAmount(var3),
            "crate_key_types",
            Integer.toString(var3.crateKeys.size())
         );
         this.setLoreItem(
            var13.inventory,
            limitRedeemSlot,
            "gui.reward.limit-redeem",
            Material.HOPPER,
            "&6Limit Redeem",
            List.of("&7Limit: {redeem_limit}", "&7Redeemed: {claimed}", "&eClick to change."),
            "redeem_limit",
            var3.redeemLimit == 0 ? this.text("gui.reward.limit-redeem.unlimited", "Unlimited") : Integer.toString(var3.redeemLimit),
            "claimed",
            Integer.toString(var3.claimedPlayers.size())
         );
         this.setLoreItem(
            var13.inventory,
            limitTimeSlot,
            "gui.reward.limit-time",
            Material.CLOCK,
            "&eLimit Time",
            List.of("&7Expires: {limit_time}", "&eClick to change."),
            "limit_time",
            this.limitTimeText(var3.expiresAt)
         );
         this.setItem(var13.inventory, var9, "gui.reward.back", Material.ARROW, "&eBack", List.of("&7Return to Code Manager."));
         this.setItem(var13.inventory, var10, "gui.reward.delete", Material.BARRIER, "&cDelete Code", List.of("&7Permanently remove this code."));
         var1.openInventory(var13.inventory);
      }
   }

   private void openItemEditor(Player var1, SakuraZRedeem.RedeemCode var2) {
      List var3 = this.configuredSlots("gui.item-editor.item-slots", DEFAULT_ITEM_EDITOR_SLOTS, 54);
      if (var3.size() != 45) {
         throw new IllegalStateException("gui.item-editor.item-slots must contain exactly 45 slots.");
      }

      int var4 = this.configuredSlot("gui.item-editor.back", 45, 54);
      int var5 = this.configuredSlot("gui.item-editor.save", 49, 54);
      int var6 = this.configuredSlot("gui.item-editor.clear", 53, 54);
      validateGuiSlotLayout("gui.item-editor", 54, var3, List.of(var4, var5, var6));
      HashMap var7 = new HashMap();

      for (int var8 = 0; var8 < var3.size(); var8++) {
         var7.put((Integer)var3.get(var8), var8);
      }

      SakuraZRedeem.ItemEditHolder var11 = new SakuraZRedeem.ItemEditHolder(var1.getUniqueId(), var2.code, var7, var4, var5, var6);
      var11.inventory = Bukkit.createInventory(
         var11, 54, this.component(this.text("gui.item-editor.title", "&8Edit Items: %code%").replace("%code%", var2.code))
      );
      long var9 = System.currentTimeMillis();
      var2.items.forEach((var4x, var5x) -> {
         if (var4x >= 0 && var4x < var3.size()) {
            var11.inventory.setItem((Integer)var3.get(var4x), ShardItems.prepareRedeemReward(var5x, var9));
         }
      });
      this.setItem(var11.inventory, var4, "gui.item-editor.back", Material.ARROW, "&eBack", List.of("&7Return to Code Editor."));
      this.setItem(var11.inventory, var5, "gui.item-editor.save", Material.LIME_DYE, "&aSave Items", List.of("&7Save these items as the reward."));
      this.setItem(var11.inventory, var6, "gui.item-editor.clear", Material.BARRIER, "&cClear Items", List.of("&7Remove all item reward contents."));
      var1.openInventory(var11.inventory);
   }

   private void openDeleteConfirmation(Player var1, String var2) {
      int var3 = this.configuredSlot("gui.delete.confirm", 11, 27);
      int var4 = this.configuredSlot("gui.delete.cancel", 15, 27);
      validateGuiSlotLayout("gui.delete", 27, List.of(var3, var4));
      SakuraZRedeem.DeleteHolder var5 = new SakuraZRedeem.DeleteHolder(var2, var3, var4);
      var5.inventory = Bukkit.createInventory(var5, 27, this.component(this.text("gui.delete.title", "&cDelete %code%").replace("%code%", var2)));
      this.setItem(var5.inventory, var3, "gui.delete.confirm", Material.LIME_DYE, "&aDelete", List.of("&7Permanently remove this code."));
      this.setItem(var5.inventory, var4, "gui.delete.cancel", Material.RED_DYE, "&cCancel", List.of("&7Keep this code."));
      var1.openInventory(var5.inventory);
   }

   private void beginCreate(Player var1) {
      var1.closeInventory();
      this.promptCode(var1);
   }

   private void promptCode(Player var1) {
      this.suite
         .searchSignGui()
         .open(var1, "", this.getConfig().getStringList("gui.code-sign.lines"), this.text("messages.invalid-input", "&cInvalid input."), var2 -> {
            if (var2 != null && !var2.isBlank()) {
               String var3 = this.normalizeCode(var2.strip());
               if (var3 == null) {
                  this.send(var1, "invalid-code");
                  if (var1.isOnline()) {
                     this.promptCode(var1);
                  }
               } else if (this.codes.containsKey(var3)) {
                  this.send(var1, "code-exists", "%code%", var3);
                  if (var1.isOnline()) {
                     this.promptCode(var1);
                  }
               } else if (var1.isOnline()) {
                  SakuraZRedeem.RedeemCode var4 = new SakuraZRedeem.RedeemCode(var3, null, null, null, Map.of(), Map.of(), Set.of(), 0, 0L);
                  this.codes.put(var3, var4);

                  try {
                     this.saveCodes();
                     this.send(var1, "code-created", "%code%", var3);
                     this.openManager(var1);
                  } catch (IOException var6) {
                     this.codes.remove(var3);
                     this.getLogger().log(Level.SEVERE, "Could not save redeem code " + var3 + ".", var6);
                     this.send(var1, "save-failed");
                  }
               }
            } else {
               if (var1.isOnline()) {
                  this.openManager(var1);
               }
            }
         }, () -> {
            if (var1.isOnline()) {
               this.openManager(var1);
            }
         });
   }

   private void promptAmount(Player var1, String var2, SakuraZRedeem.Reward var3) {
      SakuraZRedeem.RedeemCode var4 = this.codes.get(var2);
      if (var4 == null) {
         this.send(var1, "not-found");
         this.openManager(var1);
      } else {
         BigDecimal var5 = this.rewardAmount(var4, var3);
         String var6 = var5 != null ? var5.stripTrailingZeros().toPlainString() : "0";
         this.suite
            .searchSignGui()
            .open(var1, var6, this.getConfig().getStringList("gui.amount-sign.lines"), this.text("messages.invalid-input", "&cInvalid input."), var6x -> {
               BigDecimal var7 = this.parseAmount(var6x, var3);
               if (var7 == null) {
                  this.send(var1, "invalid-amount");
                  if (var1.isOnline()) {
                     this.promptAmount(var1, var2, var3);
                  }
               } else {
                  BigDecimal var8 = var7.signum() == 0 ? null : var7;
                  this.setRewardAmount(var4, var3, var8);

                  try {
                     this.saveCodes();
                     if (var8 == null) {
                        this.send(var1, "reward-removed", "%code%", var2);
                     } else {
                        this.send(var1, "reward-saved", "%code%", var2);
                     }
                  } catch (IOException var10) {
                     this.setRewardAmount(var4, var3, var5);
                     this.getLogger().log(Level.SEVERE, "Could not save redeem code " + var2 + ".", var10);
                     this.send(var1, "save-failed");
                  }

                  if (var1.isOnline()) {
                     this.openRewardMenu(var1, var2);
                  }
               }
            }, () -> {
               if (var1.isOnline()) {
                  this.openRewardMenu(var1, var2);
               }
            });
      }
   }

   private void promptCodeLimit(Player player, String code, SakuraZRedeem.CodeLimit setting) {
      SakuraZRedeem.RedeemCode redeemCode = this.codes.get(code);
      if (redeemCode == null) {
         this.send(player, "not-found");
         this.openManager(player);
         return;
      }

      String path = "gui.reward." + setting.path;
      String initial = setting == SakuraZRedeem.CodeLimit.REDEEM
         ? Integer.toString(redeemCode.redeemLimit)
         : (redeemCode.expiresAt <= System.currentTimeMillis() ? "LifeTime" : this.limitTimeText(redeemCode.expiresAt));
      if (!DialogClientSupport.supportsNativeDialogs(this.suite, player)) {
         player.closeInventory();
         this.suite
            .searchSignGui()
            .open(
               player,
               initial,
               this.getConfig().getStringList(path + ".sign-lines"),
               this.text("messages.invalid-input", "&cInvalid input."),
               value -> this.saveCodeLimit(player, code, setting, value),
               () -> {
                  if (player.isOnline()) {
                     this.openRewardMenu(player, code);
                  }
               }
            );
         return;
      }

      TextDialogInput input = DialogInput.text("value", this.component(this.text(path + ".dialog.input", setting.inputLabel)))
         .width(200)
         .initial(initial)
         .maxLength(setting == SakuraZRedeem.CodeLimit.REDEEM ? 10 : 24)
         .build();
      ActionButton saveButton = ActionButton.builder(this.component(this.text(path + ".dialog.save", "&aSave")))
         .action(
            DialogAction.customClick((response, audience) -> {
               if (audience instanceof Player target && target.getUniqueId().equals(player.getUniqueId())) {
                  String value = response.getText("value");
                  this.getServer().getScheduler().runTask(this.suite, () -> {
                     if (target.isOnline()) {
                        this.saveCodeLimit(target, code, setting, value);
                     }
                  });
               }
            }, (Options)Options.builder().uses(1).build())
         )
         .build();
      ActionButton cancelButton = ActionButton.builder(this.component(this.text(path + ".dialog.cancel", "&cCancel")))
         .action(
            DialogAction.customClick((response, audience) -> {
               if (audience instanceof Player target && target.getUniqueId().equals(player.getUniqueId())) {
                  this.getServer().getScheduler().runTask(this.suite, () -> {
                     if (target.isOnline()) {
                        this.openRewardMenu(target, code);
                     }
                  });
               }
            }, (Options)Options.builder().uses(1).build())
         )
         .build();
      Dialog dialog = Dialog.create(
         builder -> ((Builder)builder.empty())
            .base(
               DialogBase.builder(this.component(this.text(path + ".dialog.title", setting.title)))
                  .inputs(List.of(input))
                  .canCloseWithEscape(true)
                  .afterAction(DialogAfterAction.CLOSE)
                  .build()
            )
            .type(DialogType.confirmation(saveButton, cancelButton))
      );
      player.closeInventory();
      player.showDialog(dialog);
   }

   private void saveCodeLimit(Player player, String code, SakuraZRedeem.CodeLimit setting, String input) {
      SakuraZRedeem.RedeemCode redeemCode = this.codes.get(code);
      if (redeemCode == null) {
         this.send(player, "not-found");
         this.openManager(player);
         return;
      }

      String value = input == null ? "" : input.strip();
      int previousRedeemLimit = redeemCode.redeemLimit;
      long previousExpiresAt = redeemCode.expiresAt;
      if (setting == SakuraZRedeem.CodeLimit.REDEEM) {
         Integer limit = parseRedeemLimit(value);
         if (limit == null) {
            this.send(player, "invalid-redeem-limit");
            if (player.isOnline()) {
               this.promptCodeLimit(player, code, setting);
            }
            return;
         }

         redeemCode.redeemLimit = limit;
      } else {
         Long expiresAt = parseLimitExpiry(value);
         if (expiresAt == null) {
            this.send(player, "invalid-limit-time");
            if (player.isOnline()) {
               this.promptCodeLimit(player, code, setting);
            }
            return;
         }

         redeemCode.expiresAt = expiresAt;
      }

      try {
         this.saveCodes();
         if (setting == SakuraZRedeem.CodeLimit.REDEEM) {
            this.send(player, "redeem-limit-saved", "%limit%", Integer.toString(redeemCode.redeemLimit));
         } else {
            this.send(player, "limit-time-saved", "%limit%", this.limitTimeText(redeemCode.expiresAt));
         }
      } catch (IOException exception) {
         redeemCode.redeemLimit = previousRedeemLimit;
         redeemCode.expiresAt = previousExpiresAt;
         this.getLogger().log(Level.SEVERE, "Could not save limits for redeem code " + code + ".", exception);
         this.send(player, "save-failed");
      }

      if (player.isOnline()) {
         this.openRewardMenu(player, code);
      }
   }

   private String limitTimeText(long expiresAt) {
      if (expiresAt == 0L) {
         return this.text("gui.reward.limit-time.lifetime", "LifeTime");
      }

      long remaining = expiresAt - System.currentTimeMillis();
      if (remaining <= 0L) {
         return this.text("gui.reward.limit-time.expired", "Expired");
      }

      long seconds = ceilDivide(remaining, 1000L);
      if (seconds >= 86400L) {
         return ceilDivide(seconds, 86400L) + "d";
      }
      if (seconds >= 3600L) {
         return ceilDivide(seconds, 3600L) + "h";
      }
      if (seconds >= 60L) {
         return ceilDivide(seconds, 60L) + "m";
      }
      return seconds + "s";
   }

   private static long ceilDivide(long value, long divisor) {
      return value / divisor + (value % divisor == 0L ? 0L : 1L);
   }

   private static Integer parseRedeemLimit(String value) {
      if (value == null || !value.matches("[0-9]{1,10}")) {
         return null;
      }

      try {
         return Integer.parseInt(value);
      } catch (NumberFormatException exception) {
         return null;
      }
   }

   private static Long parseLimitExpiry(String value) {
      if (value != null && value.equalsIgnoreCase("lifetime")) {
         return 0L;
      }

      if (value == null) {
         return null;
      }

      Matcher matcher = LIMIT_TIME_PATTERN.matcher(value);
      if (!matcher.matches()) {
         return null;
      }

      try {
         long amount = Long.parseLong(matcher.group(1));
         if (amount <= 0L) {
            return null;
         }

         long unitMillis = switch (matcher.group(2).toLowerCase(Locale.ROOT)) {
            case "d" -> 86400000L;
            case "h" -> 3600000L;
            case "m" -> 60000L;
            case "s" -> 1000L;
            default -> throw new IllegalArgumentException("Unsupported redeem time unit.");
         };
         return Math.addExact(System.currentTimeMillis(), Math.multiplyExact(amount, unitMillis));
      } catch (NumberFormatException | ArithmeticException exception) {
         return null;
      }
   }

   private void claim(Player var1, String var2) {
      SakuraZRedeem.RedeemCode var3 = this.codes.get(var2);
      if (var3 == null) {
         this.send(var1, "not-found");
      } else if (!this.hasReward(var3)) {
         this.send(var1, "not-configured");
      } else {
         UUID var4 = var1.getUniqueId();
         SakuraZRedeem.CrateKeyApi var5 = null;
         synchronized (var3) {
            if (var3.claimedPlayers.contains(var4)) {
               this.send(var1, "already-claimed");
               return;
            }

            if (var3.expiresAt > 0L && System.currentTimeMillis() >= var3.expiresAt) {
               this.send(var1, "code-expired");
               return;
            }

            if (var3.redeemLimit > 0 && var3.claimedPlayers.size() >= var3.redeemLimit) {
               this.send(var1, "redeem-limit-reached");
               return;
            }

            if (!var3.crateKeys.isEmpty()) {
               try {
                  var5 = this.resolveCrateKeyApi(var3.crateKeys.keySet());
               } catch (RuntimeException var15) {
                  this.getLogger().log(Level.SEVERE, "Could not resolve crate key rewards for redeem code " + var2 + ".", var15);
                  this.send(var1, "crate-key-unavailable");
                  return;
               }
            }

            ItemStack[] var7 = null;
            if (!var3.items.isEmpty()) {
               var7 = var1.getInventory().getStorageContents();
               long var8 = System.currentTimeMillis();

               for (ItemStack var11 : var3.items.values()) {
                  ItemStack var12 = ShardItems.prepareRedeemReward(var11, var8);
                  var7 = ShopInventory.fit(var7, var12, var12.getAmount());
                  if (var7 == null) {
                     break;
                  }
               }

               if (var7 == null) {
                  this.send(var1, "no-space");
                  return;
               }
            }

            var3.claimedPlayers.add(var4);

            try {
               this.saveCodes();
               this.grant(var1, var3, var7, var5);
            } catch (IOException | RuntimeException var16) {
               if (var16.getSuppressed().length == 0) {
                  var3.claimedPlayers.remove(var4);

                  try {
                     this.saveCodes();
                  } catch (IOException var14) {
                     var16.addSuppressed(var14);
                  }
               } else {
                  this.getLogger()
                     .severe("Redeem rollback was incomplete; preserving claim lock for " + var1.getName() + " (" + var4 + ") to prevent duplicate rewards.");
               }

               this.getLogger().log(Level.SEVERE, "Could not deliver redeem code " + var2 + " to " + var1.getName() + " (" + var4 + ").", var16);
               this.send(var1, "save-failed");
               return;
            }
         }

         this.sendRewardMessages(var1, var3, var5);
         this.send(var1, "claimed", "%code%", var2);
         this.showRedeemSuccess(var1, var2);
      }
   }

   private void showRedeemSuccess(Player var1, String var2) {
      String var3 = "effects.redeem-success.";
      String var4 = this.getConfig().getString(var3 + "title", "&#55FF55Redeem Complete!");
      String var5 = this.getConfig().getString(var3 + "subtitle", "&fYou redeemed {code}");
      int var6 = this.getConfig().getInt(var3 + "fade-in-ticks", 10);
      int var7 = this.getConfig().getInt(var3 + "stay-ticks", 50);
      int var8 = this.getConfig().getInt(var3 + "fade-out-ticks", 10);
      if (!var4.isBlank() || !var5.isBlank()) {
         if (var6 >= 0 && var7 >= 0 && var8 >= 0) {
            var4 = var4.replace("{code}", var2).replace("{player}", var1.getName());
            var5 = var5.replace("{code}", var2).replace("{player}", var1.getName());
            var1.sendTitle(CurrencyMessages.colors(var4), CurrencyMessages.colors(var5), var6, var7, var8);
         } else {
            this.getLogger().warning("Invalid redeem success title timings; expected non-negative tick values.");
         }
      }

      String var9 = this.getConfig().getString(var3 + "sound", "ui.toast.challenge_complete");
      if (var9 != null && !var9.isBlank()) {
         float var10 = (float)this.getConfig().getDouble(var3 + "volume", 1.0);
         float var11 = (float)this.getConfig().getDouble(var3 + "pitch", 1.0);
         if (Float.isFinite(var10) && !(var10 < 0.0F) && Float.isFinite(var11) && !(var11 <= 0.0F)) {
            try {
               var1.playSound(var1.getLocation(), var9, var10, var11);
            } catch (IllegalArgumentException var13) {
               this.getLogger().warning("Could not play redeem success sound '" + var9 + "': " + var13.getMessage());
            }
         } else {
            this.getLogger().warning("Invalid redeem success sound volume or pitch.");
         }
      }
   }

   private void grant(Player var1, SakuraZRedeem.RedeemCode var2, ItemStack[] var3, SakuraZRedeem.CrateKeyApi var4) throws IOException {
      if (!this.hasReward(var2)) {
         throw new IllegalStateException("Redeem code has no configured reward.");
      }

      UUID var5 = var1.getUniqueId();
      IceCurrencies var6 = this.suite.currencies();
      BigDecimal var7 = var6.managerBalance(var5, 0);
      BigDecimal var8 = var6.managerBalance(var5, 1);
      SakuraZChristmas var9 = null;
      long var10 = 0L;
      if (this.hasPositiveAmount(var2.candy)) {
         if (!(this.suite.module("SakuraZChristmas") instanceof SakuraZChristmas var13)) {
            throw new IllegalStateException("SakuraZChristmas is not available.");
         }

         var9 = var13;
         var10 = var9.getCandyBalance(var5);
      }

      ItemStack[] var26 = var3 == null ? null : var1.getInventory().getStorageContents();
      boolean var27 = false;
      boolean var14 = false;
      boolean var15 = false;
      ArrayList var16 = new ArrayList();

      try {
         if (this.hasPositiveAmount(var2.money) || this.hasPositiveAmount(var2.shards)) {
            var6.creditRedeemRewards(var5, var2.money == null ? BigDecimal.ZERO : var2.money, var2.shards == null ? BigDecimal.ZERO : var2.shards);
            var27 = true;
         }

         if (this.hasPositiveAmount(var2.candy)) {
            var9.addCandy(var5, var2.candy.longValueExact());
            var14 = true;
         }

         if (var3 != null) {
            long var28 = System.currentTimeMillis();

            for (int var31 = 0; var31 < var3.length; var31++) {
               var3[var31] = ShardItems.resumeRedeemReward(var3[var31], var28);
            }

            var15 = true;
            var1.getInventory().setStorageContents(var3);
         }

         if (var4 != null) {
            for (Entry var30 : var2.crateKeys.entrySet()) {
               Object var32 = this.invokeCrateApi(var4.addKey(), var4.balanceApi(), var1, var4.keys().get(var30.getKey()), var30.getValue());
               if (!Boolean.TRUE.equals(this.invokeCrateApi(var4.success(), var32))) {
                  throw new IllegalStateException("ExcellentCrates rejected key reward '" + (String)var30.getKey() + "'.");
               }

               var16.add(Map.entry((String)var30.getKey(), (Integer)var30.getValue()));
            }
         }
      } catch (IOException | RuntimeException var25) {
         Exception var17 = var25;

         for (int var18 = var16.size() - 1; var18 >= 0; var18--) {
            Entry var19 = (Entry)var16.get(var18);

            try {
               Object var20 = this.invokeCrateApi(var4.removeKey(), var4.balanceApi(), var1, var4.keys().get(var19.getKey()), var19.getValue());
               if (!Boolean.TRUE.equals(this.invokeCrateApi(var4.success(), var20))) {
                  throw new IllegalStateException("ExcellentCrates could not roll back key reward '" + (String)var19.getKey() + "'.");
               }
            } catch (RuntimeException var24) {
               var17.addSuppressed(var24);
            }
         }

         if (var15) {
            try {
               var1.getInventory().setStorageContents(var26);
            } catch (RuntimeException var23) {
               var17.addSuppressed(var23);
            }
         }

         if (var14) {
            try {
               var9.setCandyBalance(var5, var10);
            } catch (IOException | RuntimeException var22) {
               var17.addSuppressed(var22);
            }
         }

         if (var27) {
            try {
               var6.restoreRedeemBalances(var5, var7, var8);
            } catch (IOException | RuntimeException var21) {
               var17.addSuppressed(var21);
            }
         }

         if (var17 instanceof IOException exception) {
            throw exception;
         }
         throw (RuntimeException)var17;
      }
   }

   boolean grantShopKey(Player var1, String var2, int var3) {
      if (var3 >= 1 && var3 <= 100000) {
         SakuraZRedeem.CrateKeyServices var4 = this.crateKeyServices();
         Object var5 = this.resolveCrateKey(var4, var2);
         Object var6 = this.invokeCrateApi(var4.addKey(), var4.balanceApi(), var1, var5, var3);
         return Boolean.TRUE.equals(this.invokeCrateApi(var4.success(), var6));
      } else {
         throw new IllegalArgumentException("Invalid shop key amount.");
      }
   }

   void validateShopKey(String var1) {
      this.resolveCrateKey(this.crateKeyServices(), var1);
   }

   String shopKeyDisplayName(String var1) {
      SakuraZRedeem.CrateKeyServices var2 = this.crateKeyServices();
      Object var3 = this.resolveCrateKey(var2, var1);
      ItemStack var4 = this.crateKeyDisplayItem(var2, var3, var1)
         .orElseThrow(() -> new IllegalStateException("ExcellentCrates key '" + var1 + "' has no Display Item."));
      Component var5 = var4.getItemMeta().displayName();
      return var5 == null ? var4.getType().name() : LegacyComponentSerializer.legacySection().serialize(var5);
   }

   private Object resolveCrateKey(SakuraZRedeem.CrateKeyServices var1, String var2) {
      if (var2 != null && !var2.isBlank()) {
         Object var3;
         try {
            var3 = var1.identifierType().getConstructor(String.class).newInstance(var2);
         } catch (InvocationTargetException var5) {
            throw new IllegalArgumentException("Invalid ExcellentCrates key ID '" + var2 + "'.", var5.getCause());
         } catch (ReflectiveOperationException var6) {
            throw new IllegalStateException("Could not create an ExcellentCrates key identifier.", var6);
         }

         Object var4 = this.invokeCrateApi(var1.resolveKey(), var1.registry(), var3);
         if (var4 == null) {
            throw new IllegalArgumentException("ExcellentCrates has no key with ID '" + var2 + "'.");
         } else {
            return var4;
         }
      } else {
         throw new IllegalArgumentException("ExcellentCrates key ID cannot be blank.");
      }
   }

   private SakuraZRedeem.CrateKeyApi resolveCrateKeyApi(Set<String> var1) {
      SakuraZRedeem.CrateKeyServices var2 = this.crateKeyServices();
      LinkedHashMap var3 = new LinkedHashMap();
      LinkedHashMap var4 = new LinkedHashMap();

      for (String var6 : var1) {
         Object var7 = this.resolveCrateKey(var2, var6);
         var3.put(var6, var7);
         ItemStack var8 = this.crateKeyDisplayItem(var2, var7, var6)
            .orElseThrow(() -> new IllegalStateException("ExcellentCrates key '" + var6 + "' has no Display Item."));
         var4.put(var6, this.crateKeyDisplayName(var8));
      }

      return new SakuraZRedeem.CrateKeyApi(var2.balanceApi(), Map.copyOf(var3), Map.copyOf(var4), var2.addKey(), var2.removeKey(), var2.success());
   }

   private List<SakuraZRedeem.CrateKeyOption> loadCrateKeyOptions() {
      SakuraZRedeem.CrateKeyServices var1 = this.crateKeyServices();
      if (this.invokeCrateApi(var1.keyValues(), var1.registry()) instanceof Set var3) {
         ArrayList var4 = new ArrayList();

         for (Object var6 : var3) {
            Object var7 = this.invokeCrateApi(var1.getId(), var6);
            if (var7 == null) {
               throw new IllegalStateException("ExcellentCrates returned a key without an ID.");
            }

            String var8 = var7.toString().strip().toLowerCase(Locale.ROOT);
            if (var8.isBlank()) {
               throw new IllegalStateException("ExcellentCrates returned an empty key ID.");
            }

            ItemStack var9 = this.crateKeyDisplayItem(var1, var6, var8).orElse(null);
            if (var9 != null) {
               var4.add(new SakuraZRedeem.CrateKeyOption(var8, this.crateKeyDisplayName(var9), var9));
            }
         }

         var4.sort(
            Comparator.comparing(SakuraZRedeem.CrateKeyOption::displayName, String.CASE_INSENSITIVE_ORDER).thenComparing(SakuraZRedeem.CrateKeyOption::id)
         );
         return List.copyOf(var4);
      } else {
         throw new IllegalStateException("ExcellentCrates returned an invalid crate key list.");
      }
   }

   private Optional<ItemStack> crateKeyDisplayItem(SakuraZRedeem.CrateKeyServices var1, Object var2, String var3) {
      if (this.invokeCrateApi(var1.createDisplayItem(), var1.itemApi(), var2) instanceof Optional var5) {
         if (var5.isEmpty()) {
            this.getLogger().warning("Skipping ExcellentCrates key '" + var3 + "' because it has no Display Item.");
            return Optional.empty();
         } else if (var5.get() instanceof ItemStack var6 && !var6.getType().isAir()) {
            return Optional.of(var6.clone());
         } else {
            this.getLogger().warning("Skipping ExcellentCrates key '" + var3 + "' because its Display Item is invalid.");
            return Optional.empty();
         }
      } else {
         throw new IllegalStateException("ExcellentCrates returned an invalid Display Item for key '" + var3 + "'.");
      }
   }

   private String crateKeyDisplayName(ItemStack var1) {
      Component var2 = var1.getItemMeta().displayName();
      return var2 == null ? var1.getType().name() : PlainTextComponentSerializer.plainText().serialize(var2);
   }

   private SakuraZRedeem.CrateKeyServices crateKeyServices() {
      Plugin var1 = this.getServer().getPluginManager().getPlugin("SakuraZCrates");
      if (var1 == null) {
         var1 = this.getServer().getPluginManager().getPlugin("ExcellentCrates");
      }

      if (var1 != null && var1.isEnabled()) {
         ClassLoader var2 = var1.getClass().getClassLoader();

         try {
            Class var3 = Class.forName("su.nightexpress.excellentcrates.api.ExcellentCratesAPI", true, var2);
            Object var4 = this.getServer().getServicesManager().load(var3);
            if (var4 == null) {
               throw new IllegalStateException("ExcellentCrates API service is not registered.");
            } else if (this.invokeCrateApi(var3.getMethod("getKeysAPI"), var4) instanceof Optional var6 && !var6.isEmpty()) {
               Object var7 = var6.get();
               Class var8 = Class.forName("su.nightexpress.excellentcrates.api.key.KeysAPI", true, var2);
               Object var9 = this.invokeCrateApi(var8.getMethod("getRegistry"), var7);
               Class var10 = Class.forName("su.nightexpress.engine.id.Identifier", true, var2);
               Class var11 = Class.forName("su.nightexpress.excellentcrates.api.key.registry.KeyResolver", true, var2);
               Class var12 = Class.forName("su.nightexpress.engine.id.Identifiable", true, var2);
               Class var13 = Class.forName("su.nightexpress.excellentcrates.api.key.item.KeyItemAPI", true, var2);
               Class var14 = Class.forName("su.nightexpress.excellentcrates.api.key.CrateKey", true, var2);
               Class var15 = Class.forName("su.nightexpress.excellentcrates.api.key.balance.KeyBalanceAPI", true, var2);
               Class var16 = Class.forName("su.nightexpress.engine.action.ActionResult", true, var2);
               Object var17 = this.invokeCrateApi(var8.getMethod("getBalanceAPI"), var7);
               Object var18 = this.invokeCrateApi(var8.getMethod("getItemAPI"), var7);
               return new SakuraZRedeem.CrateKeyServices(
                  var9,
                  var17,
                  var18,
                  var10,
                  var11.getMethod("resolveKey", var10),
                  var11.getMethod("keyValues"),
                  var12.getMethod("getId"),
                  var13.getMethod("createDisplayItem", var14),
                  var15.getMethod("addKey", Player.class, var14, int.class),
                  var15.getMethod("removeKey", Player.class, var14, int.class),
                  var16.getMethod("success")
               );
            } else {
               throw new IllegalStateException("ExcellentCrates key module is unavailable.");
            }
         } catch (ReflectiveOperationException var19) {
            throw new IllegalStateException("ExcellentCrates key API is incompatible.", var19);
         }
      } else {
         throw new IllegalStateException("ExcellentCrates is unavailable.");
      }
   }

   private Object invokeCrateApi(Method var1, Object var2, Object... var3) {
      try {
         return var1.invoke(var2, var3);
      } catch (InvocationTargetException var5) {
         throw new IllegalStateException("ExcellentCrates key API call failed.", var5.getCause());
      } catch (ReflectiveOperationException var6) {
         throw new IllegalStateException("ExcellentCrates key API call failed.", var6);
      }
   }

   private void saveItemReward(Player var1, SakuraZRedeem.ItemEditHolder var2) {
      SakuraZRedeem.RedeemCode var3 = this.codes.get(var2.code);
      if (var3 == null) {
         this.send(var1, "not-found");
         this.openManager(var1);
      } else {
         LinkedHashMap var4 = new LinkedHashMap();

         for (Entry var6 : var2.storageSlotByGuiSlot.entrySet()) {
            ItemStack var7 = var2.inventory.getItem((Integer)var6.getKey());
            if (var7 != null && !var7.getType().isAir()) {
               var4.put((Integer)var6.getValue(), ShardItems.prepareRedeemReward(var7, System.currentTimeMillis()));
            }
         }

         Map var9 = var3.items;
         var3.items = var4;

         try {
            this.saveCodes();
            if (var4.isEmpty()) {
               this.send(var1, "items-removed", "%code%", var3.code);
            } else {
               this.send(var1, "items-saved", "%code%", var3.code);
            }

            this.openRewardMenu(var1, var3.code);
         } catch (IOException var8) {
            var3.items = var9;
            this.getLogger().log(Level.SEVERE, "Could not save item reward for redeem code " + var3.code + ".", var8);
            this.send(var1, "save-failed");
         }
      }
   }

   private BigDecimal rewardAmount(SakuraZRedeem.RedeemCode var1, SakuraZRedeem.Reward var2) {
      return switch (var2) {
         case MONEY -> var1.money;
         case SHARD -> var1.shards;
         case CANDY -> var1.candy;
         case ITEM -> null;
      };
   }

   private void setRewardAmount(SakuraZRedeem.RedeemCode var1, SakuraZRedeem.Reward var2, BigDecimal var3) {
      switch (var2) {
         case MONEY:
            var1.money = var3;
            break;
         case SHARD:
            var1.shards = var3;
            break;
         case CANDY:
            var1.candy = var3;
            break;
         case ITEM:
            throw new IllegalArgumentException("Item rewards use the item editor.");
      }
   }

   private boolean hasReward(SakuraZRedeem.RedeemCode var1) {
      return this.hasPositiveAmount(var1.money)
         || this.hasPositiveAmount(var1.shards)
         || this.hasPositiveAmount(var1.candy)
         || !var1.items.isEmpty()
         || !var1.crateKeys.isEmpty();
   }

   private Map<String, Integer> readCrateKeys(YamlConfiguration var1, String var2) {
      LinkedHashMap var3 = new LinkedHashMap();

      for (Map var5 : var1.getMapList(var2)) {
         Object var6 = var5.get("id");
         Object var7 = var5.get("amount");
         if (var6 instanceof String var8 && !var8.isBlank()) {
            String var13 = var8.strip().toLowerCase(Locale.ROOT);
            int var9;
            if (var7 instanceof Number var10) {
               long var11 = var10.longValue();
               if (var10.doubleValue() != var11) {
                  throw new IllegalArgumentException("Invalid crate key amount.");
               }

               var9 = Math.toIntExact(var11);
            } else {
               var9 = Integer.parseInt(String.valueOf(var7));
            }

            if (var9 >= 0 && var9 <= 100000) {
               if (var9 != 0 && var3.putIfAbsent(var13, var9) != null) {
                  throw new IllegalArgumentException("Duplicate crate key ID: " + var13);
               }
               continue;
            }

            throw new IllegalArgumentException("Crate key amount is outside the allowed range.");
         }

         throw new IllegalArgumentException("Invalid crate key ID.");
      }

      return var3;
   }

   private BigDecimal readAmount(YamlConfiguration var1, String var2) {
      String var3 = var1.getString(var2);
      return var3 == null ? null : new BigDecimal(var3);
   }

   private boolean invalidAmount(BigDecimal var1, boolean var2) {
      return var1 != null && (var1.signum() < 0 || (var2 ? var1.stripTrailingZeros().scale() > 0 : var1.scale() > 2));
   }

   private void sendRewardMessages(Player var1, SakuraZRedeem.RedeemCode var2, SakuraZRedeem.CrateKeyApi var3) {
      if (this.hasPositiveAmount(var2.money)) {
         this.send(var1, "received-money", "{amount}", var2.money.stripTrailingZeros().toPlainString());
      }

      if (this.hasPositiveAmount(var2.shards)) {
         this.send(var1, "received-shards", "{amount}", var2.shards.stripTrailingZeros().toPlainString());
      }

      if (this.hasPositiveAmount(var2.candy)) {
         this.send(var1, "received-candy", "{amount}", var2.candy.stripTrailingZeros().toPlainString());
      }

      for (ItemStack var5 : var2.items.values()) {
         this.send(var1, "received-item", "{amount}", Integer.toString(var5.getAmount()), "{item}", this.itemName(var5));
      }

      for (Entry var7 : var2.crateKeys.entrySet()) {
         this.send(var1, "received-crate-key", "{amount}", Integer.toString((Integer)var7.getValue()), "{key}", var3.displayNames().get(var7.getKey()));
      }
   }

   private String itemName(ItemStack var1) {
      Component var2 = var1.getItemMeta().displayName();
      if (var2 != null) {
         return PlainTextComponentSerializer.plainText().serialize(var2);
      }

      String var3 = var1.getType().name().toLowerCase(Locale.ROOT).replace('_', ' ');
      StringBuilder var4 = new StringBuilder();

      for (String var8 : var3.split(" ")) {
         if (!var4.isEmpty()) {
            var4.append(' ');
         }

         var4.append(Character.toUpperCase(var8.charAt(0))).append(var8.substring(1));
      }

      return var4.toString();
   }

   private BigDecimal parseAmount(String var1, SakuraZRedeem.Reward var2) {
      BigDecimal var3 = parseRewardAmount(var1, var2 != SakuraZRedeem.Reward.MONEY);
      if (var3 == null) {
         return null;
      }

      if (var2 == SakuraZRedeem.Reward.ITEM && var3.compareTo(BigDecimal.valueOf(64L)) > 0) {
         return null;
      }

      if (var2 != SakuraZRedeem.Reward.MONEY) {
         try {
            var3.longValueExact();
         } catch (ArithmeticException var5) {
            return null;
         }
      }

      return var3;
   }

   static BigDecimal parseRewardAmount(String var0, boolean var1) {
      if (var0 == null) {
         return null;
      }

      Matcher var2 = AMOUNT_PATTERN.matcher(var0.strip());
      if (!var2.matches()) {
         return null;
      }

      String var3 = var2.group(2).toUpperCase(Locale.ROOT);
      if (var1 && var3.isEmpty() && var2.group(1).contains(".")) {
         return null;
      }

      try {
         BigDecimal var4 = switch (var3) {
            case "K" -> BigDecimal.valueOf(1000L);
            case "M" -> BigDecimal.valueOf(1000000L);
            case "B" -> BigDecimal.valueOf(1000000000L);
            case "T" -> BigDecimal.valueOf(1000000000000L);
            default -> BigDecimal.ONE;
         };
         BigDecimal var8 = new BigDecimal(var2.group(1)).multiply(var4);
         return var1 && var8.stripTrailingZeros().scale() > 0 ? null : var8;
      } catch (NumberFormatException var7) {
         return null;
      }
   }

   static Integer parseCrateKeyAmount(String var0) {
      BigDecimal var1 = parseRewardAmount(var0, true);
      if (var1 == null) {
         return null;
      }

      try {
         int var2 = var1.intValueExact();
         return var2 >= 0 && var2 <= 100000 ? var2 : null;
      } catch (ArithmeticException var3) {
         return null;
      }
   }

   private String normalizeCode(String var1) {
      if (var1 == null) {
         return null;
      }

      String var2 = var1.strip();
      return CODE_PATTERN.matcher(var2).matches() ? var2 : null;
   }

   private String rewardName(SakuraZRedeem.RedeemCode var1) {
      ArrayList var2 = new ArrayList();
      if (this.hasPositiveAmount(var1.money)) {
         var2.add(var1.money.stripTrailingZeros().toPlainString() + " Money");
      }

      if (this.hasPositiveAmount(var1.shards)) {
         var2.add(var1.shards.stripTrailingZeros().toPlainString() + " Shards");
      }

      if (this.hasPositiveAmount(var1.candy)) {
         var2.add(var1.candy.stripTrailingZeros().toPlainString() + " Candy");
      }

      if (!var1.crateKeys.isEmpty()) {
         long var3 = var1.crateKeys.values().stream().mapToLong(Integer::longValue).sum();
         var2.add(var3 + " Crate Key(s)");
      }

      if (!var1.items.isEmpty()) {
         int var5 = var1.items.values().stream().mapToInt(ItemStack::getAmount).sum();
         var2.add(var1.items.size() + " stack(s), " + var5 + " item(s)");
      }

      return var2.isEmpty() ? this.text("gui.codes.item.no-reward", "&cNot configured") : String.join(", ", var2);
   }

   private void loadCodes() {
      if (this.storeFile.exists()) {
         YamlConfiguration var1 = YamlConfiguration.loadConfiguration(this.storeFile);
         ConfigurationSection var2 = var1.getConfigurationSection("codes");
         if (var2 != null) {
            for (String var4 : var2.getKeys(false)) {
               String var5 = this.normalizeCode(var4);
               String var6 = "codes." + var4;
               if (var5 != null && !this.codes.containsKey(var5)) {
                  try {
                     String var7 = var1.getString(var6 + ".reward");
                     SakuraZRedeem.Reward var8 = var7 == null ? null : SakuraZRedeem.Reward.valueOf(var7.toUpperCase(Locale.ROOT));
                     String var9 = var1.getString(var6 + ".amount");
                     BigDecimal var10 = var9 == null ? null : new BigDecimal(var9);
                     BigDecimal var11 = this.readAmount(var1, var6 + ".rewards.money");
                     BigDecimal var12 = this.readAmount(var1, var6 + ".rewards.shards");
                     BigDecimal var13 = this.readAmount(var1, var6 + ".rewards.candy");
                     Map var14 = this.readCrateKeys(var1, var6 + ".rewards.crate-keys");
                     if (var8 != null) {
                        switch (var8) {
                           case MONEY:
                              if (var11 == null) {
                                 var11 = var10;
                              }
                              break;
                           case SHARD:
                              if (var12 == null) {
                                 var12 = var10;
                              }
                              break;
                           case CANDY:
                              if (var13 == null) {
                                 var13 = var10;
                              }
                           case ITEM:
                        }
                     }

                     LinkedHashMap var15 = new LinkedHashMap();
                     ConfigurationSection var16 = var1.getConfigurationSection(var6 + ".items");
                     if (var16 != null) {
                        for (String var18 : var16.getKeys(false)) {
                           int var19 = Integer.parseInt(var18);
                           ItemStack var20 = var1.getItemStack(var6 + ".items." + var18);
                           if (var19 < 0 || var19 >= 45 || var20 == null || var20.getType().isAir()) {
                              throw new IllegalArgumentException("Invalid item reward slot.");
                           }

                           var15.put(var19, var20);
                        }
                     } else {
                        ItemStack var22 = var1.getItemStack(var6 + ".item");
                        if (var22 != null && !var22.getType().isAir()) {
                           var15.put(0, var22);
                        }
                     }

                     if (!this.invalidAmount(var11, false)
                        && !this.invalidAmount(var12, true)
                        && !this.invalidAmount(var13, true)
                        && (var8 != null || var10 == null)) {
                        LinkedHashSet var23 = new LinkedHashSet();

                        for (String var25 : var1.getStringList(var6 + ".claimed-players")) {
                           var23.add(UUID.fromString(var25));
                        }

                        int redeemLimit = var1.getInt(var6 + ".redeem-limit", 0);
                        long expiresAt = var1.getLong(var6 + ".expires-at", 0L);
                        if (redeemLimit < 0 || expiresAt < 0L) {
                           throw new IllegalArgumentException("Invalid redeem limits.");
                        }

                        this.codes.put(
                           var5,
                           new SakuraZRedeem.RedeemCode(var5, var11, var12, var13, var15, var14, var23, redeemLimit, expiresAt)
                        );
                        continue;
                     }

                     throw new IllegalArgumentException("Invalid reward data.");
                  } catch (RuntimeException var21) {
                     throw new IllegalStateException("Invalid redeem code data for " + var4 + " in " + this.storeFile, var21);
                  }
               }

               throw new IllegalStateException("Invalid or duplicate redeem code in " + this.storeFile + ": " + var4);
            }
         }
      }
   }

   private void saveCodes() throws IOException {
      YamlConfiguration var1 = new YamlConfiguration();

      for (SakuraZRedeem.RedeemCode var3 : this.codes.values()) {
         String var4 = "codes." + var3.code;
         var1.set(var4 + ".redeem-limit", var3.redeemLimit);
         var1.set(var4 + ".expires-at", var3.expiresAt);
         if (this.hasPositiveAmount(var3.money)) {
            var1.set(var4 + ".rewards.money", var3.money.stripTrailingZeros().toPlainString());
         }

         if (this.hasPositiveAmount(var3.shards)) {
            var1.set(var4 + ".rewards.shards", var3.shards.stripTrailingZeros().toPlainString());
         }

         if (this.hasPositiveAmount(var3.candy)) {
            var1.set(var4 + ".rewards.candy", var3.candy.stripTrailingZeros().toPlainString());
         }

         if (!var3.crateKeys.isEmpty()) {
            ArrayList var5 = new ArrayList();
            var3.crateKeys.forEach((var1x, var2) -> var5.add(Map.of("id", var1x, "amount", var2)));
            var1.set(var4 + ".rewards.crate-keys", var5);
         }

         var3.items.forEach((var2, var3x) -> var1.set(var4 + ".items." + var2, var3x));
         var1.set(var4 + ".claimed-players", var3.claimedPlayers.stream().map(UUID::toString).toList());
      }

      File var7 = new File(this.storeFile.getParentFile(), "codes.yml.tmp");
      var1.save(var7);

      try {
         Files.move(var7.toPath(), this.storeFile.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
      } catch (AtomicMoveNotSupportedException var6) {
         Files.move(var7.toPath(), this.storeFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
      }
   }

   @EventHandler
   public void onInventoryClick(InventoryClickEvent var1) {
      Inventory var2 = var1.getView().getTopInventory();
      InventoryHolder var3 = var2.getHolder();
      if (var3 instanceof SakuraZRedeem.CodeListHolder
         || var3 instanceof SakuraZRedeem.RewardHolder
         || var3 instanceof SakuraZRedeem.CrateKeyMenuHolder
         || var3 instanceof SakuraZRedeem.DeleteHolder
         || var3 instanceof SakuraZRedeem.ItemEditHolder) {
         if (var3 instanceof SakuraZRedeem.ItemEditHolder var14) {
            var1.setCancelled(true);
            if (var1.getWhoClicked() instanceof Player var16 && var14.owner.equals(var16.getUniqueId())) {
               if (!this.hasManagerAccess(var16)) {
                  var16.closeInventory();
               } else {
                  int var21 = var1.getRawSlot();
                  if (var1.getClickedInventory() == var2) {
                     if (var14.storageSlotByGuiSlot.containsKey(var21)) {
                        long var25 = System.currentTimeMillis();
                        ItemStack var29 = var1.getCursor();
                        if (ShardItems.kind(var29) != null) {
                           var1.setCursor(ShardItems.prepareRedeemReward(var29, var25));
                        }

                        ItemStack var10 = var1.getCurrentItem();
                        if (ShardItems.kind(var10) != null) {
                           var1.setCurrentItem(ShardItems.prepareRedeemReward(var10, var25));
                        }

                        int var11 = var1.getHotbarButton();
                        if (var11 >= 0) {
                           ItemStack var12 = var16.getInventory().getItem(var11);
                           if (ShardItems.kind(var12) != null) {
                              var16.getInventory().setItem(var11, ShardItems.prepareRedeemReward(var12, var25));
                           }
                        }

                        var1.setCancelled(false);
                     } else if (var21 == var14.backSlot) {
                        this.openRewardMenu(var16, var14.code);
                     } else if (var21 == var14.saveSlot) {
                        this.saveItemReward(var16, var14);
                     } else if (var21 == var14.clearSlot) {
                        for (int var28 : var14.storageSlotByGuiSlot.keySet()) {
                           var14.inventory.clear(var28);
                        }
                     }
                  } else if (var1.getClickedInventory() != null && !var1.isShiftClick()) {
                     var1.setCancelled(false);
                  }
               }
            }
         } else {
            var1.setCancelled(true);
            if (var1.getClickedInventory() == var2 && var1.getWhoClicked() instanceof Player var4) {
               if (!this.hasManagerAccess(var4)) {
                  var4.closeInventory();
               } else {
                  int var15 = var1.getRawSlot();
                  if (var3 instanceof SakuraZRedeem.CrateKeyMenuHolder var19) {
                     if (var19.owner.equals(var4.getUniqueId())) {
                        String var24 = var19.keyIdsBySlot.get(var15);
                        if (var24 != null) {
                           this.promptCrateKeyAmount(var4, var19.code, var24);
                        } else if (var15 == var19.previousSlot && var19.page > 0) {
                           IceMenuSounds.page(var4);
                           this.openCrateKeyPicker(var4, var19.code, var19.page - 1);
                        } else if (var15 == var19.nextSlot && var19.page + 1 < var19.pages) {
                           IceMenuSounds.page(var4);
                           this.openCrateKeyPicker(var4, var19.code, var19.page + 1);
                        } else if (var15 == var19.backSlot) {
                           this.openRewardMenu(var4, var19.code);
                        }
                     }
                  } else if (var3 instanceof SakuraZRedeem.CodeListHolder var6) {
                     String var7 = var6.codeBySlot.get(var15);
                     if (var7 != null) {
                        this.openRewardMenu(var4, var7);
                     } else if (var15 == var6.previousSlot && var6.page > 0) {
                        IceMenuSounds.page(var4);
                        this.openCodeList(var4, var6.page - 1);
                     } else if (var15 == var6.createSlot) {
                        this.beginCreate(var4);
                     } else if (var15 == var6.backSlot) {
                        if (this.suite.module("SakuraZManager") instanceof SakuraZManager var9) {
                           var9.openSelectorForModule(var4);
                        }
                     } else if (var15 == var6.nextSlot && var6.page + 1 < var6.pages) {
                        IceMenuSounds.page(var4);
                        this.openCodeList(var4, var6.page + 1);
                     }
                  } else if (var3 instanceof SakuraZRedeem.RewardHolder var18) {
                     SakuraZRedeem.RedeemCode var23 = this.codes.get(var18.code);
                     if (var23 == null) {
                        this.send(var4, "not-found");
                        this.openManager(var4);
                     } else if (var15 == var18.keyPickerSlot) {
                        this.openCrateKeyPicker(var4, var18.code, 0);
                     } else if (var15 == var18.limitRedeemSlot) {
                        this.promptCodeLimit(var4, var18.code, SakuraZRedeem.CodeLimit.REDEEM);
                     } else if (var15 == var18.limitTimeSlot) {
                        this.promptCodeLimit(var4, var18.code, SakuraZRedeem.CodeLimit.TIME);
                     } else {
                        SakuraZRedeem.Reward var27 = var18.rewardsBySlot.get(var15);
                        if (var27 == SakuraZRedeem.Reward.ITEM) {
                           this.openItemEditor(var4, var23);
                        } else if (var27 != null) {
                           var4.closeInventory();
                           this.promptAmount(var4, var18.code, var27);
                        } else if (var15 == var18.backSlot) {
                           this.openCodeList(var4, 0);
                        } else if (var15 == var18.deleteSlot) {
                           this.openDeleteConfirmation(var4, var23.code);
                        }
                     }
                  } else {
                     if (var3 instanceof SakuraZRedeem.DeleteHolder var17) {
                        if (var15 == var17.confirmSlot) {
                           SakuraZRedeem.RedeemCode var22 = this.codes.remove(var17.code);
                           if (var22 == null) {
                              this.send(var4, "not-found");
                              this.openManager(var4);
                              return;
                           }

                           try {
                              this.saveCodes();
                              this.send(var4, "code-removed", "%code%", var22.code);
                              this.openManager(var4);
                           } catch (IOException var13) {
                              this.codes.put(var22.code, var22);
                              this.getLogger().log(Level.SEVERE, "Could not delete redeem code " + var22.code + ".", var13);
                              this.send(var4, "save-failed");
                              this.openManager(var4);
                           }
                        } else if (var15 == var17.cancelSlot) {
                           this.openRewardMenu(var4, var17.code);
                        }
                     }
                  }
               }
            }
         }
      }
   }

   @EventHandler
   public void onInventoryDrag(InventoryDragEvent var1) {
      InventoryHolder var2 = var1.getView().getTopInventory().getHolder();
      if (var2 instanceof SakuraZRedeem.ItemEditHolder var3) {
         if (!(
            var1.getWhoClicked() instanceof Player var4
               && var3.owner.equals(var4.getUniqueId())
               && this.hasManagerAccess(var4)
               && !var1.getRawSlots().stream().anyMatch(var1x -> !var3.storageSlotByGuiSlot.containsKey(var1x))
         )) {
            var1.setCancelled(true);
         } else if (ShardItems.kind(var1.getOldCursor()) != null) {
            var1.setCursor(ShardItems.prepareRedeemReward(var1.getOldCursor(), System.currentTimeMillis()));
         }
      } else {
         if (var2 instanceof SakuraZRedeem.CodeListHolder
            || var2 instanceof SakuraZRedeem.RewardHolder
            || var2 instanceof SakuraZRedeem.CrateKeyMenuHolder
            || var2 instanceof SakuraZRedeem.DeleteHolder) {
            var1.setCancelled(true);
         }
      }
   }

   private boolean hasManagerAccess(Player var1) {
      return var1.hasPermission("sakurazmanager.admin") || var1.hasPermission("manageraccess") || var1.hasPermission("code-access");
   }

   static boolean isRedeemItemEditor(Inventory var0) {
      return var0 != null && var0.getHolder() instanceof SakuraZRedeem.ItemEditHolder;
   }

   private int configuredSlot(String var1, int var2, int var3) {
      String var4 = var1 + ".slot";
      if (this.getConfig().contains(var4) && !this.getConfig().isInt(var4)) {
         throw new IllegalStateException(var4 + " must be an integer.");
      } else {
         int var5 = this.getConfig().getInt(var4, var2);
         if (var5 >= 0 && var5 < var3) {
            return var5;
         } else {
            throw new IllegalStateException(var4 + " must be between 0 and " + (var3 - 1) + ".");
         }
      }
   }

   private List<Integer> configuredSlots(String var1, List<Integer> var2, int var3) {
      List var4 = this.getConfig().getIntegerList(var1);
      if (var4.isEmpty()) {
         var4 = var2;
      }

      if (var4.size() > var3) {
         throw new IllegalStateException(var1 + " contains more slots than the GUI can hold.");
      } else {
         return List.copyOf(var4);
      }
   }

   @SafeVarargs
   static void validateGuiSlotLayout(String var0, int var1, List<Integer>... var2) {
      HashSet<Integer> var3 = new HashSet<>();

      for (List<Integer> var4 : var2) {
         for (int var9 : var4) {
            if (var9 < 0 || var9 >= var1) {
               throw new IllegalStateException(var0 + " contains an invalid slot " + var9 + ".");
            }

            if (!var3.add(var9)) {
               throw new IllegalStateException(var0 + " assigns slot " + var9 + " more than once.");
            }
         }
      }
   }

   private void validateGuiSlotConfiguration() {
      List var1 = this.configuredSlots("gui.codes.item-slots", DEFAULT_PAGE_SLOTS, 54);
      validateGuiSlotLayout(
         "gui.codes",
         54,
         var1,
         List.of(
            this.configuredSlot("gui.codes.previous", 45, 54),
            this.configuredSlot("gui.codes.create", 49, 54),
            this.configuredSlot("gui.codes.back", 50, 54),
            this.configuredSlot("gui.codes.next", 53, 54)
         )
      );
      List var2 = List.of(
         this.configuredSlot("gui.reward.money", 10, 27),
         this.configuredSlot("gui.reward.shard", 12, 27),
         this.configuredSlot("gui.reward.candy", 14, 27),
         this.configuredSlot("gui.reward.item", 16, 27)
      );
      validateGuiSlotLayout(
         "gui.reward",
         27,
         var2,
         List.of(
            this.configuredSlot("gui.reward.crate-key", 18, 27),
            this.configuredSlot("gui.reward.limit-redeem", 20, 27),
            this.configuredSlot("gui.reward.limit-time", 24, 27),
            this.configuredSlot("gui.reward.back", 22, 27),
            this.configuredSlot("gui.reward.delete", 26, 27)
         )
      );
      int var3 = this.getConfig().getInt("gui.crate-key-picker.size", 27);
      if (var3 >= 27 && var3 <= 54 && var3 % 9 == 0) {
         validateGuiSlotLayout(
            "gui.crate-key-picker",
            var3,
            this.configuredSlots("gui.crate-key-picker.item-slots", DEFAULT_CRATE_KEY_SLOTS, var3),
            List.of(
               this.configuredSlot("gui.crate-key-picker.previous", 18, var3),
               this.configuredSlot("gui.crate-key-picker.back", 22, var3),
               this.configuredSlot("gui.crate-key-picker.next", 26, var3)
            )
         );
         List var4 = this.configuredSlots("gui.item-editor.item-slots", DEFAULT_ITEM_EDITOR_SLOTS, 54);
         if (var4.size() != 45) {
            throw new IllegalStateException("gui.item-editor.item-slots must contain exactly 45 slots.");
         }

         validateGuiSlotLayout(
            "gui.item-editor",
            54,
            var4,
            List.of(
               this.configuredSlot("gui.item-editor.back", 45, 54),
               this.configuredSlot("gui.item-editor.save", 49, 54),
               this.configuredSlot("gui.item-editor.clear", 53, 54)
            )
         );
         validateGuiSlotLayout("gui.delete", 27, List.of(this.configuredSlot("gui.delete.confirm", 11, 27), this.configuredSlot("gui.delete.cancel", 15, 27)));
      } else {
         throw new IllegalStateException("Redeem gui.crate-key-picker.size must be a multiple of 9 from 27 to 54.");
      }
   }

   private static List<Integer> defaultSlots(int var0) {
      ArrayList var1 = new ArrayList(var0);

      for (int var2 = 0; var2 < var0; var2++) {
         var1.add(var2);
      }

      return List.copyOf(var1);
   }

   private void setLoreItem(Inventory var1, int var2, String var3, Material var4, String var5, List<String> var6, String... var7) {
      String var8 = this.text(var3 + ".name", var5);
      List var9 = this.textList(var3 + ".lore");
      if (var9.isEmpty()) {
         var9 = var6;
      }

      var1.setItem(var2, this.createItem(var3, var4, var8, this.replaceBraced(var9, var7)));
   }

   private void setItem(Inventory var1, int var2, String var3, Material var4, String var5, List<String> var6) {
      String var7 = this.text(var3 + ".name", var5);
      List var8 = this.textList(var3 + ".lore");
      var1.setItem(var2, this.createItem(var3, var4, var7, var8.isEmpty() ? var6 : var8));
   }

   private ItemStack crateKeyPickerItem(ItemStack var1, int var2) {
      ItemStack var3 = var1.clone();
      List<String> var4 = this.textList("gui.crate-key-picker.key-lore");
      if (var4.isEmpty()) {
         return var3;
      }

      ItemMeta var5 = var3.getItemMeta();
      ArrayList var6 = var5.lore() == null ? new ArrayList() : new ArrayList(var5.lore());

      for (String var8 : this.replaceBraced(var4, "crate_key_amount", Integer.toString(var2))) {
         var6.add(this.component(var8).decoration(TextDecoration.ITALIC, false));
      }

      var5.lore(var6);
      var3.setItemMeta(var5);
      return var3;
   }

   private ItemStack createItem(String var1, Material var2, String var3, List<String> var4) {
      String var5 = this.text(var1 + ".material", var2.name());
      Material var6 = Material.matchMaterial(var5);
      if (var6 == null) {
         throw new IllegalStateException("Unknown material at " + var1 + ".material: " + var5);
      }

      ItemStack var7 = new ItemStack(var6);
      ItemMeta var8 = var7.getItemMeta();
      var8.displayName(this.component(var3).decoration(TextDecoration.ITALIC, false));
      var8.lore(var4.stream().map(this::component).map(var0 -> var0.decoration(TextDecoration.ITALIC, false)).toList());
      var7.setItemMeta(var8);
      return var7;
   }

   private List<String> replace(List<String> var1, String... var2) {
      ArrayList<String> var3 = new ArrayList<>(var1);

      for (byte var4 = 0; var4 + 1 < var2.length; var4 += 2) {
         String var5 = "%" + var2[var4] + "%";
         String var6 = var2[var4 + 1];
         var3.replaceAll(var2x -> var2x.replace(var5, var6));
      }

      return var3;
   }

   private List<String> replaceBraced(List<String> var1, String... var2) {
      ArrayList<String> var3 = new ArrayList<>(var1);

      for (byte var4 = 0; var4 + 1 < var2.length; var4 += 2) {
         String var5 = "{" + var2[var4] + "}";
         String var6 = var2[var4 + 1];
         var3.replaceAll(var2x -> var2x.replace(var5, var6));
      }

      return var3;
   }

   private String amountText(BigDecimal var1) {
      return !this.hasPositiveAmount(var1) ? "0" : var1.stripTrailingZeros().toPlainString();
   }

   private String itemAmount(SakuraZRedeem.RedeemCode var1) {
      return Long.toString(var1.items.values().stream().mapToLong(ItemStack::getAmount).sum());
   }

   private String crateKeyAmount(SakuraZRedeem.RedeemCode var1) {
      return Long.toString(var1.crateKeys.values().stream().mapToLong(Integer::longValue).sum());
   }

   private boolean hasPositiveAmount(BigDecimal var1) {
      return var1 != null && var1.signum() > 0;
   }

   private String text(String var1, String var2) {
      return this.getConfig().getString(var1, var2);
   }

   private List<String> textList(String var1) {
      return this.getConfig().getStringList(var1);
   }

   private Component component(String var1) {
      return LegacyComponentSerializer.legacySection().deserialize(CurrencyMessages.colors(var1));
   }

   private void send(CommandSender var1, String var2, String... var3) {
      String var4 = this.text("messages." + var2, "&c" + var2);

      for (byte var5 = 0; var5 + 1 < var3.length; var5 += 2) {
         var4 = var4.replace(var3[var5], var3[var5 + 1]);
      }

      var1.sendMessage(this.component(var4));
   }

   private static final class CodeListHolder implements InventoryHolder {
      final int page;
      final int pages;
      final int previousSlot;
      final int createSlot;
      final int backSlot;
      final int nextSlot;
      final Map<Integer, String> codeBySlot = new LinkedHashMap<>();
      Inventory inventory;

      CodeListHolder(int var1, int var2, int var3, int var4, int var5, int var6) {
         this.page = var1;
         this.pages = var2;
         this.previousSlot = var3;
         this.createSlot = var4;
         this.backSlot = var5;
         this.nextSlot = var6;
      }

      public Inventory getInventory() {
         return this.inventory;
      }
   }

   private record CrateKeyApi(Object balanceApi, Map<String, Object> keys, Map<String, String> displayNames, Method addKey, Method removeKey, Method success) {
   }

   private static final class CrateKeyMenuHolder implements InventoryHolder {
      final UUID owner;
      final String code;
      final int page;
      final int pages;
      final int previousSlot;
      final int backSlot;
      final int nextSlot;
      final Map<Integer, String> keyIdsBySlot = new LinkedHashMap<>();
      Inventory inventory;

      CrateKeyMenuHolder(UUID var1, String var2, int var3, int var4, int var5, int var6, int var7) {
         this.owner = var1;
         this.code = var2;
         this.page = var3;
         this.pages = var4;
         this.previousSlot = var5;
         this.backSlot = var6;
         this.nextSlot = var7;
      }

      public Inventory getInventory() {
         return this.inventory;
      }
   }

   private record CrateKeyOption(String id, String displayName, ItemStack displayItem) {
   }

   private record CrateKeyServices(
      Object registry,
      Object balanceApi,
      Object itemApi,
      Class<?> identifierType,
      Method resolveKey,
      Method keyValues,
      Method getId,
      Method createDisplayItem,
      Method addKey,
      Method removeKey,
      Method success
   ) {
   }

   private static final class DeleteHolder implements InventoryHolder {
      final String code;
      final int confirmSlot;
      final int cancelSlot;
      Inventory inventory;

      DeleteHolder(String var1, int var2, int var3) {
         this.code = var1;
         this.confirmSlot = var2;
         this.cancelSlot = var3;
      }

      public Inventory getInventory() {
         return this.inventory;
      }
   }

   private static final class ItemEditHolder implements InventoryHolder {
      final UUID owner;
      final String code;
      final Map<Integer, Integer> storageSlotByGuiSlot;
      final int backSlot;
      final int saveSlot;
      final int clearSlot;
      Inventory inventory;

      ItemEditHolder(UUID var1, String var2, Map<Integer, Integer> var3, int var4, int var5, int var6) {
         this.owner = var1;
         this.code = var2;
         this.storageSlotByGuiSlot = Map.copyOf(var3);
         this.backSlot = var4;
         this.saveSlot = var5;
         this.clearSlot = var6;
      }

      public Inventory getInventory() {
         return this.inventory;
      }
   }

   private static final class RedeemCode {
      final String code;
      BigDecimal money;
      BigDecimal shards;
      BigDecimal candy;
      Map<Integer, ItemStack> items;
      Map<String, Integer> crateKeys;
      final Set<UUID> claimedPlayers;
      int redeemLimit;
      long expiresAt;

      RedeemCode(
         String var1,
         BigDecimal var2,
         BigDecimal var3,
         BigDecimal var4,
         Map<Integer, ItemStack> var5,
         Map<String, Integer> var6,
         Set<UUID> var7,
         int redeemLimit,
         long expiresAt
      ) {
         this.code = var1;
         this.money = var2;
         this.shards = var3;
         this.candy = var4;
         this.items = new LinkedHashMap<>();
         var5.forEach((var1x, var2x) -> this.items.put(var1x, var2x.clone()));
         this.crateKeys = new LinkedHashMap<>(var6);
         this.claimedPlayers = new LinkedHashSet<>(var7);
         this.redeemLimit = redeemLimit;
         this.expiresAt = expiresAt;
      }
   }

   private enum CodeLimit {
      REDEEM("limit-redeem", "&8Limit Redeem", "&7Maximum redeems (0 = unlimited)"),
      TIME("limit-time", "&8Limit Time", "&7Lifetime, 1d, 1h, 1m, or 1s");

      final String path;
      final String title;
      final String inputLabel;

      CodeLimit(String path, String title, String inputLabel) {
         this.path = path;
         this.title = title;
         this.inputLabel = inputLabel;
      }
   }

   private enum Reward {
      MONEY,
      SHARD,
      CANDY,
      ITEM;
   }

   private static final class RewardHolder implements InventoryHolder {
      final String code;
      final Map<Integer, SakuraZRedeem.Reward> rewardsBySlot;
      final int keyPickerSlot;
      final int limitRedeemSlot;
      final int limitTimeSlot;
      final int backSlot;
      final int deleteSlot;
      Inventory inventory;

      RewardHolder(
         String var1,
         Map<Integer, SakuraZRedeem.Reward> var2,
         int var3,
         int limitRedeemSlot,
         int limitTimeSlot,
         int var4,
         int var5
      ) {
         this.code = var1;
         this.rewardsBySlot = Map.copyOf(var2);
         this.keyPickerSlot = var3;
         this.limitRedeemSlot = limitRedeemSlot;
         this.limitTimeSlot = limitTimeSlot;
         this.backSlot = var4;
         this.deleteSlot = var5;
      }

      public Inventory getInventory() {
         return this.inventory;
      }
   }
}
