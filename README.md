# Podjebfiles

<img src="docs/podjebfiles-icon.png" alt="Podjebfiles" width="128">

**Podjebfiles** is my personal fork of [Material Files](https://github.com/zhanghai/MaterialFiles) – the great open-source file manager for Android – with fixes and options I was missing in the original. All credit for the app itself goes to Hai Zhang and the translators.

Based on Material Files **1.7.5** (commit [`93c3339`](https://github.com/zhanghai/MaterialFiles/commit/93c333960aa897836ba3f215a19d0cb0de494db1), October 2026).

## Changes compared to Material Files

- **Whole file names in the list** – names wrap instead of being cut. Settings → Interface → *Lines for a file name in the list*: 1 line, up to 2, up to 3 or the whole name (default). With 1 line, the original shortening / scrolling options apply.
- **Add Nextcloud with a QR code** – in the WebDAV server form, scan the QR code that Nextcloud shows for a new app password (*Settings → Security*), and address, path, login and password are filled in. The camera is only used for this.
- **WebDAV waits longer** – up to 60 seconds for the server to respond instead of 10, for busy home servers (e.g. Nextcloud).
- **Fast remote thumbnails** – covers of remote MP3 files are read with one short request instead of many, photos on Nextcloud use the thumbnails made by the server, and both are remembered on the device. At most 3 files are read at a time, so the server isn't choked.
- **Separate switches for audio covers and video frames** – Settings → Behavior → *Remote audio covers* and *Remote video frames*. Both off by default. Videos are read one at a time, so they don't hold up covers and photos.
- **Readable server errors** – "The server didn't respond in time" instead of a cut-off `java8.nio.file.FileSystemException…`.
- **No Firebase** – analytics and crash reporting are removed.
- **Name and look** – name Podjebfiles, application ID `pl.nyorbee.podjebfiles`, own pixel-art icon, own About screen.

The full list with files is in [docs/FORK_CHANGES.md](docs/FORK_CHANGES.md).

## Installing

Ready-made APK files are under [Releases](https://github.com/nyorbee/Podjebfiles/releases). Podjebfiles has its own application ID, so it installs **next to** Material Files. Servers and settings are not carried over, you need to add them again.

## Building

Android Studio, *Build → Generate Signed APK*, variant `release`. Or put the key data in `signing.properties` (see `signing.properties.example`) and run `./gradlew assembleRelease`. Updating the app on a phone requires the same signing key.

## Credits and license

- Copyright © 2018 Hai Zhang – original app: [github.com/zhanghai/MaterialFiles](https://github.com/zhanghai/MaterialFiles)
- Changes © 2026 nyorbee – listed above, full history in the git log of this repository.

Like Material Files, Podjebfiles is free software under the [GNU General Public License v3](LICENSE), **without any warranty**. The source code of every released APK is available in this repository. Third-party libraries keep their own licenses – listed in the app under About → Licenses.

Podjebfiles is **not affiliated with or supported by the author of Material Files** – please report problems [here](https://github.com/nyorbee/Podjebfiles/issues), not to him.

Privacy: [PRIVACY.md](PRIVACY.md).

---

<sub>Created by IT Guy · [itguy.com.pl](https://itguy.com.pl) · [GitHub](https://github.com/nyorbee) · [Facebook](https://www.facebook.com/ajtiguy)</sub>
