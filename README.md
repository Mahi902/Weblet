# Weblet

Create, preview, install and manage Android home-screen widgets — and distribute them as a single
file that anyone can import from a URL.

| Format | Purpose | Editable? |
|---|---|---|
| `.wledit` | **Project**: editable source, settings and assets | Yes — open in the builder |
| `.weblet` | **Package**: finalized, shareable widget | No — immutable; import only |

```
 build/edit (.wledit)  ──Export──▶  finalized (.weblet)  ──host on HTTPS──▶  user pastes URL
        ▲                                                                         │
        └── keep this file to make changes                       download → verify → preview → import → home screen
```

## What the app does

- **Projects tab** – create widgets with a live preview: text, images, dividers, spacers, colors, corner
  radius, padding, `{{variables}}`, an optional HTTPS JSON data source, a tap-to-open link. Projects are stored
  locally as `.wledit` files; open, duplicate, delete, export.
- **Add to library** – move a finished project into the Library from the editor or the Projects list, with a guide for placing it on the home screen.
- **Library tab** – installed `.weblet` widgets. Import from a **URL** or a file, preview with full details
  (author, version, SHA-256, exactly which host it contacts) before adding. Check for updates, refresh data, remove, export.
- **Home screen** – three native AppWidget sizes (Small 2×2, Wide 4×2, Strip 4×1; all resizable). On placement a
  picker asks which library widget to show. The same widget can be placed many times.
- **Install to my library** in the editor builds and installs the `.weblet` locally so you can test on a real home screen.
- Deep link for developers: `weblet://import?url=<percent-encoded https URL>`.

## Scripting

Widgets can run optional, sandboxed JavaScript (live clocks, countdowns, counters…) with a documented `widget` API, a code editor
with syntax highlighting, line numbers and a Run/Test button. See [docs/SCRIPTING.md](docs/SCRIPTING.md) and `examples/`.

## Honest scope

Android widgets run inside the launcher's process through `RemoteViews`, which allows only a small set of
view classes and no custom code or WebViews. Weblet therefore does **not** run websites as widgets and never runs
scripts in the launcher. A widget is a *declarative definition* that Weblet renders itself (to a bitmap shown in an
`ImageView`), optionally driven by a sandboxed script that runs inside Weblet and pushes new frames, and/or filled with
values from a JSON endpoint refreshed by WorkManager.

## Documentation

- [docs/SCRIPTING.md](docs/SCRIPTING.md) – widget scripting API, lifecycle, security model, examples
- [docs/FORMAT.md](docs/FORMAT.md) – `.weblet` / `.wledit` specs: archive layout, `project.json`, widget schema, fonts, icons, limits, versioning
- [docs/APP.md](docs/APP.md) – app guide: settings, auto-updates, refresh, icons, fonts, where data lives
- [docs/DISTRIBUTION.md](docs/DISTRIBUTION.md) – how developers publish widgets
- [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) – rendering, refresh and battery design, security model
- [docs/BUILD.md](docs/BUILD.md) – building the APK locally and in GitHub Actions
- [examples/hello.widget.json](examples/hello.widget.json) – a minimal widget definition

## Build

CI builds a debug APK on every push (Actions → *Build APK* → artifact `weblet-debug-apk`). Locally:
`gradle testDebugUnitTest assembleDebug` with Gradle 8.7, JDK 17 and Android SDK 34. See [docs/BUILD.md](docs/BUILD.md).
Requires Android 8.0 (API 26) or newer.

## Credits

Designed and built by [Mahi902](https://github.com/Mahi902). Also shown in-app under the heart icon (Credits).
