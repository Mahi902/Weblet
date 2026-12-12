# File formats (version 1)

Both formats are ordinary ZIP archives. Weblet reads them defensively (see *Limits*), so only the exact
layouts below are accepted. Unknown files, directories, absolute or `..` paths and duplicates cause rejection.

## Shared: `widget` object

```jsonc
{
  "name": "Hello",                       // 1–40 chars
  "description": "",                     // ≤ 200
  "author": "",                          // ≤ 60
  "size": { "cols": 2, "rows": 2 },      // 1–4; preferred size, used for previews/thumbnails
  "style": {
    "background": "#FFFFF59D",           // #RRGGBB or #AARRGGBB
    "textColor": "#FF1A1A1A",
    "accentColor": "#FF8A6D00",
    "cornerRadius": 20,                  // 0–40 dp
    "padding": 14                        // 0–32 dp
  },
  "elements": [                          // drawn top to bottom, ≤ 30
    { "type": "text", "text": "Hi {{name}}", "size": 22, "bold": true,
      "align": "start|center|end", "color": "#FF...", "maxLines": 2 },   // size 8–64, maxLines 1–10, color optional
    { "type": "image", "asset": "assets/logo.png", "height": 48, "align": "start" },  // height 8–200
    { "type": "divider" },
    { "type": "spacer", "height": 8 },                                   // 1–100
    { "type": "progress", "value": 40, "height": 8, "color": "#FF..." }  // value 0–100, height 2–60
    // text, image and progress elements may carry "id": "time" (letters/digits/_/-, ≤ 32, unique, not "widget") for scripts
  ],
  "data": {                              // optional
    "url": "https://api.example.com/x.json",   // https only; "" for static widgets
    "refreshMinutes": 60,                      // 15–1440
    "vars": [ { "name": "name", "path": "user.name", "default": "world" } ]   // ≤ 16
  },
  "tapUrl": "https://example.com",       // optional https link opened on tap; "" opens Weblet
  "script": "widget.setText('time', 'hi');",  // optional JavaScript, ≤ 20,000 chars, see SCRIPTING.md
  "tapZones": [                          // optional (app 1.2+): separate tap regions on the home screen
    { "area": "left",  "url": "https://example.com/play" },   // https link opened on tap
    { "area": "right", "url": "" }                           // empty = handled by the script: widget.onTap("right", fn)
  ]
}
```

Rules: variable names `[A-Za-z][A-Za-z0-9_]{0,31}`; paths are dot-separated keys / array indexes
(`items.0.title`); every `{{var}}` used in text must be declared in `data.vars`. Only scalar JSON values
(string, number, boolean) are shown; anything else falls back to the default. Values are plain text — there
is no HTML or script interpretation anywhere.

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

```
my-widget.wledit
├── project.json
└── assets/…
```

```json
{
  "format": "wledit",
  "formatVersion": 1,
  "minAppVersion": 1,
  "projectId": "6f0c…uuid",
  "widgetId": "my-widget",
  "version": "1.0.0",
  "createdAt": "…", "modifiedAt": "…", "builder": "Weblet 1.0.0",
  "widget": { … widget object … }
}
```

Projects may be incomplete (drafts); full validation runs at export/install. Opening a `.wledit` from a file
always creates a **new local project** (fresh `projectId`) and never overwrites an existing one. Unused
assets are dropped on save.

## Tap zones

`tapZones` splits the widget into up to 4 invisible tap regions (a home-screen widget is otherwise one tap target).
All areas must come from one layout: `left`/`right`, `left`/`center`/`right`, `top`/`bottom`, or the four corners
`topleft`/`topright`/`bottomleft`/`bottomright`. A zone with an https `url` opens it; a zone without one needs a script and
is handled with `widget.onTap(area, fn)`. A tap outside any declared zone uses the widget's `tapUrl` / `"widget"` handler.
Files with tap zones declare `minAppVersion: 3`.

## Scripts

`script` is optional. Files with a script declare `minAppVersion: 2` (older app versions refuse them with a clear
message); files without one stay `minAppVersion: 1` and are byte-identical to before. The script is part of
`widget.json`, so the SHA-256 integrity check covers it. `.wledit` stores it in `project.json`; `.weblet` packages carry
it unchanged. See [SCRIPTING.md](SCRIPTING.md).

## Versioning & compatibility

- `formatVersion` is the schema version. Weblet rejects files with a higher number than it supports with a
  clear "needs a newer version" message. Version 1 is the only version today; future versions must stay
  readable or bump this number.
- `minAppVersion` lets a package demand a newer app build than its format number alone implies.
- Additive, optional fields can be introduced within a format version; unknown fields are ignored on read,
  unknown *element types* are rejected so a widget never renders partially.

## Limits (enforced while unpacking, on real byte counts)

package ≤ 4 MB · ≤ 24 entries · JSON files ≤ 512 KB · images ≤ 600 KB each (≤ 1024 px decoded, ≤ 4096 px source) ·
data response ≤ 256 KB.

## Integrity vs. authenticity

SHA-256 hashes detect corruption and partial tampering. They are **not signatures**: anyone who can
alter the file can also rewrite the manifest. Authenticity comes from where you host the file (HTTPS). Weblet
shows the package's overall SHA-256 in the preview dialog so developers can publish it next to the link and
users can compare. Signed packages are a possible future format version.
