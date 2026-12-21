# SakuraMainEconomy

SakuraMainEconomy is built as one Paper plugin JAR. Feature code and its
configuration are grouped by module while keeping the existing runtime class
names compatible with the base plugin JAR.

## Project layout

- `src/main/java/core/` contains shared suite and support code.
- `src/main/java/modules/<feature>/` contains feature code grouped by module.
- `src/main/java/net/` contains packaged public APIs.
- `src/main/resources/plugin.yml` contains the Bukkit plugin descriptor.
- `src/main/resources/modules/<feature>/` contains module configuration and messages.
- `lib/` contains local JAR dependencies required by the build.
- `scripts/build.ps1` runs the Maven package build.
- Money and Shards are cached in memory and persisted to `Modules/Data/data.db`;
  legacy balances in `Modules/Currency/balances.yml` are imported on first startup.
  Changed balances are batch-written asynchronously once per second, with pending
  updates flushed during shutdown. Other economy state is stored separately in
  `Modules/Currency/economy-state.yml`.

Most feature classes intentionally remain in Java's default package because
the build patches them into the existing base JAR. Their source folders provide
organization without changing class names or plugin behavior.

## Build

Requirements: JDK 25 and Apache Maven 3.9 or newer.

Run from PowerShell:

```powershell
.\scripts\build.ps1
```

The resulting `SakuraMainEconomy-<version>.jar` is written to
`..\Builds\<version>\`.
