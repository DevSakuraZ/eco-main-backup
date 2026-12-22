# SakuraMainEconomy Plugin

<div align="center">

[![Version](https://img.shields.io/badge/Release-1.0.494-brightgreen?style=flat-square)](./pom.xml)
[![Java](https://img.shields.io/badge/Java-25-orange?style=flat-square&logo=openjdk&logoColor=white)](https://www.oracle.com/java/)
[![Build](https://img.shields.io/badge/Build-Maven-red?style=flat-square&logo=apachemaven&logoColor=white)](https://maven.apache.org/)

**One JAR. Many modules. A complete server economy.**

</div>

## Overview

SakuraMainEconomy is a modular Paper plugin built to deliver economy, trading, progression, social features, staff tools, and server integrations in a single plugin JAR.

The project preserves compatibility with the existing plugin class layout: feature code is grouped into source folders, but legacy runtime class names remain intact.

## Core systems

- **Economy:** currencies, balances, transfers, statistics, and Vault
- **Trading:** shop, secret shop, auction house, and order systems
- **Player tools:** homes, RTP, friends, teams, TPA, kits, and expanded ender chest
- **Progression:** ranks, shards, leaderboards, redeem, bounty, and media
- **Moderation:** ban, mute, kick, staff manager, vanish, and world rules
- **Experience:** scoreboard, join messages, combat, settings, and night vision
- **Server integrations:** TAB, PlaceholderAPI, EssentialsX, WorldEdit, WorldGuard, and PacketEvents

## Project layout

```text
plugin-scr-eco/
├── src/main/java/
│   ├── core/                 # Shared suite infrastructure
│   ├── modules/<feature>/    # Module implementations
│   └── net/sakuraz/          # Public APIs
├── src/main/resources/
│   ├── plugin.yml
│   └── modules/<feature>/    # Module configuration and messages
├── lib/                      # Bundled system dependencies
├── scripts/build.ps1         # Maven build script
└── pom.xml                   # Maven configuration
```

## Requirements

| Requirement | Version |
|:---|:---|
| Java | JDK 25 |
| Maven | 3.9 or newer |
| Server | Paper 1.21.11 or compatible |

## Build

### PowerShell

```powershell
.\scripts\build.ps1
```

Or from the repository root:

```powershell
.\plugin-scr-eco\scripts\build.ps1
```

### Maven

```powershell
mvn clean package
```

The build patches the compiled module classes and resources into the base JAR. The result is written under:

```text
SakuraMainEco/Builds/1.0.494/
```

The output JAR uses the project name:

```text
SakuraMainEconomy-1.0.494.jar
```

## Configuration

Source configurations and messages are organized at:

```text
src/main/resources/modules/
```

The plugin creates runtime module data inside the server's `Modules/` directory. Money and Shards are cached in memory and persisted through SQLite; changed balances are batch-written asynchronously.

The balance flush interval is configurable in `Modules/Currency/config.yml`:

```yaml
persistence:
  # 20 ticks = 1 second
  balance-flush-ticks: 20
```

Missing runtime keys are restored from bundled defaults. If a runtime YAML file is malformed, the loader logs the file/key problem and continues with bundled defaults instead of resetting the file.

## Included dependencies

The Maven build uses both downloaded dependencies and the repository's local JAR dependencies:

- `SakuraMainEconomy-1.0.285.jar`
- `TAB.v6.2.1.jar`

## Back to repository

Push notifications for plugin updates are described in the [repository README](../README.md#discord-push-notifications).

See the [repository README](../README.md) for the complete project overview.
