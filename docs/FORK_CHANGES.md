# Podjebfiles – list of changes against Material Files

Checklist for merging a new Material Files release: everything here must still be present (and working) after the merge. Keep it updated with every change that goes into a release.

- Upstream base: Material Files 1.7.5 + later commits, commit `93c3339` ("Fix SMB scanning dropping servers and use Flows instead")
- Remotes: `origin` = github.com/nyorbee/Podjebfiles, `upstream` = zhanghai/MaterialFiles
- Comments in the code that start with `Podjebfiles:` mark our changes.

## Merging a new version

1. `git fetch upstream --tags`, then merge the upstream tag on a new branch (not straight on `main`).
2. Conflicts: keep our side for everything listed below, take theirs for the rest.
3. Set `UPSTREAM_VERSION_CODE` in `app/build.gradle` to the upstream `versionCode`. Without it, upstream's settings upgrades (`AppUpgrader.kt`) don't run.
4. Raise our own `versionCode` and set `versionName`, e.g. `1.1 (Material Files 1.8.0)`.
5. Upstream changes to files we deleted (`fastlane`, `nonfree`, `google-services.json`): keep them deleted. No `//#ifdef NONFREE` block may come back.
6. Translations: `app_name` must only exist in `values/strings.xml`.

## Identity and build

| Change | Files |
|---|---|
| Application ID `pl.nyorbee.podjebfiles`, own version numbers, `UPSTREAM_VERSION_CODE`. The code package (`namespace`) stays `me.zhanghai.android.files` on purpose, the native code depends on it and merges stay easy | `app/build.gradle`, `AppUpgrader.kt`, `xml/shortcuts.xml` (`targetPackage`) |
| Name Podjebfiles | `values*/strings.xml` |
| Icon, monochrome icon, TV banner | `mipmap-*/launcher_icon*`, `drawable/launcher_icon_monochrome.xml`, `drawable-xhdpi/banner.png`, `docs/podjebfiles-icon.png` |
| Firebase removed | `app/build.gradle`, `AndroidManifest.xml`, `AppInitializers.kt`, `nonfree/`, `google-services.json` |
| Upstream store texts, brand graphics and Chinese README removed | `fastlane/`, `art/`, `README_zh-CN.md` |

## About, license, docs

| Change | Files |
|---|---|
| "Created by IT Guy" banner (left Facebook, right GitHub), website, our source code, "Based on Material Files", our privacy policy. The original author card stays | `AboutFragment.kt`, `about_fragment.xml`, `about_created_banner.xml`, `created_banner_half_highlight.xml`, `drawable-nodpi/created.png` |
| Podjebfiles entry in the licenses, Material Files entry stays | `raw/licenses.xml` |
| Own documents | `README.md`, `PRIVACY.md`, `SECURITY.md`, this file |

## Features and fixes

