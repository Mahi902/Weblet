# File formats (version 1)

Both formats are ordinary ZIP archives. Weblet reads them defensively (see *Limits*), so only the exact
layouts below are accepted. Unknown files, directories, absolute or `..` paths and duplicates cause rejection.

## Shared: `widget` object

Both formats carry the same `widget` object (in `widget.json` for `.weblet`, inside `project.json` for `.wledit`).

```jsonc
{
  "name": "Hello",                       // 1–40 chars
  "description": "",                     // ≤ 200
  "author": "",                          // ≤ 60
  "size": { "cols": 2, "rows": 2 },      // 1–4 each; preferred size, used for previews/thumbnails
  "style": {
    "background": "#FFFFF59D",           // #RRGGBB or #AARRGGBB
    "textColor": "#FF1A1A1A",
    "accentColor": "#FF8A6D00",
    "cornerRadius": 20,                  // 0–40 dp
    "padding": 14,                       // 0–32 dp
    "background2": "#FF...",             // optional gradient end colour; omitted/"" = solid background
    "borderColor": "#FF...",             // optional
    "borderWidth": 2,                    // optional, 0–8 dp (omitted when 0)
    "fontFamily": "lobster",             // optional, default "sans"; see Fonts below
    "gradient": {                        // optional: 2–6 colours spread evenly along an angle (overrides background2)
      "angle": 135,                      //   0–359, CSS style: 0 = towards the top, 90 = right, 180 = bottom
      "colors": ["#FF5B3FD9", "#FFFF7A59"]
    },
    "backgroundImage": {                 // optional: a picture behind everything (an entry in assets/)
      "asset": "assets/img-ab12cd34.webp",
      "fit": "cover",                    //   cover (fill, crop) | contain (whole image) | stretch
      "dim": 30                          //   0–80 % black laid over it for readable text
    }
  },
  "elements": [                          // drawn top to bottom, ≤ 30
    { "type": "text", "text": "Hi {{name}}", "size": 22, "bold": true, "italic": false,
      "align": "start|center|end", "color": "#FF...", "maxLines": 2 },   // size 8–64, maxLines 1–10, color/italic optional
    { "type": "image", "asset": "assets/logo.png", "height": 48, "align": "start" },  // height 8–200
    { "type": "divider" },
    { "type": "spacer", "height": 8 },                                   // 1–100
    { "type": "progress", "value": 40, "height": 8, "color": "#FF..." }  // value 0–100, height 2–60
    // text, image and progress elements may carry "id": "time" (letter first, then letters/digits/_/-, ≤ 32,
    // unique, not "widget") so scripts can address them
  ],
  "data": {                              // optional
    "url": "https://api.example.com/x.json",   // https only; "" for static widgets
    "refreshMinutes": 60,                      // 1–1440 (see Refresh below)
    "vars": [ { "name": "name", "path": "user.name", "default": "world" } ]   // ≤ 16
  },
  "tapUrl": "https://example.com",       // optional https link opened on tap; "" opens Weblet
  "script": "widget.setText('time', 'hi');",  // optional JavaScript, ≤ 20,000 chars, see SCRIPTING.md
  "tapZones": [                          // optional: separate tap regions on the home screen
    { "area": "left",  "url": "https://example.com/play" },   // https link opened on tap
    { "area": "center", "app": "com.spotify.music" },         // opens an installed app (must be in launch.apps)
    { "area": "top",   "link": "tel:+15551234" },             // opens a deep link (scheme must be in launch.schemes)
    { "area": "right", "url": "" }                           // empty = handled by the script: widget.onTap("right", fn)
  ],
  "launch": {                            // optional: everything this widget may open besides https links
    "apps": ["com.spotify.music"],       // ≤ 10 package names
    "schemes": ["tel", "sms", "spotify"] // ≤ 10 link types; https is always allowed
  }
}
```

### Field reference

