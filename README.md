## Sable for 1.20.1 Forge

This repository contains an unofficial 1.20.1 Forge adaptation of
[Sable](https://github.com/ryanhcode/sable).

This port not affiliated with or endorsed by the upstream team.

This port has only been partially tested in [DeceasedCraft](https://www.curseforge.com/minecraft/modpacks/deceasedcraft) under 1.20.1 Forge 47.4.10; other modpacks are untested. The game may crash at any time or corrupt saved worlds, so use it with caution and back up your worlds.

Requirements: 

- Minecraft 1.20.1
- Forge 47.4.0
- Veil 1.0.0.296
- Java 17

## Build this port

Extract the complete source ZIP or clone the repository. From the root in Windows
PowerShell, run `.\build.cmd release`. The installable file is
`dist/sable-forge-1.20.1-2.0.6.jar`. See [Building](docs/BUILDING.md) for details.

Use JDK 17 for the mod. NeoFormRuntime also needs a JDK 21 toolchain.
Gradle can provision it via Foojay. If that service is unavailable, install
both JDKs locally and point `JAVA_HOME` at JDK 17.

Keep both Maven directories under `libs/`. The first build needs internet access
for Gradle, plugins, Minecraft, Forge and remaining Maven dependencies.
No custom Gradle init script or pre-existing dependency cache is required.

The download links below are for the upstream 1.21.1 release, not this port.

## Upstream README

<p align="center"><img src="./.idea/icon.png" alt="Logo" width="200"></p>
<h1 align="center">Sable<br>
<div align="center">
   <a href="https://discord.gg/createaeronautics">
        <img alt="Discord" src="https://img.shields.io/discord/937435293294919690?style=flat&logo=discord&label=Discord&color=5865F2">
    </a>
    <a href="https://modrinth.com/mod/sable">
        <img src="https://img.shields.io/modrinth/dt/sable?logo=modrinth&amp;label=&amp;suffix=%20&amp;style=flat&amp;color=242629&amp;labelColor=5CA424&amp;logoColor=1C1C1C" alt="Modrinth Download"/>
    </a>
    <a href="https://www.curseforge.com/minecraft/mc-mods/sable">
        <img src="https://img.shields.io/curseforge/dt/1312371?logo=curseforge&amp;label=&amp;suffix=%20&amp;style=flat&amp;color=242629&amp;labelColor=F16436&amp;logoColor=1C1C1C" alt="CurseForge Download"/>
    </a>
</div>
</h1>

<p>Sable is an intrusive library mod for Minecraft that adds my take on interactive moving block structures, called "sub-levels". Sub-levels contain normal Minecraft chunks, entities, and block-entities, but exist at a separate dynamic position and orientation within Minecraft levels. My goal is to maximize compatibility, performance, and immersion of interacting with sub-levels, as simply as possible.</p>

### Compatibility Warning

Sable is an incredibly intrusive mod. It makes extensive use of mixins, and is prone to extensive compatibility issues
with other mods.

### Thanks

- Dimforge maintainers and contributors for their amazing work on the Rapier physics engine, included in the default
  physics pipeline
- Eriksonn for the sub-level splitting region algorithm, floating blocks, and amazing math wizardry
- Ocelot for the fancy sub-level renderer and an incredible amount of optimization and API help
- Cyvack for many Create compatibility fixes and features, assembly help, and general development
- BeeIsYou for lift math, compatibility fixes, bug-fixes, and lots of general development
- KyanBirb for assets, compatibility fixes, bug-fixes and lots of general development
- Cake for bug-fixes and general development help
- Rhyguy1 for morale

### Licensing

Unless otherwise stated, all content in this repository is licensed under [Polyform Shield License 1.0.0](LICENSE.md) by
RyanHCode.
