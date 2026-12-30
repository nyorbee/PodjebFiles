# Podjebfiles

<img src="docs/podjebfiles-icon.png" alt="Podjebfiles" width="128">

**Podjebfiles** is my personal fork of [Material Files](https://github.com/zhanghai/MaterialFiles) – the great open-source file manager for Android – with fixes and options I was missing in the original. All credit for the app itself goes to Hai Zhang and the translators.

Based on Material Files **1.7.5** (commit [`93c3339`](https://github.com/zhanghai/MaterialFiles/commit/93c333960aa897836ba3f215a19d0cb0de494db1), October 2026).

<p>
  <img src="docs/screenshots/menu.png" width="32%" alt="Side menu with the used space, servers and a vault">
  <img src="docs/screenshots/files.png" width="32%" alt="File list with colored tiles and the number of items in folders">
  <img src="docs/screenshots/list.png" width="32%" alt="Whole names and covers of remote MP3 files">
  <img src="docs/screenshots/grid.png" width="32%" alt="Grid with thumbnails of remote photos">
  <img src="docs/screenshots/webdav-qr.png" width="32%" alt="Adding Nextcloud with a QR code">
  <img src="docs/screenshots/settings.png" width="32%" alt="Settings of remote thumbnails">
</p>

<sub>Illustrations with made-up files, drawn after the app's screens. Colors depend on your wallpaper and settings.</sub>

## Changes compared to Material Files

### Nextcloud and other servers
- **Add Nextcloud with a QR code** – no typing of addresses and app passwords, see [below](#adding-nextcloud-with-a-qr-code).
- **Safe uploads** – the server is told the size of the file, and the stored size is checked in the end. When moving, the original is only deleted after that. Dates of files are kept on Nextcloud.
- **Large files on Nextcloud** – files over 10 MB are sent in parts, so a short loss of connection only repeats one part, and limits such as 100 MB per request on Cloudflare don't matter.
- **WebDAV waits longer** – up to 60 seconds for the server to respond instead of 10, for busy home servers.
- **Progress of copying** – copying, moving, extracting and archiving show a window with the file, the percentage and the size. It can be hidden, and the rest is done in the background. The original only shows a notification.
- **Progress when installing an APK from a server** – a window shows how much is downloaded and lets you cancel it. The original shows nothing until the system installer has read the file.
- **Readable server errors** – "The server didn't respond in time" instead of a cut-off `java8.nio.file.FileSystemException…`.

### Thumbnails of remote files
- **Fast covers of MP3 files** – only the beginning of the file is read, where the cover is, instead of many 1 MB pieces from the whole file. The size of the file doesn't matter.
- **Fast photo thumbnails on Nextcloud** – the server is asked for a ready thumbnail. The whole photo is only downloaded if there is none.
- **Remembered on the device** – a thumbnail is only fetched once, also when switching between list and grid. The cache takes up to about 64 MB, the thumbnails not used for the longest time are removed first. *Clear cache* in Android's app settings removes them all.
- **The server isn't choked** – at most 3 remote files are read at a time, and videos one by one.
- **Works the same in the grid** – on many phones the original reads whole remote files there, without any limit.
- **Separate switches** in Settings → Behavior:

| Setting | What it does | Default |
|---|---|---|
| Read remote files for thumbnail | Main switch, remote photos | on |
| Remote audio covers | Covers of remote audio files | off |
| Remote video frames | Frames of remote videos – slow, uses a lot of data | off |

### File list
- **New look** – colored tiles for the types of files, the date on the right and thin lines between files. Folders on the phone show the number of items.
- **Trash** – deleted files on the phone and SD cards go to the trash, from where they can be restored. They are deleted permanently after 30 days, or after a time that you choose. Deleting shows no question, only an *Undo* button. *Delete permanently* is a separate item in the menu. Files on servers and in vaults are deleted at once.
- **Side menu in sections** – locations, folders and bookmarks can be collapsed. Storage of the phone shows how much is used, and servers show their address. Nextcloud and other WebDAV servers show their used space.
- **Whole file names** – names wrap instead of being cut. Settings → Interface → *Lines for a file name in the list*: 1 line, up to 2, up to 3 or the whole name (default). With 1 line, the original shortening / scrolling options apply.

### Cryptomator vaults
- **Open vaults in the app** – on the phone, Nextcloud, SFTP or a network drive. Go to the folder of the vault, or use *Add storage → Cryptomator vault*. Add, view, play, edit, rename, move and delete files as in any other folder.
- **Automatic locking** – after a number of minutes without use that you choose, or never. See *Settings → Cryptomator vaults*.
- **Edit in other apps** – text editors and office apps can save directly to a vault or a server. The vault isn't locked automatically while such a file is open.
- **Careful with your files** – written files only replace old ones when they are complete, and changes are ordered so that a lost connection doesn't make files unreachable. Still, keep a backup of important vaults.
- **Password** – entered each time, or remembered if you tick it, optionally with a fingerprint. A remembered password is encrypted with a key that can't leave the phone.
- Files are decrypted on the phone, and thumbnails from a vault are only kept in memory. The encryption itself is done by [CryptoLib](https://github.com/cryptomator/cryptolib) from the authors of Cryptomator.
- This isn't an official app of Cryptomator.

### Security
- **SFTP** – the app remembers the key of each server, and refuses to connect when it changes.
- **Android's backup** – settings with passwords are no longer copied to your Google account. Use the encrypted export instead.

### Backup of settings
- **Export and import** – Settings → Backup. Servers with passwords, bookmarks and all options in one file, encrypted with your password (AES-256). Folders added as *External storage* need to be added again on another phone.

### Name, look, privacy
- Name **Podjebfiles**, application ID `pl.nyorbee.podjebfiles`, own pixel-art icon, own About screen.
- **No Firebase** – analytics and crash reporting are removed.

The full list with files is in [docs/FORK_CHANGES.md](docs/FORK_CHANGES.md).

## Adding Nextcloud with a QR code

1. In Nextcloud in a browser: **Settings → Security**, create a new app password and choose **Show QR code for mobile apps**.
2. In Podjebfiles: menu → **Add storage** → **WebDAV server** → **Scan Nextcloud QR code**.
3. Address, path, login and password are filled in. Tap **Connect and add**.

The scanner works without Google services, and the camera is only used for this. If you log in to Nextcloud with an e-mail address, replace it in the path with your user name.

## Installing

Ready-made APK files are under [Releases](https://github.com/nyorbee/Podjebfiles/releases). Podjebfiles has its own application ID, so it installs **next to** Material Files. Servers and settings of Material Files are not carried over, you need to add them again.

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
