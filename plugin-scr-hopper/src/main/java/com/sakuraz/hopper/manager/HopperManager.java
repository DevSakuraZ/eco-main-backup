/*
 * Decompiled with CFR 0.152.
 *
 * Could not load the following classes:
 *  org.bukkit.Chunk
 *  org.bukkit.Location
 *  org.bukkit.Material
 *  org.bukkit.World
 *  org.bukkit.block.Block
 *  org.bukkit.block.BlockFace
 *  org.bukkit.block.BlockState
 *  org.bukkit.block.Hopper
 *  org.bukkit.block.data.BlockData
 *  org.bukkit.block.data.type.Hopper
 *  org.bukkit.entity.Item
 *  org.bukkit.event.EventHandler
 *  org.bukkit.event.Listener
 *  org.bukkit.event.inventory.InventoryMoveItemEvent
 *  org.bukkit.event.world.ChunkLoadEvent
 *  org.bukkit.event.world.ChunkUnloadEvent
 *  org.bukkit.inventory.CrafterInventory
 *  org.bukkit.inventory.FurnaceInventory
 *  org.bukkit.inventory.Inventory
 *  org.bukkit.inventory.InventoryHolder
 *  org.bukkit.inventory.ItemStack
 *  org.bukkit.plugin.Plugin
 *  org.bukkit.scheduler.BukkitRunnable
 *  org.bukkit.scheduler.BukkitTask
 */
package com.sakuraz.hopper.manager;

import com.donuthoppers.config.ConfigManager;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.Crafter;
import org.bukkit.block.Hopper;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Item;
import org.bukkit.entity.minecart.HopperMinecart;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.event.world.ChunkUnloadEvent;
import org.bukkit.inventory.CrafterInventory;
import org.bukkit.inventory.FurnaceInventory;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;

