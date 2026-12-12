# Widget scripting

Weblet widgets can optionally run JavaScript. A script controls the widget's elements at runtime, so a widget can be a
live clock, countdown, counter or anything time- or tap-driven, **without a JSON endpoint, network or manually defined
variables**. Scripting is optional: widgets without a script (static or JSON-powered) behave exactly as before.

## Script editor

Everything in the API below is supported in the editor: syntax highlighting for all `widget.*` calls, a live syntax check, **Run**
(the same engine as the home screen), **Stop**, **Examples**, **API reference**, and `[SYM_` icon autocomplete inside strings.
Calls that need a real phone are simulated and logged in the console: `widget.notify` and `widget.playSound` print what they
would do. **Test update** runs your `widget.onUpdate` handlers, and **Test notification tap** runs the `onClick` of the last
notification you posted. Tap zones and the 5-tap gesture only exist on the home screen.

## Quick start

1. Projects → New widget project → open it → **Script → Open script editor**.
2. Tap **Examples → Digital clock** (it sets up the layout and script), then **Run**.
3. Back in the editor choose **Add to library**, then add the widget to your home screen (see below).

Scripts live in the `.wledit` project and are packaged inside the `.weblet` (`widget.json` → `"script"`).

## How it works

- Give an element an **ID** (text, image and progress elements) in the element editor.
- The script changes elements by ID: `widget.setText("time", "12:00")`.
- Top-level code runs once on start; timers (`widget.setInterval`) keep it live.
- The widget redraws automatically after the script changes something. No reload needed.

## API reference

| Call | Description |
|---|---|
| `widget.setText(id, text)` | Set an element's text (≤ 500 chars). |
| `widget.setValue(id, value)` | Text: shown as text. Progress bar: 0–100 (clamped). |
| `widget.setColor(id, color)` | `#RRGGBB` or `#AARRGGBB`. Text color / progress fill. |
| `widget.setBackground(color)` | Widget background as a solid colour (replaces any gradient/image). |
| `widget.setGradient(angle, colors)` | Gradient background: `angle` 0–359 (0 up, 90 right, 180 down), `colors` an array of 2–6 colours. Replaces a solid override. |
| `widget.show(id)` / `widget.hide(id)` | Hidden elements take no space. |
| `widget.onTap(id, fn)` | `id` = element ID, `"widget"`, or a tap-zone area. See *Taps*. |
| `widget.onUpdate(fn)` | Runs on an on-demand update (5 quick taps, needs the setting on). Data is re-fetched first; `fn(vars)` gets the fresh variables. |
| `widget.requestUpdate()` | Starts an on-demand update from the script. No-op while the setting is off. |
| `widget.notify(title, text, sound)` | Posts a notification (`text`, `sound` optional). See *Notifications and sounds*. |
| `widget.setTapTarget(zone, target)` | Change what a tap zone (or `"widget"`) opens: `{app}`, `{link}`, an https string, or `null` to clear. Must be declared in `launch`. |
| `widget.playSound(name)` | `"notification"` (default), `"alarm"`, `"ringtone"`. |
| `widget.getData(name)` | Current value (string) of a data variable, or `undefined`. |
| `widget.setInterval(fn, ms)` | Repeat; returns an id. Minimum 100 ms. |
| `widget.setTimeout(fn, ms)` | Run once; returns an id. |
| `widget.clearInterval(id)`, `widget.clearTimeout(id)` | Cancel a timer. |
| `widget.getCurrentTime()` | `{hours, minutes, seconds, milliseconds, hours12, ampm, timestamp, utcOffsetMinutes}` (device clock and time zone). |
| `widget.getDate()` | `{year, month (1–12), day, weekday (0=Sun), weekdayName, monthName, dayOfYear, iso}`. |
| `widget.pad(n, width)` | Zero-pad: `pad(7, 2)` → `"07"`. |
| `widget.save(key, value)`, `widget.load(key, default)`, `widget.remove(key)` | Small persistent storage (16 keys, 256 chars each). |
| `console.log/info/warn/error(...)` | Shown in the editor console. |

Standard JavaScript (ES6: `let`, `const`, arrow functions, template literals, classes, `Math`, `Date`, `JSON`) is
available. Not available: network, files, DOM, timers other than `widget.*`, Java/Android APIs.

