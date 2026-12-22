<div align="center">

# SakuraMainEconomy

### A complete economy ecosystem for modern Paper servers

[![Java](https://img.shields.io/badge/Java-25-orange?style=for-the-badge&logo=openjdk&logoColor=white)](https://www.oracle.com/java/)
[![Paper](https://img.shields.io/badge/Paper-1.21.11-blue?style=for-the-badge&logo=minecraft&logoColor=white)](https://papermc.io/)
[![Maven](https://img.shields.io/badge/Maven-3.9+-red?style=for-the-badge&logo=apachemaven&logoColor=white)](https://maven.apache.org/)
[![Version](https://img.shields.io/badge/Version-1.0.477-brightgreen?style=for-the-badge)](./plugin-scr-eco/pom.xml)

**One plugin JAR. A modular server economy. Built for performance.**

</div>

---

## What is SakuraMainEconomy?

SakuraMainEconomy is a feature-rich Minecraft server suite for Paper. Its modules cover economy, shops, ranks, teams, homes, orders, auctions, kits, statistics, moderation, and much more while remaining packaged as one plugin JAR.

## Highlights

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
└── README.md
```

## Quick start

### Requirements

- JDK 25
- Apache Maven 3.9+
- Paper 1.21.11 or a compatible server build

### Build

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
SakuraMainEco/Builds/1.0.477/SakuraMainEconomy-1.0.477.jar
```

## Project structure

The plugin keeps runtime class names compatible with the existing base plugin JAR while organizing source code by module. Feature resources are stored alongside the Java implementation under `src/main/resources/modules/<feature>/`.

## Configuration

Most module settings and messages are available under:

```text
plugin-scr-eco/src/main/resources/modules/
```

The resulting runtime data is stored in the server's `Modules/` directory. Money and Shards use an SQLite database for local state, with pending balance changes written asynchronously.

## Discord push notifications

Pushes to `main` that change files under `plugin-scr-eco/` are summarized in Discord with commit count, changed-file count, additions, deletions, and short lists of changed files and commits.

To enable notifications, add a repository Actions secret named `DISCORD_WEBHOOK_URL` containing the Discord channel webhook URL:

1. Open the repository's **Settings → Secrets and variables → Actions**.
2. Choose **New repository secret**.
3. Set the name to `DISCORD_WEBHOOK_URL` and paste the webhook URL as its value.

The URL is read from GitHub Actions secrets and is not stored in the repository.

## Documentation

- [Plugin README](./plugin-scr-eco/README.md)
- [Maven configuration](./plugin-scr-eco/pom.xml)
- [PowerShell build script](./plugin-scr-eco/scripts/build.ps1)

---

<div align="center">

**SakuraMainEconomy** - built for the Sakura server experience.

</div>
