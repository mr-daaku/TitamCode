# Third-Party Notices

TitanCode v0.2.0 incorporates or integrates with the following third-party open-source software components.

## Bundled / Referenced Runtime & Compression Libraries

### Apache Commons Compress (`org.apache.commons:commons-compress:1.27.1`)
- **License**: Apache License 2.0
- **Usage**: Safe streaming TAR extraction and `.titanpack` archive handling (`RuntimeInstaller.kt`, `LanguagePackManager.kt`).
- **Source**: https://commons.apache.org/proper/commons-compress/

### Tukaani XZ for Java (`org.tukaani:xz:1.10`)
- **License**: Zero-Clause BSD / Public Domain (0BSD)
- **Usage**: `.tar.xz` decompression for the Debian rootfs archive.
- **Source**: https://tukaani.org/xz/java.html

## External Runtime Artifacts (Built via CI / Scripts, Not Bundled in AI Studio APK)

### PRoot (`libproot.so`, `libproot-loader.so`)
- **License**: GNU General Public License v2.0 (GPL-2.0)
- **Usage**: Unprivileged `chroot`, `mount --bind`, and `binfmt_misc` emulation for executing Debian 13 inside Android app space.
- **Source**: https://github.com/proot-me/proot (Termux fork recommended for Android compatibility: https://github.com/termux/proot)
- **Compliance Note**: When distributing APKs containing compiled `libproot.so` / `libproot-loader.so`, corresponding source code and any patches must be provided alongside the release in accordance with GPL-2.0.

### Debian 13 (`trixie`, `arm64`)
- **License**: DFSG-compliant open-source licenses (individual package licenses in `/usr/share/doc/*/copyright` inside the rootfs).
- **Source**: https://www.debian.org/

### PowerShell 7 (`pwsh`)
- **License**: MIT License
- **Usage**: Default optional shell profile inside the Debian rootfs.
- **Source**: https://github.com/PowerShell/PowerShell

### AndroidX, Jetpack Compose, Material 3, Kotlin Coroutines, Kotlinx Serialization
- **License**: Apache License 2.0
- **Source**: https://developer.android.com/jetpack

### Bundled Fonts
- **JetBrains Mono**: SIL Open Font License 1.1 (https://www.jetbrains.com/lp/mono/)
- **Fira Code**: SIL Open Font License 1.1 (https://github.com/tonsky/FiraCode)
- **IBM Plex Mono**: SIL Open Font License 1.1 (https://github.com/IBM/plex)