### Lifecycle

| Hook | When |
|---|---|
| top-level code | once, when the widget starts (placed, app/phone restarted, package replaced) |
| `function onInit()` | right after top-level code |
| `function onRender()` | before every frame is drawn (keep it cheap) |
| `function onData(vars)` | after JSON data variables were refreshed |
| `widget.onUpdate` callbacks | on-demand updates (see below) |
| `function onDestroy()` | when the widget is removed or the script is stopped |
| `widget.setInterval` callbacks | periodic updates |
| `widget.onTap` callbacks | taps |

### Taps

In the app (editor preview, **Run**) every element with an ID is tappable. On the Android home screen a widget is a
single tap target, so use `widget.onTap("widget", fn)` there. If no `"widget"` handler exists, a tap opens the
widget's `tapUrl` or Weblet, as before.

### Tap zones

With `tapZones` in the widget (see FORMAT.md) the home screen has separate tap regions. Handle one with its area name:
`widget.onTap("left", fn)` (also `"right"`, `"center"`, `"top"`, `"bottom"`, `"topleft"` …). A zone with an https `url` opens
that link instead. Zone taps also run any `"widget"` handler.

### Errors

The editor checks syntax while you type (red line + message under the toolbar). **Run** executes the script in the same
engine used on the home screen and prints runtime errors with line numbers in the console. Errors never fail silently:
a failing interval is stopped and reported; a script that exceeds its time budget is stopped.

## Examples

`examples/scripts/*.js` and ready-to-import `examples/widgets/*.weblet` / `*.wledit`.

```js
// Digital clock – device time, updates every second, works offline
function tick() {
  const t = widget.getCurrentTime();
  widget.setText("time", widget.pad(t.hours, 2) + ":" + widget.pad(t.minutes, 2) + ":" + widget.pad(t.seconds, 2));
  widget.setValue("seconds", t.seconds / 60 * 100);
}
tick();
widget.setInterval(tick, 1000);
```

```js
// Tap counter that survives restarts
let n = parseInt(widget.load("n", "0"), 10) || 0;
widget.onTap("widget", () => { n++; widget.save("n", n); widget.setText("count", n); });
widget.setText("count", n);
```

## Adding a scripted widget to the home screen

1. Add the widget to the **Library** (editor → *Add to library*, or Projects → ⋮ → *Add to library*).
2. Touch and hold an empty spot on the home screen → **Widgets** → **Weblet** → drag Small, Wide or Strip.
3. Pick your widget from the list.

Scripts with timers keep running while the screen is on through a small foreground service. Allow notifications for
Weblet (Android 13+) and, if updates stop, set battery usage for Weblet to *Unrestricted*. The service stops
automatically when no scripted widget is on the home screen, and scripts pause while the screen is off.

## Security model

