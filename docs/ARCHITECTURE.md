# Architecture

```
Model.kt      widget spec, JSON (de)serialization, Validation, limits
Packages.kt   .weblet/.wledit read & write, safe zip reader, integrity check
Renderer.kt   spec + variables + script overrides + images → Bitmap (shared by previews, thumbnails, widget)
ScriptEngine.kt  sandboxed Rhino session + `widget` API (pure JVM, unit-tested)
Live.kt       script thread, runner, home-screen live updates, foreground service
ScriptEditorActivity / CodeEditText   code editor, highlighting, Run/Test
Net.kt        HTTPS download/fetch: size caps, redirect re-validation, private-network block, JSON paths
Store.kt      library files, project files, widget-id bindings, fetched-data cache
Fonts.kt / Symbols.kt   bundled text fonts; offline Material Symbols, [SYM_] parsing and autocomplete
Updater.kt / SettingsActivity.kt   app self-update (GitHub release), widget auto-update, settings screen
Alerts.kt     widget.notify / playSound with rate limits
Widgets.kt    AppWidget providers (2×2, 4×2, 4×1), WidgetUpdater, WorkManager refresh, config activity
MainActivity  library / projects / import flows        EditorActivity  builder with live preview
```

No third-party dependencies beyond AndroidX, Material and WorkManager; no coroutines, DI or database.

## Why a bitmap?

`RemoteViews` can only inflate a short list of framework views and offers no custom drawing, so
free-form layouts, rounded backgrounds and arbitrary text sizes are not expressible directly. Weblet draws
the layout itself with `Canvas`/`StaticLayout` at the widget's actual size (from
`AppWidgetManager` options) and sets it into one `ImageView`. The bitmap is capped at ~480k pixels to stay
within `RemoteViews` memory limits. The whole widget is one tap target; the accessibility description is
built from the widget's text.

## Updates, battery and background limits

- `updatePeriodMillis` is `0`. Refresh is a unique `WorkManager` periodic job (30 min) constrained to
  *network connected* and *battery not low*; it is scheduled when the first widget is added and cancelled when
  the last is removed. WorkManager cooperates with Doze and App Standby, so refreshes can be deferred — that
  is expected.
- A job only hits the network for widgets actually placed, and only when the data is older than the
  widget's `refreshMinutes`. Failures keep the last good values and record the error (shown in Details).
- Resizing or rotation re-renders from cache without network.

## Security model

| Threat | Mitigation |
|---|---|
| Malicious package executes code | Packages contain JSON, images and an optional script. Scripts run in a sandboxed interpreter with no host access, time limits and resource caps (see [SCRIPTING.md](SCRIPTING.md)). No WebView, reflection or dex loading. |
| Zip bombs / traversal | Whitelisted entry names, entry & byte caps counted while inflating, no directories. |
| Tampered or truncated files | Per-file SHA-256 in manifest, re-checked on every load; exact file-list match. |
| Oversized/decompression-heavy images | Bounds check before decode, downsampling, 600 KB / 4096 px limits. |
| Insecure or internal network access | https only (also across redirects), no userinfo, rejects loopback / link-local / private ranges, timeouts, 256 KB cap. |
| Surprise network use | Preview dialog states the exact host and interval, or "no network". |
| Trust of remote packages | Nothing is installed until the user confirms the preview. |
| Exported components | Only the launcher activity, widget providers and the widget config activity (system-required) are exported. Deep link only starts a *download + preview*, never an install. |

Not covered: package authenticity (no signatures, see FORMAT.md) and a malicious server tracking users via
IP/request timing — the preview shows the host so users can decide.

## Known MVP limits

- Text-only data binding (no charts/lists from JSON arrays yet).
- One tap target per home-screen widget (per-element taps work in the app preview).
- Script-driven home screen widgets update about once a second while the screen is on.

## UI notes

- Launch screen: `Theme.Weblet.Splash` (androidx core-splashscreen) hands over to `Theme.Weblet`.
- Icons are Material Symbols vectors in `res/drawable/ic_*.xml`, tinted at runtime via `Context.icon()`.
- `CreditsActivity` shows author/credit links. Style options added to the format (all optional, old widgets unaffected):
  `style.background2` (gradient end), `style.borderColor`, `style.borderWidth`, `style.fontFamily`, and per-text `italic`.
