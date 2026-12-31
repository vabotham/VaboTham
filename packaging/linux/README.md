# Linux Desktop Packaging

The Compose Desktop app is built by Gradle (`:app:desktopApp:createDistributable`, with `jdk.crypto.ec` for HTTPS/TLS). Release `.tar.gz`, `.deb`, and `.rpm` artifacts are compiled in `eclipse-temurin:25-jdk-jammy` (Ubuntu 22.04 / `glibc 2.35`) and packaged into `.deb`/`.rpm` via `packaging/linux/nfpm.yaml`; Arch Linux builds use `packaging/arch/PKGBUILD`.

Public desktop build & runtime configuration (never store secrets in client config; required at Gradle build time per `DEV-C1` and embedded into `DesktopBuildConfig`, with env vars and `${XDG_CONFIG_HOME:-$HOME/.config}/vabotham/config.env` taking override precedence):
- `VABOTHAM_SERVER_URL` (required)
- `CLERK_ISSUER` (required — Clerk instance issuer URL)
- `CLERK_CLIENT_ID` (required — public OAuth PKCE client id; redirect URI `vabotham://auth/callback`)
- `CLERK_REDIRECT_URI` (optional override; default `vabotham://auth/callback`)
- `CLERK_ACCOUNT_PORTAL_URL` (optional override; default derived from `CLERK_ISSUER`, e.g. `https://YOUR_CLERK_DOMAIN.accounts.dev`, used for Settings → Edit Profile/Security links)

`nfpm` (`.deb` / `.rpm`) and `PKGBUILD` (`.pkg.tar.zst`) install `/opt/vabotham/`, `/usr/bin/vabotham`, `/usr/share/applications/vabotham.desktop` (`Exec=vabotham %u`, `MimeType=x-scheme-handler/vabotham;`), icon, licenses, and distro dependencies (`libsecret-tools`/`libsecret`, `libnotify-bin`/`libnotify`, `xdg-utils`, and `fonts-noto-cjk` / `google-noto-sans-cjk-fonts`). Portable `.tar.gz` and AppImage runs automatically register `~/.local/share/applications/vabotham.desktop`, icon, and `xdg-mime default vabotham.desktop x-scheme-handler/vabotham` on startup (and never overwrite existing system packages under `/opt/vabotham`).

Auth tokens are stored in the OS keyring via libsecret (`secret-tool`) under schema `com.vabotham.auth` keys `access_token`/`refresh_token` (sign-in surfaces an actionable localized error if `secret-tool` is missing or locked); UI preferences live in `${XDG_CONFIG_HOME:-$HOME/.config}/vabotham/prefs.properties`.

JVM startup also passes `--enable-native-access=ALL-UNNAMED` for Skiko on JDK 25.

The bundled Noto Sans Thai/Bengali/Devanagari files are script-focused subsets (no Latin
letters); Latin text and Western digits intentionally use the system fallback font
(Skia/fontconfig); mixed-script metrics should be checked in manual 9-locale visual QA, which remains ad hoc.

## System Tray & Close-to-Tray

- Closing the window hides it to the system tray (keeping SSE sync, reminders, and Focus timers active) when **Settings → Desktop → Keep running in system tray when closed** is enabled and a compatible tray host is available.
- Press `Ctrl+Q` or choose **Quit** from the tray menu to exit completely. Relaunching the app restores the hidden window via the single-instance Unix socket.
- **Protocol & GNOME Shell note:** The current Linux tray uses AWT `SystemTray` (XEmbed), which works out of the box on KDE Plasma (via `xembedsniproxy`) and X11 desktop panels. GNOME Shell (even with the **AppIndicator and KStatusNotifierItem Support** extension, which hosts SNI only) does not expose an XEmbed tray without a bridge (`xembedsniproxy` or `snixembed`), so close-to-tray auto-disables itself safely on GNOME when no XEmbed bridge is running and never hides the window irrecoverably.