| Field | Type | Required | Rules |
|---|---|---|---|
| `name` | string | yes | 1–40 chars, not blank |
| `description`, `author` | string | no | ≤ 200 / ≤ 60 chars |
| `size.cols`, `size.rows` | int | yes | 1–4 |
| `style.background`, `textColor`, `accentColor` | colour | yes | `#RRGGBB` or `#AARRGGBB` |
| `style.cornerRadius` / `padding` | int | yes | 0–40 / 0–32 |
| `style.background2`, `borderColor` | colour or `""` | no | same colour syntax |
| `style.borderWidth` | int | no | 0–8 |
| `style.gradient` | object | no | `colors`: 2–6 colours; `angle`: 0–359 (default 135) |
| `style.backgroundImage` | object | no | `asset` must exist in `assets/`; `fit`: cover/contain/stretch; `dim`: 0–80 |
| `style.fontFamily` | string | no | one id from the Fonts table; default `sans` |
| `elements[]` | array | no | ≤ 30; unknown `type` rejects the whole file |
| `data.url` | string | no | `https://` only, ≤ 2000 chars, no user info |
| `data.refreshMinutes` | int | no | 1–1440, default 60 |
| `data.vars[]` | array | no | ≤ 16; unique names |
| `tapUrl` | string | no | `https://` or `""` |
| `script` | string | no | ≤ 20,000 chars |
| `tapZones[]` | array | no | see *Tap zones* |
| `launch.apps[]`, `launch.schemes[]` | arrays | no | see *Opening apps and links* |

Rules: variable names `[A-Za-z][A-Za-z0-9_]{0,31}`; paths are dot-separated keys / array indexes
(`items.0.title`); every `{{var}}` used in text must be declared in `data.vars`. Only scalar JSON values
(string, number, boolean) are shown; anything else falls back to the default. Values are plain text — there
is no HTML or script interpretation anywhere. Text per element is ≤ 500 characters.

### Element types

| `type` | Used fields |
|---|---|
| `text` | `text`, `size`, `bold`, `italic`, `align`, `color`, `maxLines`, `id` |
| `image` | `asset` (path into `assets/`), `height`, `align`, `id` |
| `divider` | (none) |
| `spacer` | `height` |
| `progress` | `value`, `height`, `color`, `id` |

### Backgrounds

The widget background is one of: a **solid** colour (`style.background`), a **gradient** (`style.gradient`: 2–6 colours spread evenly
edge to edge along `angle`, CSS convention — 0 points up, 90 right, 180 down, 270 left), or an **image** (`style.backgroundImage`).
`style.background` stays the base colour (shown behind a contain-fitted or transparent image). Precedence when drawing: a script's
`widget.setBackground` / `widget.setGradient` first, then the image, then the gradient, then the older `background2` two-colour
gradient (still read; the editor converts it to `gradient`), then the solid colour. The background image counts as one of the
widget's ≤ 8 images and ≤ 600 KB; the editor scales it to 900 px on its longest side. Corners are rounded to `cornerRadius` over all of them.

### Fonts

`style.fontFamily` applies to the whole widget. The first five are the phone's built-in fonts; the rest are
bundled in the app (SIL OFL / Apache 2.0), so they work offline and look identical on every phone.

`sans`, `serif`, `mono`, `casual`, `condensed`, `lobster`, `pacifico`, `bebas-neue`, `anton`, `playfair-display`, `lora`,
`montserrat`, `poppins`, `raleway`, `comfortaa`, `dancing-script`, `caveat`, `permanent-marker`, `righteous`, `orbitron`,
`press-start-2p`, `special-elite`, `abril-fatface`, `quicksand`, `space-mono`.

Bold/italic on the variable or single-weight bundled fonts are synthesized. An app version that does not know a font id
rejects the file with a validation error, so widgets using the bundled fonts need Weblet 1.7 or newer.

### Icons in text

