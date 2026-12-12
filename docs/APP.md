# Weblet app guide

Everything the app does outside the file formats and the scripting API.

## Library, projects and widgets

**How many widgets can I put on the home screen?** As many as you like. Weblet offers three *sizes* (small 2×2, wide 4×2, strip 4×1) in the
widget picker, but every copy you place is its own instance and is linked to whichever library widget you choose for it, so you can
have ten clocks, five countdowns and a weather widget side by side, in any mix of sizes. Each size can also be resized after placing.
The three entries only decide the starting size and shape. The picker previews are generic samples; once placed, a widget shows its real content.

| Screen | What it holds |
|---|---|
| **Library** | Installed `.weblet` packages (immutable). Placed on the home screen, refreshed, updated. |
| **Projects** | Editable `.wledit` drafts. Edit, export, or finalize into the library. |
| **Editor** | Live preview, elements, style, data source, tap zones, script. |

Adding a widget: touch and hold the home screen → **Widgets** → **Weblet** → drag *Small*, *Wide* or *Strip*, then pick a widget
from the library. Formats: see [FORMAT.md](FORMAT.md) (`.weblet` package, `.wledit` project).

## Settings

Open it from the main screen's ⋮ menu.

### Icons
- **Style:** Outlined, Rounded or Sharp (three bundled variable fonts).
- **Filled icons:** switch between outline and filled glyphs.
- **Weight:** 100 (thin) to 700 (bold).
- A live sample shows the result; changes redraw your home-screen widgets immediately.
- Use icons anywhere with `[SYM_name]` (details below).

### Widget updates
- **Auto-update widgets:** on by default. Re-downloads library widgets that were imported from a link and installs a newer
  version (compared by `MAJOR.MINOR.PATCH`; same `id`). Widgets without a source link (built here or imported from a file) are skipped.
- **How often:** 1–7 times a week (default 1; 7 = every day). Spacing is `168 hours ÷ n`.
- Runs on unmetered networks when *Only download over Wi-Fi* is on. A notification lists what was updated.

### App updates
- **Check for app updates:** 1–7 times a week (default 1). The app also checks when opened, at the same spacing.
- **Auto-download updates (Wi-Fi):** downloads the new APK in the background and checks its SHA-256 against the release's `version.json`.
- **Only download over Wi-Fi / unmetered**, **Notify me about updates**, **Check now**.
- Android never lets an app install itself silently: you confirm the system prompt, and must allow *install unknown apps* for Weblet once.
  On Android 12+, later updates can skip that prompt if Weblet installed the previous version.
- Source: the `latest` GitHub release of `Mahi902/Weblet` (`Weblet.apk`, `version.json`).

### Other
- **Allow widget notifications and sounds** (on by default): gate for `widget.notify` / `widget.playSound`.
- **On-demand update action** (off by default): 5 quick taps refresh a widget (see [SCRIPTING.md](SCRIPTING.md#on-demand-update)).
- **Refresh widget data on Wi-Fi only** (off by default).
- **Clear downloaded update**, **Reset settings** (restores all of the above to their defaults).

## Opening apps and links from a widget

Widgets can open installed apps and deep links (call, text, email, map, Spotify, WhatsApp…) from tap zones, scripts and
notification taps, but only those they declare under **Allowed apps** and **Allowed link types** in the editor. The import
preview lists them. Details and security: [FORMAT.md](FORMAT.md#opening-apps-and-links), API: [SCRIPTING.md](SCRIPTING.md#opening-apps-and-links).

## Widget backgrounds

In the editor, **Background** can be a solid colour, a gradient (2–6 colours with an angle from 0 to 359) or an image (cover / contain /
stretch, with optional darkening for readable text). Scripts can change it at runtime with `widget.setBackground` and `widget.setGradient`.
Details: [FORMAT.md](FORMAT.md#backgrounds).

## Refreshing data

- Intervals of 15 minutes or more run through WorkManager (battery-aware, may be deferred in Doze).
- Intervals under 15 minutes (down to 1) use a self-rescheduling alarm that fires after the shortest interval among placed widgets.
  Android may delay it in Doze or battery saver.
- A widget fetches only when its data is older than its `refreshMinutes`; failures keep the last good values.
- Scripted widgets update about once a second while the screen is on, via a small foreground service.

## Icons: `[SYM_name]`

Put `[SYM_home] Home` in any widget text (editor fields, `widget.setText`, `{{variables}}` values that contain it).
All ~4,300 Material Symbols are bundled, no network involved. In editors, typing `[SYM_` opens a live list of the nearest
names; tap one to insert it. Picking replaces the whole token you were typing, including any stray `]`.

## Fonts

25 choices in the editor's Font dropdown: 5 system fonts and 20 bundled open-licence fonts (Lobster, Pacifico, Bebas Neue,
Anton, Playfair Display, Lora, Montserrat, Poppins, Raleway, Comfortaa, Dancing Script, Caveat, Permanent Marker, Righteous,
Orbitron, Press Start 2P, Special Elite, Abril Fatface, Quicksand, Space Mono). Licences: `app/src/main/assets/textfonts/LICENSES.txt`.

## Notifications and sounds

Scripts can call `widget.notify` and `widget.playSound`; limits and behaviour are in [SCRIPTING.md](SCRIPTING.md#notifications-and-sounds).

## Where data lives (on the phone)

| What | Where |
|---|---|
| Library packages | `<app files>/library/<id>.weblet` |
| Projects | `<app files>/projects/<projectId>.wledit` |
| Widget ↔ library binding, fetched data cache, settings | app preferences (private) |
| Downloaded update | app cache, `updates/Weblet.apk` |

Nothing leaves the phone except: data-source requests you configured (https), update checks to GitHub, and links you open.

## Release practice

Every release bumps `versionName` / `versionCode` in `app/build.gradle.kts` (and the `BUILDER_NAME` written into exported files),
and updates the docs in the same commit. The in-app updater compares `versionCode` from the release's `version.json`.
