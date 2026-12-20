import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import org.bukkit.Material;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDropItemEvent;

final class BlockBreakable extends SakuraZSuiteModule implements Listener {
   private Set<Material> breakableBlocks = Set.of();

   BlockBreakable(SakuraZSuite suite) {
      super(suite, "BlockBreakable");
   }

   @Override
   public void onEnable() {
      this.saveDefaultConfig();
      this.loadBreakableBlocks();
      this.getServer().getPluginManager().registerEvents(this, this.suite);
   }

   @Override
   protected void onConfigReload() {
      this.loadBreakableBlocks();
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
   public void onBlockBreak(BlockBreakEvent event) {
      if (this.breakableBlocks.contains(event.getBlock().getType())) {
         event.setCancelled(false);
         event.setDropItems(false);
         event.setExpToDrop(0);
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
   public void onBlockDrop(BlockDropItemEvent event) {
      if (this.breakableBlocks.contains(event.getBlockState().getType())) {
         event.setCancelled(true);
      }
   }

   private void loadBreakableBlocks() {
      TreeSet<Material> configuredBlocks = new TreeSet<>();
      for (String value : this.getConfig().getStringList("breakable-blocks")) {
         Material material = Material.matchMaterial(value.strip().toUpperCase(Locale.ROOT));
         if (material == null || !material.isBlock() || material.isAir()) {
            throw new IllegalStateException("Invalid block in BlockBreakable config: " + value);
         }

         configuredBlocks.add(material);
      }

      this.breakableBlocks = Set.copyOf(configuredBlocks);
   }
}