Any text (an element's `text`, and strings passed to `widget.setText` / `widget.setValue`) may contain
`[SYM_name]`, replaced by that Material Symbol, drawn in the text's size and colour. Names are lower-case
snake_case (`home`, `thermostat`, `check_circle`), about 4,300 in total, all bundled offline. Unknown names stay as typed.
The glyph style (outlined / rounded / sharp, filled, weight) is the *viewer's* setting (Settings → Icons), not part of the file.
Requires Weblet 1.6 or newer to render; older versions show the literal text.

### Refresh

`data.refreshMinutes` may be as low as 1. Intervals under 15 minutes use an alarm chain (WorkManager cannot go below 15),
which Android may delay in Doze or battery saver.

## `.weblet` — finalized package (immutable)

```
my-widget-1.0.0.weblet
├── manifest.json
├── widget.json          # the widget object above
└── assets/img-ab12cd34.png   # png / jpg / webp, ≤ 600 KB each, ≤ 8 files
```

`manifest.json`:

```json
{
  "format": "weblet",
  "formatVersion": 1,
  "minAppVersion": 1,
  "immutable": true,
  "id": "my-widget",
  "version": "1.0.0",
  "name": "My widget",
  "author": "You",
  "createdAt": "2026-01-01T00:00:00Z",
  "builder": "Weblet 1.0.0",
  "files": { "widget.json": "<sha256 hex>", "assets/img-ab12cd34.png": "<sha256 hex>" }
}
```

- `id`: `^[a-z0-9][a-z0-9._-]{0,63}$`, stable across versions; importing the same `id` replaces the installed widget.
- `version`: `MAJOR.MINOR.PATCH`, numbers only.
- `files` must list **exactly** the other entries in the archive, each with the SHA-256 of its bytes.
  Any mismatch rejects the package.
- **Immutability**: a `.weblet` is never opened in the editor (the builder refuses it), the library stores
  the original bytes, and the hash check re-runs every time a package is loaded. To change a widget, edit the
  `.wledit` and export a new version.
- Output is **reproducible**: same project + same timestamp → identical bytes (fixed ZIP timestamps, sorted entries).

## `.wledit` — editable project

A `.wledit` is the *source* of a widget: everything needed to keep editing it. It is an ordinary ZIP archive
(any ZIP tool can open it; the extension is just `.wledit`).

### Archive layout

```
my-widget.wledit              (a ZIP archive)
├── project.json              required, exactly one
└── assets/                   optional; only the images the widget actually uses
    ├── img-3fa9c01b.png
    └── img-77d20e4a.jpg
```

Allowed entries, and nothing else (anything else rejects the file):

| Entry | Rule |
|---|---|
| `project.json` | required, ≤ 512 KB |
| `assets/<name>.png\|jpg\|jpeg\|webp` | `<name>` is 1–64 chars of `A–Z a–z 0–9 . _ -`; ≤ 600 KB each; ≤ 8 images; Weblet names new ones `img-<8 hex>.<ext>` |
| `manifest.json` | **must not be present** — its presence means the file is a finalized `.weblet` and is refused for editing |

No directories, absolute paths, `..`, duplicates or more than 24 entries. Entry order and ZIP timestamps carry no
meaning (Weblet writes fixed 1980 timestamps so the same project always produces identical bytes).

### `project.json`

```jsonc
{
  "format": "wledit",                  // must be exactly "wledit"
  "formatVersion": 1,                  // schema version; higher than the app supports → "needs a newer version"
  "minAppVersion": 1,                  // 1 plain, 2 script, 3 tapZones, 4 launch/app/link targets (set automatically)
  "projectId": "6f0c1d2e-....-uuid",   // identifies the local project; regenerated when opened from a file
  "widgetId": "my-widget",             // becomes the .weblet id on export: ^[a-z0-9][a-z0-9._-]{0,63}$
  "version": "1.0.0",                  // MAJOR.MINOR.PATCH (digits, ≤ 4 each); becomes the .weblet version
  "createdAt": "2026-01-01T00:00:00Z",
  "modifiedAt": "2026-01-02T10:30:00Z",
  "builder": "Weblet 1.7.0",           // app that wrote the file
  "widget": { /* the widget object above, complete */ }
}
```

| Field | Notes |
|---|---|
| `format`, `formatVersion` | identify and version the schema; both checked on read |
| `minAppVersion` | optional on read (default 1); a value above what the app supports refuses the file |
| `projectId` | optional on read (a new UUID is generated); 8–64 chars of letters, digits, `-` |
| `widgetId` | may be empty in a draft; required to export |
| `version` | optional on read (default `1.0.0`) |
| `createdAt`, `modifiedAt` | optional on read; ISO-8601 UTC |
| `builder` | informational |
| `widget` | required; must be structurally valid (right JSON shapes, known element types) |

Unknown extra fields are ignored. Fields inside `widget` that are `null`/missing take the defaults listed above.

### Validation levels

A `.wledit` is allowed to be **incomplete** (a draft): reading checks only structure (JSON shapes, element types, the
version fields, safe ZIP). The full rules (ranges, colours, https URLs, variables used but not defined, images that
exist, unique ids, tap-zone layout, script length) run when you **export a `.weblet`** or **add to the library**, and the
editor shows the problems then. Images that no element references are dropped every time the project is saved.

### Lifecycle

1. **Create** — Projects → New widget project. Stored privately as `<projectId>.wledit` in the app's files.
2. **Edit** — the editor saves the project (and re-renders the live preview) as you change things.
3. **Export source** — editor or Projects → ⋮ → *Export .wledit* writes `<widgetId>.wledit` (or `project.wledit`) via the
   share/save sheet.
4. **Open a `.wledit`** — import it from the app, a file manager or a link. It always creates a **new local project**
   with a fresh `projectId`; an existing project is never overwritten. Opening a `.weblet` this way is refused.
5. **Finalize** — *Export .weblet* / *Add to library* turns the project into an immutable `.weblet` (see above):
   `widgetId` → `id`, `version` → `version`, the widget object is copied to `widget.json`, used images are copied and
   hashed, and the `.wledit` itself is untouched. Bump `version` before exporting a changed widget.

### `.wledit` vs `.weblet`

| | `.wledit` | `.weblet` |
|---|---|---|
| Purpose | editing, drafts, source sharing | installing, publishing, auto-update |
| Main file | `project.json` | `manifest.json` + `widget.json` |
| Integrity hashes | none | SHA-256 of every file, re-checked on each load |
| Immutable | no | yes |
| May be incomplete | yes | no, fully validated |
| Opens in the editor | yes | no |
| Can be placed on the home screen | no (add to library first) | yes |

### Making one by hand

```sh
# project.json written with the fields above; assets/ only if you use images
zip -X my-widget.wledit project.json assets/*
```

Use `-X` (no extra file attributes). Directory entries are ignored, but don't store files under other names.
Then import it in Weblet; any problem is reported in plain words.

### Minimal example

```json
{
  "format": "wledit", "formatVersion": 1, "minAppVersion": 1,
  "projectId": "11111111-2222-3333-4444-555555555555",
  "widgetId": "hello", "version": "1.0.0",
  "createdAt": "2026-01-01T00:00:00Z", "modifiedAt": "2026-01-01T00:00:00Z", "builder": "by hand",
  "widget": {
    "name": "Hello", "size": { "cols": 2, "rows": 1 },
    "style": { "background": "#FF1E1E2E", "textColor": "#FFFFFFFF", "accentColor": "#FF89B4FA", "cornerRadius": 20, "padding": 14 },
    "elements": [ { "type": "text", "text": "[SYM_waving_hand] Hello", "size": 24, "bold": true, "align": "start", "maxLines": 1 } ],
    "data": { "url": "", "refreshMinutes": 60, "vars": [] },
    "tapUrl": ""
  }
}
```

## Tap zones

`tapZones` splits the widget into up to 4 invisible tap regions (a home-screen widget is otherwise one tap target).
All areas must come from one layout: `left`/`right`, `left`/`center`/`right`, `top`/`bottom`, or the four corners
`topleft`/`topright`/`bottomleft`/`bottomright`. A zone with an https `url` opens it; a zone without one needs a script and
is handled with `widget.onTap(area, fn)`. A tap outside any declared zone uses the widget's `tapUrl` / `"widget"` handler.
Files with tap zones declare `minAppVersion: 3`.

## Opening apps and links

A tap zone, a notification tap, or a script can open an **installed app** or a **deep link** (for example `tel:`, `sms:`,
`mailto:`, `geo:`, `spotify:`), but only what the widget **declares** in `launch`:

```json
"launch": { "apps": ["com.spotify.music", "com.whatsapp"], "schemes": ["tel", "sms", "whatsapp"] }
```

- `apps`: Android package names (`^[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z0-9_]+)+$`, ≤ 10).
- `schemes`: lower-case link types (`^[a-z][a-z0-9+.-]{1,30}$`, ≤ 10). **https** never needs declaring; plain `http`
  and the code-capable types `intent`, `javascript`, `file`, `content`, `data`, `android-app`, `about`, `blob`, `view-source`,
  `ftp`, `vbscript`, `weblet` are **never** allowed, even if declared.
- A tap zone has at most one of `url` (https), `app` or `link`; with none it needs a script (`widget.onTap`).
- Declared apps/schemes appear in the import preview ("Can open apps: …"), like the data host does.
- **Dynamic**: scripts fill in the details with `widget.setTapTarget(zone, { app } | { link } | "https://…")` and
  `widget.notify(…, { app } | { link })` (a phone number, a search text, a chat id…), still limited to what is declared.
- **Enforced twice**: when the script sets a target (undeclared → script error) and again at tap time inside the app, against
  the installed widget's declaration, so a tampered intent cannot open anything undeclared.
- If the app isn't installed or nothing handles the link, a short message is shown instead.
- Android only lets apps launch from a tap, so nothing opens in the background.
- Files that use `launch` or zone `app`/`link` declare `minAppVersion: 4`.

## Scripts

`script` is optional. Files with a script declare `minAppVersion: 2` (older app versions refuse them with a clear
message); files without one stay `minAppVersion: 1` and are byte-identical to before. The script is part of
`widget.json`, so the SHA-256 integrity check covers it. `.wledit` stores it in `project.json`; `.weblet` packages carry
it unchanged. See [SCRIPTING.md](SCRIPTING.md).

## Versioning & compatibility

- `formatVersion` is the schema version. Weblet rejects files with a higher number than it supports with a
  clear "needs a newer version" message. Version 1 is the only version today; future versions must stay
  readable or bump this number.
- `minAppVersion` is a *format feature level*, not the app's version number: `1` plain widget, `2` has a `script`,
  `3` has `tapZones`, `4` uses `launch` or zone `app`/`link`. Weblet writes the lowest level that fits and refuses files above what it understands.
- Additive, optional fields can be introduced within a format version; unknown fields are ignored on read,
  unknown *element types* are rejected so a widget never renders partially.

Features that are **not** gated by `minAppVersion` (an older app opens the file but handles them as shown):

| Feature | App version | Older app |
|---|---|---|
| `style.background2`, `borderColor`, `borderWidth`, `fontFamily` (system fonts), text `italic` | 1.1 | ignores or refuses the file if the value is invalid |
| `data.refreshMinutes` below 15 | 1.3 | refuses ("must be 15–1440") |
| `[SYM_name]` icons | 1.6 | shows the literal text |
| `style.gradient`, `style.backgroundImage` | 1.10 | ignored: solid `background` is shown (and an old editor drops the unused picture on save) |
| bundled fonts (`lobster` … `space-mono`) | 1.7 | refuses ("Font must be one of …") |
| script calls `widget.notify`, `playSound`, `onUpdate`, `requestUpdate` | 1.3–1.5 | script error at that call |

## Limits (enforced while unpacking, on real byte counts)

package ≤ 4 MB · ≤ 24 entries · JSON files ≤ 512 KB · images ≤ 600 KB each (≤ 1024 px decoded, ≤ 4096 px source) ·
≤ 8 images · ≤ 30 elements · ≤ 16 variables · text ≤ 500 chars per element · script ≤ 20,000 chars · data response ≤ 256 KB.

## Integrity vs. authenticity

SHA-256 hashes detect corruption and partial tampering. They are **not signatures**: anyone who can
alter the file can also rewrite the manifest. Authenticity comes from where you host the file (HTTPS). Weblet
shows the package's overall SHA-256 in the preview dialog so developers can publish it next to the link and
users can compare. Signed packages are a possible future format version.