- Scripts run in an embedded interpreter ([Mozilla Rhino](https://github.com/mozilla/rhino), interpreted mode) with
  **only** the standard ECMAScript built-ins plus the `widget` and `console` objects defined by Weblet. There is no
  Java bridge: `Packages`, `java`, reflection, class loading and `ClassShutter`-visible classes are all unavailable.
- The API only reads/writes the widget's own elements; scripts cannot see other widgets, files, credentials, the
  network or app internals. Colors, ids and text lengths are validated.
- Resource limits: every callback is interrupted after 250 ms (init 1.5 s) by an instruction observer that scripts cannot
  catch; max 8 timers, 32 tap handlers, 20,000 characters of script, 100 console lines, 16 storage keys.
  A script that exceeds its budget is halted. Memory is not metered precisely: an out-of-memory condition halts the script.
- All scripts run one at a time on a dedicated low-priority thread, never on the UI thread.
- Importing shows that a package contains a script. Nothing runs until you add it to the library and place it.
- Honest limit: the interpreter runs inside the app process (Android has no cheaper per-widget sandbox), so the
  protection is the absence of any host access rather than OS-level isolation.

## Notifications and sounds

```js
widget.notify("Title", "Body text", true); // text and the third argument are optional; true plays a sound
widget.playSound("alarm");                 // "notification" (default), "alarm" or "ringtone"
```

### What tapping a notification does

The third argument can also be an options object:

```js
widget.notify("Build finished", "All green", {
  sound: true,                          // play the notification sound
  url: "https://example.com/build/42",  // tapping opens this https link
  onClick: function () {                // tapping runs this inside the widget's script
    widget.setText("status", "[SYM_check] seen");
    widget.save("seen", "1");
  },
});
```

- `onClick` runs in the widget's own script (same limits and storage as any other callback) and shows nothing on screen; use it to
  change the widget, save state or start an update. It works while the widget is on the home screen with its script running.
  If the script is no longer running when the notification is tapped, Weblet opens the `url` instead (or the app if there is none).
- `url` must be `https://`; anything else is ignored with a script warning.
- `app: "com.pkg"` opens an installed app and `link: "tel:+1555"` opens a deep link, if declared in the widget's `launch` (see below); undeclared ones are ignored with a warning. Order of precedence on tap: `onClick`, then `app`/`link`, then `url`.
- With no options a tap just opens Weblet, as before. Up to 16 pending `onClick` handlers are kept per widget (oldest dropped).

### Limits

- Both are off if the user turns off **Settings → Allow widget notifications and sounds**.
- `notify` is limited to one per 10 seconds and 20 per hour per widget; `playSound` to one per 3 seconds. Extra calls are ignored without an error.
- Sounds are capped at 4 seconds. Notifications need the Android notification permission, which Weblet asks for when you add a scripted widget.
- Neither does anything in the editor preview.

## Icons in text

Any text (editor fields and `widget.setText` / `widget.setValue`) can contain Material Symbols as `[SYM_name]`, for example `[SYM_home] Home` or `widget.setText("temp", "[SYM_thermostat] " + t + "°")`. The icon takes the text's size and colour. All ~4,300 symbols are bundled in the app, so it works offline. In the editors, typing `[SYM_` opens a live-filtered list of the nearest names; tap one to insert it. Style (outlined, rounded, sharp), fill and weight are in Settings → Icons. Unknown names are shown as typed.

## On-demand update

With **Settings → On-demand update action** on (it is off by default), tapping a home-screen widget **5 times within about
2.5 seconds** blurs it and shows a spinner. Weblet then re-fetches the widget's data (if it has a data source), runs every
`widget.onUpdate(fn)` handler with the fresh variables, and redraws. The spinner shows for at least 0.9 seconds.

```js
widget.onUpdate(function (vars) {
  widget.setText("temp", "[SYM_thermostat] " + vars.temp + "°");
  widget.notify("Updated", "Temperature is " + vars.temp);
});
widget.requestUpdate(); // optional: trigger the same flow from code
```

While the setting is on, a plain tap on the widget no longer opens its `tapUrl` (scripts' `onTap` handlers and tap zones
still work), because every tap counts toward the 5.

## Data-less and data-driven widgets together

`widget.getData(name)` and `onData(vars)` read the variables declared in the widget's `data.vars`; they work the same way
for scheduled refreshes, the manual *Refresh* action and on-demand updates.

## Opening apps and links

Declare what the widget may open in the editor (**Allowed apps**, **Allowed link types**) or in `launch` (see FORMAT.md), then
use it from tap zones or scripts:

```js
// Tap zone "left" opens Spotify; "right" calls a number the script builds
widget.setTapTarget("left", { app: "com.spotify.music" });
widget.setTapTarget("right", { link: "tel:" + widget.load("number", "+15551234") });
widget.setTapTarget("right", null);               // clear it again

widget.notify("Missed call", "Tap to call back", { link: "tel:+15551234" });
```

- The new target is used the next time the widget is drawn (a moment after the script runs); taps are handled by Android
  directly, so it works even while the screen is locked-and-woken, without any script running at tap time.
- Calling a target that is not declared raises a script error (`setTapTarget`) or a warning (`notify`).
- If the "On-demand update action" setting is on, taps on the whole widget are counted instead of opening a `"widget"` target (zones still open theirs).
- There is no `widget.openApp()` called from a tap handler: Android blocks apps from starting other apps from the background, so targets are
  attached to the tap itself, which is the reliable way.
- In the editor preview, `setTapTarget` is accepted but nothing opens; `widget.notify` logs what it would open.
