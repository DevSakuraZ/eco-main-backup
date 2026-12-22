# SakuraHopperOptimize

[![Paper](https://img.shields.io/badge/Paper-1.21.11-blue?style=flat-square&logo=minecraft&logoColor=white)](https://papermc.io/)
[![Java bytecode](https://img.shields.io/badge/Java%20bytecode-17-orange?style=flat-square&logo=openjdk&logoColor=white)](https://www.oracle.com/java/)
[![Version](https://img.shields.io/badge/Version-2.2.29-brightgreen?style=flat-square)](./pom.xml)

SakuraHopperOptimize is a Sakura server plugin based on DonutHoppers, with optimized hopper processing and inventory transfers. It tracks hoppers in loaded chunks and distributes processing across server ticks. The build replaces the original plugin entry point and hopper manager with Sakura's implementations.

## Features

- Configurable hopper transfer speed multiplier.
- Configurable hopper processing interval.
- `/hoppers info` to display the plugin version and configured multiplier.
- `/hoppers reload` to reload hopper settings and messages.
- Optional debug logging for hopper processing timings.
- English message and configuration resources that are saved on first startup.

## Requirements

- Paper 1.21.11 or a compatible server.
- JDK 21 or newer to run the Maven build; generated plugin classes target Java 17 bytecode.
- Apache Maven 3.9 or newer.
- The original `donut-hoppers-2.2.3-debug.jar`, placed in the repository root beside `plugin-scr-hopper/`.

The original DonutHoppers JAR is a local build dependency and is intentionally not included in this repository.

## Build

From the repository root:

```powershell
Set-Location .\plugin-scr-hopper
mvn package
```

The completed plugin JAR is written to:

```text
SakuraHopper-Build/2.2.29/SakuraHopperOptimize-2.2.29.jar
```

## Configuration

The default `config.yml` sets a 12x speed multiplier and processes hoppers every 3 server ticks. The `debug` option enables additional processing diagnostics.

Permissions:

| Permission | Description | Default |
|:---|:---|:---:|
| `hoppers.info` | View plugin status and multiplier | Everyone |
| `hoppers.reload` | Reload configuration and messages | Operators |

## Source layout

```text
src/main/java/com/sakuraz/hopper/
├── SakuraHopperOptimizePlugin.java
├── commands/HopperCommand.java
└── manager/HopperManager.java
src/main/resources/
├── config.yml
├── messages.yml
└── plugin.yml
```

See the [repository README](../README.md) for details on the other Sakura server plugin and Discord push summaries.
