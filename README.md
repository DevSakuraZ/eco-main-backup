<div align="center">

# Sakura Server Plugins

### Modular plugins for modern Paper servers

[![Java](https://img.shields.io/badge/Java-25-orange?style=for-the-badge&logo=openjdk&logoColor=white)](https://www.oracle.com/java/)
[![Paper](https://img.shields.io/badge/Paper-1.21.11-blue?style=for-the-badge&logo=minecraft&logoColor=white)](https://papermc.io/)
[![Maven](https://img.shields.io/badge/Maven-3.9+-red?style=for-the-badge&logo=apachemaven&logoColor=white)](https://maven.apache.org/)

**Two focused projects for the Sakura server experience.**

</div>

---

## Projects

| Project | Description | Java |
|:---|:---|:---:|
| [SakuraMainEconomy](./plugin-scr-eco/) | Modular economy and server suite: shops, ranks, teams, homes, orders, auctions, kits, moderation, and more. | 25 |
| [SakuraHopperOptimize](./plugin-scr-hopper/) | Optimized hopper processing and inventory transfers for the Sakura server | 17 bytecode |

Each project has its own Maven configuration and build requirements.

### SakuraMainEconomy highlights

| Feature | Description |
|:---|:---|
| Economy | Multiple currencies, transfers, balances, stats, and Vault integration |
| Trading | Shop, secret shop, auction house, and order modules |
| Player Systems | Homes, RTP, friends, teams, TPA, kits, and ender chest |
| Progression | Ranks, shards, leaderboard, redeem, and bounty systems |
| Server Tools | Scoreboard, staff manager, ban, vanish, join messages, and world rules |
| Integrations | PlaceholderAPI, TAB, EssentialsX, WorldEdit, WorldGuard, and PacketEvents |
| Persistence | SQLite-backed economy and asynchronous balance batching |

## Repository layout

```text
eco-main-backup/
├── plugin-scr-eco/
│   ├── src/
│   │   ├── main/java/
│   │   │   ├── core/                 # Shared suite infrastructure
│   │   │   ├── modules/<feature>/    # Feature implementations
│   │   │   └── net/sakuraz/          # Public APIs
│   │   └── main/resources/
│   │       ├── plugin.yml
│   │       └── modules/<feature>/    # Config and message files
│   ├── lib/                          # Local build dependencies
│   ├── scripts/build.ps1             # Maven build script
│   └── pom.xml                       # Maven build configuration
├── plugin-scr-hopper/
│   ├── src/main/java/                # Hopper plugin sources
│   ├── src/main/resources/           # Plugin descriptor and config
│   └── pom.xml                       # Maven build configuration
└── README.md
```

## Quick start

### Requirements

- JDK 25 for SakuraMainEconomy; JDK 21+ for the hopper build (which targets Java 17 bytecode)
- Apache Maven 3.9+
- Paper 1.21.11 or a compatible server build

### Build SakuraMainEconomy

From the repository root:

```powershell
.\plugin-scr-eco\scripts\build.ps1
```

The build script can also be started from inside the plugin directory:

```powershell
Set-Location .\plugin-scr-eco
.\scripts\build.ps1
```

The generated JAR is written to:

```text
SakuraMainEco/Builds/1.0.495/SakuraMainEconomy-1.0.495.jar
```

### Build SakuraHopperOptimize

The hopper project is a Maven project:

```powershell
Set-Location .\plugin-scr-hopper
mvn package
```

The hopper project requires the original `donut-hoppers-2.2.3-debug.jar` beside the plugin folders at the repository root. The dependency JAR is not included in this repository; provide it locally before building. Its Maven build compiles the Sakura replacements and combines them with that original plugin JAR. The result is written to:

```text
SakuraHopper-Build/2.2.29/SakuraHopperOptimize-2.2.29.jar
```

In game, use `/hoppers info` to see the plugin version and hopper speed multiplier, or `/hoppers reload` to reload the configuration. Reload requires `hoppers.reload`; the info command requires `hoppers.info`.

## SakuraMainEconomy structure

The economy plugin keeps runtime class names compatible with its existing base plugin JAR while organizing source code by module. Feature resources are stored alongside the Java implementation under `src/main/resources/modules/<feature>/`.

## Configuration

Most module settings and messages are available under:

```text
plugin-scr-eco/src/main/resources/modules/
```

The resulting runtime data is stored in the server's `Modules/` directory. Money and Shards use an SQLite database for local state, with pending balance changes written asynchronously.

The balance flush interval can be configured in `Modules/Currency/config.yml`:

```yaml
persistence:
  # 20 ticks = 1 second
  balance-flush-ticks: 20
```

## Discord push notifications

Pushes to `main` that change files under `plugin-scr-eco/` or `plugin-scr-hopper/` are summarized in Discord with commit count, changed-file count, additions, deletions, and short lists of changed files and commits.

To enable notifications, add a repository Actions secret named `DISCORD_WEBHOOK_URL` containing the Discord channel webhook URL:

1. Open the repository's **Settings → Secrets and variables → Actions**.
2. Choose **New repository secret**.
3. Set the name to `DISCORD_WEBHOOK_URL` and paste the webhook URL as its value.

The URL is read from GitHub Actions secrets and is not stored in the repository.

## Documentation

- [SakuraMainEconomy README](./plugin-scr-eco/README.md)
- [SakuraMainEconomy Maven configuration](./plugin-scr-eco/pom.xml)
- [SakuraMainEconomy build script](./plugin-scr-eco/scripts/build.ps1)
- [SakuraHopperOptimize Maven configuration](./plugin-scr-hopper/pom.xml)
- [SakuraHopperOptimize README](./plugin-scr-hopper/README.md)

---

<div align="center">

**Sakura Server Plugins** - built for the Sakura server experience.

</div>
