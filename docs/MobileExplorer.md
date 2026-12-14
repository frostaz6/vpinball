# VPX Explorer
A standalone Android ARM64 viewer derived from VPX. Import a VPX/VPXZ table, or use the existing folder library, then tap the table. The native engine automatically enters the read-only touch viewer after initializing the table. There is no gameplay step or separate in-game menu. One finger orbits, two fingers pan and pinch to zoom. Back to tables closes the session; Reset view restores the initial camera.
The app retains VPX's normal table initialization, so script/ROM-related initialization requirements may remain. It is not a geometry-only parser and does not edit tables.
The release application ID is org.vpinball.vpxexplorer. Android namespace remains unchanged for JNI. The preview ID ends in .preview and is intentionally separate from the stable release to avoid signing conflicts.
## Persistent signing
On a trusted SSH host with JDK keytool, openssl, and authenticated GitHub CLI with repository Actions secrets permission, run bash tools/vpx-explorer-signing.sh. The script creates a PKCS12 key once, keeps the key/password in a private directory, configures GitHub encrypted repository secrets, and starts a build. Back up both files securely. Never regenerate the key or expose the password. Without the secrets, CI builds an isolated preview, not the upgradeable release.
Version codes use the upstream revision count. Test import, camera, exit and return, Android back, orientation, and repeat opens on a real device.

## Automatic Download discovery
The default private library scans primary shared storage Download recursively on refresh/resume when the user grants Android All files access. Newly discovered .vpx, .vpz files/packs and .vpxz archives are imported once using the existing importer. Ordinary ZIP archives remain manual imports. Original Download files are not changed. Imports occupy additional storage; manually imported tables may be duplicates. Choosing an explicit SAF library disables this default scan. No storage permission is required for manual import.

## Nextcloud source
Choose Nextcloud in the library toolbar. Enter the HTTPS server base URL, username, app password and optional folder relative to Files. The app lists subfolders and VPX/VPZ/VPXZ files using read-only WebDAV and imports only the selected table, then opens it in the viewer. It remembers the selected cloud source, disabling automatic Downloads scanning until switched back, and uses the Android Keystore to encrypt the saved connection details. Existing downloaded imports remain in the local library. Reuse cached imports when the server ETag is unchanged. Remote files are not modified. A VPXZ containing multiple tables imports all and opens the first. Separate companion files for loose VPX files are not automatically downloaded; package them in VPXZ if required. No self-signed certificate bypass or HTTP fallback is provided.

## First release UI polish
The landing toolbar now has a centered VPX Explorer title and source indicator, a single non-overlapping options menu for library source, refresh, grid and sort, and a responsive Nextcloud panel with icons, breadcrumbs, search, file sizes, progress and persistent last-folder navigation. The existing package ID, versioning and signing key are unchanged. Test compact and unfolded displays, login, folder restoration, downloads and native camera controls before declaring the release stable.

## Inspection lighting
The center toolbar button cycles Light: Off (original table lighting), Soft (50% of VPX default overhead emission added, plus environment fill), and Bright (150% added). It changes the scene shader at runtime, never the saved table, and resets to original when opening a new table. Camera reset does not alter lighting. Verify brightness and highlights on actual tables before release.