| Change | Files |
|---|---|
| File name lines in the list (key `key_file_name_lines`, default whole name) | `FileNameLines.kt`, `FileListAdapter.kt`, `FileListFragment.kt`, `file_item_list.xml`, `Settings.kt`, `xml/settings.xml` |
| Nextcloud QR code in the WebDAV server form (1.1), adds the `CAMERA` permission and the `zxing-android-embedded` library | `NextcloudLoginQrCode.kt`, `ScanQrCodeActivity.kt` (every activity must extend `AppActivity`, the library's own one crashes the app), `scan_qr_code_activity.xml`, `EditWebDavServerFragment.kt`, `edit_webdav_server_fragment.xml`, `AndroidManifest.xml`, `app/build.gradle`, `raw/licenses.xml` |
| WebDAV timeouts: 15 s connect, 60 s read / write | `provider/webdav/client/Client.kt` |
| At most 3 remote thumbnails at a time, images downloaded to the cache first | `PathAttributesFetcher.kt` |
| Fast remote thumbnails (1.2): MP3 cover from the ID3 tag at the beginning of the file, Nextcloud previews for the rest, cache of 64 MB | `Id3CoverReader.kt`, `RemoteThumbnailCache.kt`, `ChunkedRangeInputStream.kt`, `Client.kt`, `PathAttributesFetcher.kt` |
| Remote files in the grid use the same way as in the list (upstream only up to 512 x 384 px) (1.2.1) | `PathAttributesFetcher.kt` |
| Separate switches for remote audio (key `key_read_remote_media_for_thumbnail`) and video (key `key_read_remote_video_for_thumbnail`, 1.2.1), both default off | `RemoteThumbnailExtensions.kt`, `FileItemExtensions.kt`, `PathAttributesFetcher.kt`, `Settings.kt`, `xml/settings.xml` |
| Safe WebDAV uploads (1.3): known size, check of the stored size, parts of 10 MB on Nextcloud, nothing stored after cancelling, date kept on Nextcloud | `UploadOutputStream.kt`, `WebDavUploader.kt`, `NextcloudUrls.kt`, `AbortableOutputStream.kt`, `Client.kt`, `FileByteChannel.kt`, `ForeignCopyMove.kt`, `WebDavCopyMove.kt` |
| Encrypted export and import of settings (1.3) | `SettingsBackup.kt`, `SettingsBackupFile.kt`, `BackupPasswordDialogFragment.kt`, `backup_password_dialog.xml`, `SettingsPreferenceFragment.kt`, `AppUpgrader.kt`, `xml/settings.xml` |
| Cryptomator vaults (1.4) | `provider/cryptomator/*`, `VaultPasswordDialog*.kt`, `OpenVaultDialogFragment.kt`, `CryptomatorVault.kt`, `AddCryptomatorVault*.kt`, `EditCryptomatorVault*.kt`, `VaultLockDialogFragment.kt`, `FileListFragment.kt`, `PathExtensions.kt`, `TrailData.kt`, `PathAttributesFetcher.kt`, `proguard-rules.pro` |
| SFTP host keys are remembered and checked (1.4) | `SftpHostKeys.kt`, `sftp/client/Client.kt`, `EditSftpServerViewModel.kt` |
| Progress window when an APK from a server is installed or a file from an archive is opened (1.4) | `FileListFragment.kt`, `OpenFileProgressLiveData.kt`, `OpenFileProgressDialog.kt`, `FileJobs.kt` |
| The same window when files are copied, moved, extracted or archived (1.5.2) | `OpenFileProgressLiveData.kt`, `OpenFileProgressDialog.kt`, `FileJobs.kt`, `FileJob.kt` |
| Files on servers and in vaults can be edited in other apps, unfinished files are not sent (1.4.2) | `FileProvider.kt`, `SequentialWriteByteChannel.kt`, `WriteBackByteChannel.kt`, `AbortableOutputStream.kt`, `CryptomatorVaults.kt` |
| Trash for files on the phone (1.5) | `trash/*`, `FileJobs.kt`, `FileJobService.kt`, `ConfirmDeleteFilesDialogFragment.kt`, `ConfirmDeleteDialogFragment.kt`, `ImageViewerFragment.kt`, `TrashDaysDialogFragment.kt`, `AppInitializers.kt` |
| Used space of WebDAV servers in the side menu (1.5) | `ServerQuotas.kt`, `NavigationItems.kt`, `webdav/client/Client.kt`, `PathWebDavExtensions.kt` |
| No backup by Android (1.4) | `AndroidManifest.xml` |
| New look (1.4): colored tiles, number of items in local folders, date on the right, separators; side menu with sections that can be collapsed and used space | `TileColors.kt`, `DirectoryItemCounts.kt`, `FileListDividerDecoration.kt`, `FileListAdapter.kt`, `MimeTypeIcon.kt`, `NavigationHeaderItem.kt`, `NavigationListAdapter.kt`, `NavigationItems.kt`, `file_item_list.xml`, `navigation_item.xml`, `navigation_header_item.xml` |
| Readable server errors | `FileListErrorExtensions.kt`, `FileListFragment.kt` |

## Test checklist

- [ ] Installs next to Material Files, name and icon are Podjebfiles, launcher shortcuts open Podjebfiles
- [ ] About: banner halves, website, source, licenses, privacy policy
- [ ] Nextcloud folder with large MP3 files: no error, covers off, then on
- [ ] Nextcloud folder with photos: thumbnails appear, fast scrolling is fine
- [ ] Long names: all four options, and the fast scroller on a list with names of different lengths
- [ ] Local thumbnails (photos, MP3, APK) still work
- [ ] Add WebDAV server → scan the QR code of a Nextcloud app password, in portrait; deny the camera permission once
- [ ] Copy a small and a large (over 100 MB) file to Nextcloud: size and date are right; cancel a large one: no file is left
- [ ] Export settings, remove a server, import: wrong password is refused, then everything is back
- [ ] Cryptomator: wrong password is refused, files open, a film can be seeked, locking works, remembered password survives a restart, with and without a fingerprint
- [ ] Cryptomator, in a test vault: create, rename, move, copy, delete files and folders, also with names of over 150 characters; then open it in the official app
- [ ] Cryptomator: automatic locking hides the files, but doesn't interrupt a film or copying
- [ ] SFTP still connects
- [ ] About → licenses opens
- [ ] Shizuku: Android/data opens
