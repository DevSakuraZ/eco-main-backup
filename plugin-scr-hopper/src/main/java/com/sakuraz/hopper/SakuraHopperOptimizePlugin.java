package com.sakuraz.hopper;

import com.sakuraz.hopper.commands.HopperCommand;
import com.donuthoppers.config.ConfigManager;
import com.donuthoppers.locale.MessageManager;
import com.sakuraz.hopper.manager.HopperManager;
import com.donuthoppers.shadow.org.bstats.bukkit.Metrics;
import org.bukkit.plugin.java.JavaPlugin;

public final class SakuraHopperOptimizePlugin extends JavaPlugin {
    private ConfigManager configManager;
    private MessageManager messageManager;
    private HopperManager hopperManager;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        migrateConfig();
        saveResource("messages.yml", false);
        configManager = new ConfigManager(this);
        messageManager = new MessageManager(this);
        hopperManager = new HopperManager(this, configManager);
        getCommand("hoppers").setExecutor(
                new HopperCommand(this, configManager, messageManager, hopperManager));
        new Metrics(this, 31919);
        hopperManager.initialize();

        if (getConfig().getBoolean("debug", false)) {
            getLogger().info("SakuraHopperOptimize running in debug mode");
        }
        getLogger().info("SakuraHopperOptimize enabled with multiplier " + configManager.getSpeedMultiplier() + "x.");
    }

    private void migrateConfig() {
        boolean changed = false;
        if (getConfig().getInt("hopper-process-interval-ticks", 3) <= 1) {
            getConfig().set("hopper-process-interval-ticks", 3);
            changed = true;
        }
        for (String key : new String[] {
                "chunk-limit-enabled",
                "chunk-placement-limit",
                "chunk-limit-message"
        }) {
            if (getConfig().contains(key)) {
                getConfig().set(key, null);
                changed = true;
            }
        }
        if (changed) {
            saveConfig();
        }
    }

    @Override
    public void onDisable() {
        if (hopperManager != null) {
            hopperManager.shutdown();
        }
    }

    public ConfigManager getConfigManager() {
        return configManager;
    }

    public MessageManager getMessageManager() {
        return messageManager;
    }
}