public final class HopperManager
implements Listener {
    private static final BlockFace[] INVENTORY_CACHE_NEIGHBORS = {
        BlockFace.DOWN, BlockFace.UP, BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST
    };
    private final Plugin plugin;
    private final ConfigManager configManager;
    private final Set<Location> trackedHoppers = Collections.newSetFromMap(new ConcurrentHashMap());
    private final List<Location> hopperOrder = new ArrayList<Location>();
    private final Map<Chunk, Integer> chunkHopperCounts = new ConcurrentHashMap<Chunk, Integer>();
    private final Map<Chunk, Set<Location>> hoppersByChunk = new ConcurrentHashMap<Chunk, Set<Location>>();
    private final Map<String, int[]> slotCache = new ConcurrentHashMap<String, int[]>();
    private final Map<BlockKey, CachedInventory> inventoryCache = new HashMap<>();
    private final Map<BlockKey, List<PushTarget>> pushTargetCache = new HashMap<>();
    private final int[] emptyIntArray = new int[0];
    private int transferLimit;
    private BukkitTask task;
    private long lastProcessTimeNanos = 0L;
    private long processedHopperCount = 0L;
    private long totalProcessNanos = 0L;
    private BukkitTask diagnosticsTask;
    private int processPhase;

    public HopperManager(Plugin plugin, ConfigManager configManager) {
        this.plugin = plugin;
        this.configManager = configManager;
        this.transferLimit = Math.max(1, (int)Math.round(configManager.getSpeedMultiplier()));
    }

    public void initialize() {
        this.plugin.getServer().getPluginManager().registerEvents((Listener)this, this.plugin);
        this.loadExistingHoppers();
        this.scheduleProcessingTask();
        this.scheduleDiagnosticsTask();
    }

    public void shutdown() {
        if (this.task != null) {
            this.task.cancel();
        }
        if (this.diagnosticsTask != null) {
            this.diagnosticsTask.cancel();
        }
        this.trackedHoppers.clear();
        this.hopperOrder.clear();
        this.chunkHopperCounts.clear();
        this.hoppersByChunk.clear();
        this.slotCache.clear();
        this.inventoryCache.clear();
        this.pushTargetCache.clear();
    }

    public void reloadSettings() {
        this.transferLimit = Math.max(1, (int)Math.round(this.configManager.getSpeedMultiplier()));
        if (this.task != null) {
            this.task.cancel();
        }
        this.scheduleProcessingTask();
    }

    public void addHopper(Block block) {
        if (block.getType() != Material.HOPPER) {
            return;
        }
        Location location = block.getLocation();
        if (this.trackedHoppers.contains(location)) {
            return;
        }
        this.trackedHoppers.add(location);
        this.hopperOrder.add(location);
        Chunk chunk = block.getChunk();
        this.chunkHopperCounts.merge(chunk, 1, Integer::sum);
        this.hoppersByChunk.computeIfAbsent(chunk, k -> ConcurrentHashMap.newKeySet()).add(location);
    }

    public void removeHopper(Block block) {
        if (block.getType() != Material.HOPPER) {
            return;
        }
        this.removeHopperLocation(block.getLocation());
    }

    private void removeHopperLocation(Location location) {
        if (!this.trackedHoppers.remove(location)) {
            return;
        }
        this.hopperOrder.remove(location);
        Block block = location.getBlock();
        Chunk chunk = block.getChunk();
        this.chunkHopperCounts.computeIfPresent(chunk, (c, count) -> count > 1 ? Integer.valueOf(count - 1) : null);
        Set<Location> hoppers = this.hoppersByChunk.get(chunk);
        if (hoppers != null) {
            hoppers.remove(location);
        }
    }

    public int getHopperCount(Chunk chunk) {
        return this.chunkHopperCounts.getOrDefault(chunk, 0);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHopperPlace(BlockPlaceEvent event) {
        this.invalidateInventoryCache(event.getBlockPlaced());
        this.addHopper(event.getBlockPlaced());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHopperBreak(BlockBreakEvent event) {
        this.invalidateInventoryCache(event.getBlock());
        this.removeHopper(event.getBlock());
    }

    @EventHandler
    public void onChunkLoad(ChunkLoadEvent event) {
        this.invalidateInventoryCache(event.getChunk());
        if (!event.isNewChunk()) {
            for (BlockState tile : event.getChunk().getTileEntities()) {
                if (!(tile instanceof Hopper)) continue;
                this.addHopper(tile.getBlock());
            }
        }
    }

    @EventHandler
    public void onChunkUnload(ChunkUnloadEvent event) {
        Chunk chunk = event.getChunk();
        this.invalidateInventoryCache(chunk);
        Set<Location> hoppers = this.hoppersByChunk.remove(chunk);
        if (hoppers != null) {
            for (Location location : hoppers) {
                this.trackedHoppers.remove(location);
            }
            this.hopperOrder.removeAll(hoppers);
        }
        this.chunkHopperCounts.remove(chunk);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        this.inventoryCache.clear();
        this.pushTargetCache.clear();
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        this.inventoryCache.clear();
        this.pushTargetCache.clear();
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockPistonExtend(BlockPistonExtendEvent event) {
        this.inventoryCache.clear();
        this.pushTargetCache.clear();
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockPistonRetract(BlockPistonRetractEvent event) {
        this.inventoryCache.clear();
        this.pushTargetCache.clear();
    }

    @EventHandler(ignoreCancelled=true, priority=EventPriority.HIGHEST)
    public void onInventoryMoveItem(InventoryMoveItemEvent event) {
        Inventory initiator = event.getInitiator();
        if (initiator != null) {
            if (initiator.getHolder() instanceof Hopper) {
                event.setCancelled(true);
            }
            return;
        }

        InventoryHolder sourceHolder = event.getSource().getHolder();
        InventoryHolder destinationHolder = event.getDestination().getHolder();
        if ((sourceHolder instanceof Hopper || destinationHolder instanceof Hopper)
                && !(sourceHolder instanceof Crafter)) {
            event.setCancelled(true);
        }
    }

    private void loadExistingHoppers() {
        for (World world : this.plugin.getServer().getWorlds()) {
            for (Chunk chunk : world.getLoadedChunks()) {
                for (BlockState tile : chunk.getTileEntities()) {
                    if (!(tile instanceof Hopper)) continue;
                    this.addHopper(tile.getBlock());
                }
            }
        }
    }

    private void scheduleProcessingTask() {
        this.task = new BukkitRunnable(){

            public void run() {
                long start = System.nanoTime();
                int before = HopperManager.this.hopperOrder.size();
                int processed = HopperManager.this.processHoppers();
                long duration = System.nanoTime() - start;
                ++HopperManager.this.processedHopperCount;
                HopperManager.this.totalProcessNanos += duration;
                HopperManager.this.lastProcessTimeNanos = duration;
                if (HopperManager.this.plugin.getConfig().getBoolean("debug", false)) {
                    HopperManager.this.plugin.getLogger().info("[SakuraHopperOptimize-debug] processed " + processed + " hoppers out of " + before + " in " + (double)duration / 1000000.0 + " ms");
                }
            }
        }.runTaskTimer(this.plugin, 1L, 1L);
    }

    private void scheduleDiagnosticsTask() {
        this.diagnosticsTask = new BukkitRunnable(){

            public void run() {
                if (!HopperManager.this.plugin.getConfig().getBoolean("debug", false)) {
                    return;
                }
                long avg = HopperManager.this.processedHopperCount == 0L ? 0L : HopperManager.this.totalProcessNanos / HopperManager.this.processedHopperCount;
                HopperManager.this.plugin.getLogger().info("[SakuraHopperOptimize-debug] last run: " + (double)HopperManager.this.lastProcessTimeNanos / 1000000.0 + " ms, avg: " + (double)avg / 1000000.0 + " ms over " + HopperManager.this.processedHopperCount + " runs, hopper count=" + HopperManager.this.hopperOrder.size());
                HopperManager.this.processedHopperCount = 0L;
                HopperManager.this.totalProcessNanos = 0L;
            }
        }.runTaskTimer(this.plugin, 200L, 200L);
    }

    private int processHoppers() {
        int totalHoppers = this.hopperOrder.size();
        if (totalHoppers == 0) {
            return 0;
        }
        int intervalTicks = Math.max(1, this.configManager.getProcessIntervalTicks());
        int phase = this.processPhase % intervalTicks;
        this.processPhase = (phase + 1) % intervalTicks;
        int processed = 0;
        for (int index = phase; index < this.hopperOrder.size(); index += intervalTicks) {
            Location location = this.hopperOrder.get(index);
            ++processed;
            if (!this.trackedHoppers.contains(location)) {
                this.hopperOrder.remove(location);
                --index;
                continue;
            }
            Block block = location.getBlock();
            Chunk chunk = block.getChunk();
            if (chunk == null || !chunk.isLoaded() || block.getType() != Material.HOPPER) {
                this.invalidatePushTargetCache(block);
                this.removeHopperLocation(location);
                --index;
                continue;
            }
            BlockData blockData = block.getBlockData();
            if (blockData instanceof org.bukkit.block.data.type.Hopper hopperData) {
                if (!hopperData.isEnabled()) {
                    continue;
                }
            }
            Inventory hopperInventory = this.getInventoryFromBlock(block);
            if (hopperInventory == null) {
                BlockState state = block.getState();
                if (!(state instanceof Hopper hopper)) {
                    this.removeHopperLocation(location);
                    continue;
                }
                hopperInventory = hopper.getInventory();
            }
            this.processHopper(block, hopperInventory);
            this.attemptPullFromAbove(block, hopperInventory);
        }
        return processed;
    }

    private void processHopper(Block hopperBlock, Inventory hopperInventory) {
        this.attemptPushToTarget(hopperBlock, hopperInventory);
    }

    private boolean attemptPushToTarget(Block sourceBlock, Inventory sourceInventory) {
        List<PushTarget> targets = null;
        List<PushTarget> availableTargets = null;
        for (int slot = 0; slot < sourceInventory.getSize(); ++slot) {
            ItemStack current = sourceInventory.getItem(slot);
            if (current == null || current.getAmount() == 0) {
                continue;
            }
            if (targets == null) {
                targets = this.getPushTargets(sourceBlock, sourceInventory);
                if (targets.isEmpty()) {
                    return false;
                }
                availableTargets = new ArrayList<>(targets.size());
                for (PushTarget target : targets) {
                    if (this.isPushTargetAvailable(target)) {
                        availableTargets.add(target);
                    }
                }
                if (availableTargets.isEmpty()) {
                    return false;
                }
            }

            int remainingToMove = Math.min(current.getAmount(), this.transferLimit);
            int totalMoved = 0;
            List<Block> changedBlocks = new ArrayList<>();
            for (PushTarget target : availableTargets) {
                if (remainingToMove == 0) {
                    break;
                }
                int moved = this.moveItemsToInventoryDirect(
                    target.inventory(), current, remainingToMove, target.allowedSlots()
                );
                if (moved > 0) {
                    remainingToMove -= moved;
                    totalMoved += moved;
                    changedBlocks.add(target.block());
                }
            }
            if (totalMoved == 0) {
                continue;
            }

            int newAmount = current.getAmount() - totalMoved;
            if (newAmount > 0) {
                current.setAmount(newAmount);
                sourceInventory.setItem(slot, current);
            } else {
                sourceInventory.setItem(slot, null);
            }
            this.notifyInventoryChange(sourceBlock);
            for (Block block : changedBlocks) {
                this.notifyInventoryChange(block);
            }
            return true;
        }
        return false;
    }

    private List<PushTarget> getPushTargets(Block sourceBlock, Inventory sourceInventory) {
        BlockKey sourceKey = this.getBlockKey(sourceBlock);
        List<PushTarget> cachedTargets = this.pushTargetCache.get(sourceKey);
        if (cachedTargets != null) {
            return this.resolvePushTargets(cachedTargets, sourceInventory);
        }

        List<Block> lowerHoppers = new ArrayList<>();
        for (Block block = sourceBlock.getRelative(BlockFace.DOWN);
             block.getType() == Material.HOPPER;
             block = block.getRelative(BlockFace.DOWN)) {
            lowerHoppers.add(block);
        }
        Collections.reverse(lowerHoppers);

        List<PushTarget> targets = new ArrayList<>();
        for (Block lowerHopper : lowerHoppers) {
            BlockData blockData = lowerHopper.getBlockData();
            if (!(blockData instanceof org.bukkit.block.data.type.Hopper hopperData)) {
                continue;
            }
            this.addPushTarget(
                targets, lowerHopper, BlockFace.UP, lowerHopper, sourceInventory
            );
            BlockFace outputFace = hopperData.getFacing();
            this.addPushTarget(
                targets, lowerHopper.getRelative(outputFace), outputFace.getOppositeFace(),
                lowerHopper, sourceInventory
            );
        }

        BlockData sourceData = sourceBlock.getBlockData();
        if (sourceData instanceof org.bukkit.block.data.type.Hopper hopperData) {
            BlockFace outputFace = hopperData.getFacing();
            this.addPushTarget(
                targets, sourceBlock.getRelative(outputFace), outputFace.getOppositeFace(),
                null, sourceInventory
            );
        }
        List<PushTarget> result = List.copyOf(targets);
        this.pushTargetCache.put(sourceKey, result);
        return this.resolvePushTargets(result, sourceInventory);
    }

    private List<PushTarget> resolvePushTargets(
        List<PushTarget> targets,
        Inventory sourceInventory
    ) {
        List<PushTarget> resolvedTargets = new ArrayList<>(targets.size());
        for (PushTarget target : targets) {
            if (target.inventory() != null) {
                resolvedTargets.add(target);
                continue;
            }
            Inventory targetInventory = this.getInventoryFromBlock(target.block());
            if (targetInventory == null || targetInventory == sourceInventory) {
                continue;
            }
            resolvedTargets.add(new PushTarget(
                targetInventory,
                this.getAllowedTargetSlotsArray(targetInventory, target.incomingFace()),
                target.block(),
                target.block().getType(),
                target.requiredHopper(),
                target.incomingFace()
            ));
        }
        return resolvedTargets;
    }

    private void addPushTarget(
        List<PushTarget> targets,
        Block targetBlock,
        BlockFace incomingFace,
        Block requiredHopper,
        Inventory sourceInventory
    ) {
        if (!targetBlock.getType().isInteractable()) {
            targets.add(new PushTarget(
                null,
                this.emptyIntArray,
                targetBlock,
                targetBlock.getType(),
                requiredHopper,
                incomingFace
            ));
            return;
        }
        Inventory targetInventory = this.getInventoryFromBlock(targetBlock);
        if (targetInventory == null || targetInventory == sourceInventory) {
            return;
        }
        targets.add(new PushTarget(
            targetInventory,
            this.getAllowedTargetSlotsArray(targetInventory, incomingFace),
            targetBlock,
            targetBlock.getType(),
            requiredHopper,
            incomingFace
        ));
    }

    private boolean isPushTargetAvailable(PushTarget target) {
        if (target.block().getType() != target.material()) {
            return false;
        }
        Block requiredHopper = target.requiredHopper();
        if (requiredHopper == null) {
            return true;
        }
        BlockData blockData = requiredHopper.getBlockData();
        return blockData instanceof org.bukkit.block.data.type.Hopper hopperData
            && hopperData.isEnabled();
    }

    private boolean attemptPullFromAbove(Block hopperBlock, Inventory hopperInventory) {
        Block above = hopperBlock.getRelative(BlockFace.UP);
        World world = hopperBlock.getWorld();
        Location center = above.getLocation().add(0.5, 0.5, 0.5);
        int[] hopperSlots = this.getAllowedTargetSlotsArray(hopperInventory, BlockFace.UP);
        for (Item itemEntity : world.getNearbyEntitiesByType(Item.class, center, 0.5, 0.5, 0.5)) {
            ItemStack stack = itemEntity.getItemStack();
            if (stack == null || stack.getAmount() == 0) continue;
            int amountToMove = Math.min(stack.getAmount(), this.transferLimit);
            int moved = this.moveItemsToInventoryDirect(hopperInventory, stack, amountToMove, hopperSlots);
            if (moved <= 0) continue;
            int newAmount = stack.getAmount() - moved;
            if (newAmount > 0) {
                stack.setAmount(newAmount);
                itemEntity.setItemStack(stack);
            } else {
                itemEntity.remove();
            }
            this.notifyInventoryChange(hopperBlock);
            return true;
        }
        Inventory sourceInventory = this.getInventoryFromBlock(above);
        if (sourceInventory == null) {
            return false;
        }
        int[] allowedSourceSlots = this.getAllowedSourceSlotsArray(sourceInventory, BlockFace.DOWN);
        for (int slot : allowedSourceSlots) {
            ItemStack current = sourceInventory.getItem(slot);
            if (current == null || current.getAmount() == 0) continue;
            int amountToMove = Math.min(current.getAmount(), this.transferLimit);
            int moved = this.moveItemsToInventoryDirect(hopperInventory, current, amountToMove, hopperSlots);
            if (moved <= 0) {
                return false;
            }
            int newAmount = current.getAmount() - moved;
            if (newAmount > 0) {
                current.setAmount(newAmount);
                sourceInventory.setItem(slot, current);
            } else {
                sourceInventory.setItem(slot, null);
            }
            this.notifyInventoryChange(above);
            this.notifyInventoryChange(hopperBlock);
            return true;
        }
        return false;
    }

    private void notifyInventoryChange(Block block) {
        if (block.getType().isInteractable()) {
            BlockState state = block.getState();
            if (state instanceof InventoryHolder) {
                state.update(true, true);
            }
        }
    }

    private Inventory getInventoryFromBlock(Block block) {
        Material type = block.getType();
        BlockKey key = this.getBlockKey(block);
        CachedInventory cachedInventory = this.inventoryCache.get(key);
        if (cachedInventory != null) {
            if (cachedInventory.material() == type) {
                return cachedInventory.inventory();
            }
            this.inventoryCache.remove(key);
        }

        Inventory inventory = null;
        if (type.isInteractable()) {
            BlockState state = block.getState();
            if (state instanceof InventoryHolder inventoryHolder) {
                inventory = inventoryHolder.getInventory();
                if (inventory != null) {
                    this.inventoryCache.put(key, new CachedInventory(type, inventory));
                }
            }
        }

        if (inventory == null) {
            Location center = block.getLocation().add(0.5, 0.5, 0.5);
            for (HopperMinecart hopperMinecart : block.getWorld().getNearbyEntitiesByType(HopperMinecart.class, center, 0.5, 0.5, 0.5)) {
                inventory = hopperMinecart.getInventory();
                break;
            }
        }

        return inventory;
    }

    private int[] getAllowedTargetSlotsArray(Inventory targetInventory, BlockFace incomingFace) {
        if (targetInventory instanceof FurnaceInventory) {
            if (incomingFace == BlockFace.UP) {
                return new int[]{0};
            }
            if (incomingFace != BlockFace.DOWN) {
                return new int[]{1};
            }
            return this.emptyIntArray;
        }
        String cacheKey = targetInventory.getClass().getName() + ":" + targetInventory.getSize() + ":target:" + incomingFace.name();
        return this.slotCache.computeIfAbsent(cacheKey, k -> {
            int size = targetInventory.getSize();
            int[] slots = new int[size];
            for (int i = 0; i < size; ++i) {
                slots[i] = i;
            }
            return slots;
        });
    }

    private boolean isCrafterInventory(Inventory inventory) {
        return inventory.getType() == InventoryType.CRAFTER
                || inventory instanceof CrafterInventory;
    }

    private Crafter getCrafter(Inventory inventory) {
        InventoryHolder holder = inventory.getHolder();
        if (holder instanceof Crafter crafter) {
            return crafter;
        }
        Location location = inventory.getLocation();
        if (location != null) {
            BlockState state = location.getBlock().getState();
            if (state instanceof Crafter crafter) {
                return crafter;
            }
        }
        return null;
    }

    private int[] getAllowedSourceSlotsArray(Inventory sourceInventory, BlockFace fromFace) {
        if (sourceInventory instanceof FurnaceInventory) {
            int[] nArray;
            if (fromFace == BlockFace.DOWN) {
                int[] nArray2 = new int[1];
                nArray = nArray2;
                nArray2[0] = 2;
            } else {
                nArray = this.emptyIntArray;
            }
            return nArray;
        }
        if (this.isCrafterInventory(sourceInventory)) {
            return this.emptyIntArray;
        }
        String cacheKey = sourceInventory.getClass().getName() + ":" + sourceInventory.getSize() + ":source:" + fromFace.name();
        return this.slotCache.computeIfAbsent(cacheKey, k -> {
            int size = sourceInventory.getSize();
            int[] slots = new int[size];
            for (int i = 0; i < size; ++i) {
                slots[i] = i;
            }
            return slots;
        });
    }

    private int moveItemsToInventoryDirect(Inventory inventory, ItemStack sourceStack, int amountToMove, int[] allowedSlots) {
        if (sourceStack == null || amountToMove <= 0 || allowedSlots.length == 0) {
            return 0;
        }
        boolean[] disabledCrafterSlots = null;
        if (this.isCrafterInventory(inventory)) {
            Crafter crafter = this.getCrafter(inventory);
            if (crafter == null) {
                return 0;
            }
            disabledCrafterSlots = new boolean[inventory.getSize()];
            for (int slot = 0; slot < disabledCrafterSlots.length; ++slot) {
                disabledCrafterSlots[slot] = crafter.isSlotDisabled(slot);
            }
        }
        int remaining = amountToMove;
        int maxStackSize = sourceStack.getMaxStackSize();
        ItemStack sourceClone = null;
        boolean needsClone = true;
        for (int slot : allowedSlots) {
            int availableSpace;
            if (remaining <= 0) break;
            if (disabledCrafterSlots != null && disabledCrafterSlots[slot]) {
                continue;
            }
            ItemStack existing = inventory.getItem(slot);
            if (existing == null || existing.getType().isAir()) {
                int transferAmount = Math.min(remaining, maxStackSize);
                if (needsClone) {
                    sourceClone = sourceStack.clone();
                    sourceClone.setAmount(transferAmount);
                    needsClone = false;
                } else {
                    ItemStack toInsert = sourceStack.clone();
                    toInsert.setAmount(transferAmount);
                    sourceClone = toInsert;
                }
                inventory.setItem(slot, sourceClone);
                remaining -= transferAmount;
                sourceClone = null;
                needsClone = true;
                continue;
            }
            if (!existing.isSimilar(sourceStack) || (availableSpace = maxStackSize - existing.getAmount()) <= 0) continue;
            int transferAmount = Math.min(remaining, availableSpace);
            existing.setAmount(existing.getAmount() + transferAmount);
            inventory.setItem(slot, existing);
            remaining -= transferAmount;
        }
        if (disabledCrafterSlots != null) {
            Crafter crafter = this.getCrafter(inventory);
            boolean changed = false;
            if (crafter != null) {
                for (int slot = 0; slot < disabledCrafterSlots.length; ++slot) {
                    if (disabledCrafterSlots[slot] && !crafter.isSlotDisabled(slot)) {
                        crafter.setSlotDisabled(slot, true);
                        changed = true;
                    }
                }
                if (changed && !crafter.update(true, false)) {
                    this.plugin.getLogger().severe("Could not restore disabled Crafter slots at " + crafter.getLocation());
                }
            }
        }
        return amountToMove - remaining;
    }

    private void invalidateInventoryCache(Chunk chunk) {
        int chunkX = chunk.getX();
        int chunkZ = chunk.getZ();
        World world = chunk.getWorld();
        this.inventoryCache.keySet().removeIf(block ->
            block.world().equals(world)
                && Math.abs((block.x() >> 4) - chunkX) <= 1
                && Math.abs((block.z() >> 4) - chunkZ) <= 1
        );
        this.invalidatePushTargetCache(chunk);
    }

    private void invalidateInventoryCache(Block block) {
        this.inventoryCache.remove(this.getBlockKey(block));
        this.invalidatePushTargetCache(block);
        for (BlockFace face : INVENTORY_CACHE_NEIGHBORS) {
            this.inventoryCache.remove(this.getBlockKey(block.getRelative(face)));
        }
    }

    private void invalidatePushTargetCache(Chunk chunk) {
        int chunkX = chunk.getX();
        int chunkZ = chunk.getZ();
        World world = chunk.getWorld();
        this.pushTargetCache.keySet().removeIf(block ->
            block.world().equals(world)
                && Math.abs((block.x() >> 4) - chunkX) <= 1
                && Math.abs((block.z() >> 4) - chunkZ) <= 1
        );
    }

    private void invalidatePushTargetCache(Block block) {
        World world = block.getWorld();
        int x = block.getX();
        int z = block.getZ();
        this.pushTargetCache.keySet().removeIf(source ->
            source.world().equals(world)
                && Math.abs(source.x() - x) <= 2
                && Math.abs(source.z() - z) <= 2
        );
    }

    private BlockKey getBlockKey(Block block) {
        return new BlockKey(block.getWorld(), block.getX(), block.getY(), block.getZ());
    }

    private record BlockKey(World world, int x, int y, int z) {
    }

    private record CachedInventory(Material material, Inventory inventory) {
    }

    private record PushTarget(
        Inventory inventory,
        int[] allowedSlots,
        Block block,
        Material material,
        Block requiredHopper,
        BlockFace incomingFace
    ) {
    }
}
