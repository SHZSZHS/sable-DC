# Building the Forge 1.20.1 mod

## Recommended Windows build

Run the following file from Explorer or a terminal:

```text
build.cmd release
```

The user-installable JAR and its SHA-256 checksum are written to `dist`.
Development-only validation classes and the Sable Test Tools mod are not placed
inside the production JAR.

The bootstrap downloads Microsoft OpenJDK 17 and Gradle 8.14.3 only when a
suitable local copy is unavailable. Both downloads use pinned SHA-256 hashes.
Downloaded tools, Gradle caches and build outputs are ignored by Git.

The Gradle 8.14.3 distribution is fetched from regional mirrors first
(Tencent Cloud, Huawei Cloud, Nanjing University, SUSTech), and only falls back
to `services.gradle.org` when every mirror fails or serves a hash mismatch. All
mirrors host the same signed archive, so the pinned SHA-256 is checked for every
source. Set `SABLE_BUILD_LOG_DIR` to keep the generated build logs outside the
repository.

If the build is launched from a plain source archive rather than a Git checkout,
the public-tree audit no longer treats the missing `.git` directory as an error.

Extract the entire archive before building. Keep `libs/maven` and
`libs/offline-maven` in place. They supply mod dependencies and pinned build
inputs including MCPConfig, InstallerTools, ForgeAutoRenamingTool, and all
three MergeTool artifacts (ordinary, API and fat JAR). See [build tool
sources and licenses](../libs/README.md).

Use a JDK 17 installation and a network connection on the first build.
Gradle still downloads plugins, Forge, Minecraft files and other dependencies.
To keep Gradle caches on the project drive, optionally run
`$env:GRADLE_USER_HOME = Join-Path (Split-Path $PWD -Parent) '.gradle-cache'`
in PowerShell before starting the build. Reuse that location for offline builds.

Available options:

```text
build.cmd release -Offline
build.cmd test
build.cmd quick
build.cmd audit
```

`release` builds the production mod and runs its tests. `test` follows the same
path and also builds Sable Test Tools. `quick` follows the same audited artifact
path but skips the Sable unit-test task for short local iterations. It must not
be used as release evidence. `audit` checks repository contents without
building. `-Offline` requires the JDK, Gradle distribution and all Maven
dependencies to already be available locally.

Forge-generated diagnostic logs are moved outside the repository after each
build. Set the optional `SABLE_BUILD_LOG_DIR` environment variable when those
logs need to be retained in a specific external location; otherwise the system
temporary directory is used.

The unclassified JAR in `forge/build/libs` is the production mod. Files ending
in `-sources.jar` are for source browsing and are not installed as mods. The
repository does not store a Gradle distribution or Wrapper JAR; `build.cmd` is
the supported build entry point. The legacy `build-user-jar.cmd` and
`build-with-test-tools.cmd` names remain as thin compatibility wrappers.

## Runtime dependencies

The build does not download mods into a Minecraft instance. Install the matching
Forge, Create, Flywheel and Veil versions listed in the repository README using
their official distribution channels.
