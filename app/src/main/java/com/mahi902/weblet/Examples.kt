package com.mahi902.weblet

/** Ready-made scripted widgets: each is a layout (elements with IDs) plus a script. */
class Example(val name: String, val blurb: String, val elements: () -> List<Element>, val script: String)

object Examples {
    private fun big(id: String, text: String, size: Int = 40) =
        Element("text", id = id, text = text, textSize = size, bold = true, align = "center", maxLines = 1)
    private fun small(id: String, text: String, color: String = "", size: Int = 14) =
        Element("text", id = id, text = text, textSize = size, align = "center", maxLines = 2, color = color)

    val all = listOf(
        Example(
            "Digital clock", "Live HH:MM:SS from the device clock. Works offline, no JSON needed.",
            { listOf(Element("spacer", height = 4), big("time", "--:--:--"), small("date", "", "#FF8A6D00"), Element("spacer", height = 4), Element("progress", id = "seconds", height = 6)) },
            """
// Digital clock: reads the device time every second.
function tick() {
  const t = widget.getCurrentTime();
  const d = widget.getDate();
  widget.setText("time", widget.pad(t.hours, 2) + ":" + widget.pad(t.minutes, 2) + ":" + widget.pad(t.seconds, 2));
  widget.setText("date", d.weekdayName + ", " + d.monthName + " " + d.day);
  widget.setValue("seconds", t.seconds / 60 * 100);
}

tick();                       // draw immediately
widget.setInterval(tick, 1000); // then every second
""".trimIndent() + "\n",
        ),
        Example(
            "Countdown", "Days, hours and minutes until the next New Year.",
            { listOf(small("title", "Until New Year", "#FF8A6D00", 13), big("days", "--", 44), small("detail", "")) },
            """
// Countdown to the next January 1st (local time).
function update() {
  const now = new Date();
  const target = new Date(now.getFullYear() + 1, 0, 1, 0, 0, 0);
  let s = Math.floor((target - now) / 1000);
  const days = Math.floor(s / 86400); s -= days * 86400;
  const hours = Math.floor(s / 3600); s -= hours * 3600;
  const minutes = Math.floor(s / 60);
  widget.setText("title", "Until " + target.getFullYear());
  widget.setText("days", days + (days === 1 ? " day" : " days"));
  widget.setText("detail", hours + "h " + minutes + "m " + (s - minutes * 60) + "s");
}

update();
widget.setInterval(update, 1000);
""".trimIndent() + "\n",
        ),
        Example(
            "Tap counter", "Tap the widget to count. The number is remembered.",
            { listOf(small("label", "Taps", "#FF8A6D00", 13), big("count", "0", 48), small("hint", "Tap anywhere")) },
            """
// Counter that survives restarts using widget.save / widget.load.
let count = parseInt(widget.load("count", "0"), 10) || 0;

function render() {
  widget.setText("count", count);
  widget.setColor("count", count >= 10 ? "#FF2E7D32" : "#FF1A1A1A");
}

widget.onTap("widget", function () {
  count++;
  widget.save("count", count);
  render();
});

render();
""".trimIndent() + "\n",
        ),
        Example(
            "Day progress", "How much of today has passed, with a progress bar.",
            { listOf(small("label", "Today", "#FF8A6D00", 13), big("percent", "0%", 36), Element("spacer", height = 6), Element("progress", id = "bar", height = 10)) },
            """
// Percent of the day elapsed; refreshes every 10 seconds.
function update() {
  const t = widget.getCurrentTime();
  const p = ((t.hours * 3600 + t.minutes * 60 + t.seconds) / 86400) * 100;
  widget.setText("percent", Math.floor(p) + "%");
  widget.setValue("bar", p);
  widget.setColor("bar", p > 80 ? "#FFC62828" : "#FF8A6D00");
}

update();
widget.setInterval(update, 10000);
""".trimIndent() + "\n",
        ),
    )
}

object ApiDocs {
    val text = """
WIDGET API (global object: widget)

Content
  widget.setText(id, text)        Set an element's text.
  widget.setValue(id, value)      Text element: shows the value. Progress element: 0–100.
  widget.setColor(id, color)      "#RRGGBB" or "#AARRGGBB".
  widget.setBackground(color)     Widget background color.
  widget.show(id) / hide(id)      Hidden elements take no space.

Events and timers
  widget.onTap(id, callback)      id is an element ID or "widget" (whole widget).
                                  On the home screen the widget is one tap target, so use "widget" there.
  Icons: put [SYM_name] in any text, e.g. widget.setText("t", "[SYM_bolt] 80%").
  widget.onTap(zone, callback)    Zones from the widget's tap zones: left, right, center, top, bottom, topleft ...
  widget.notify(title, text, opts) Posts a notification. text and opts are optional. opts is true (play a tone) or an object:
                                  { sound: true, url: "https://...", onClick: function () { ... } }
                                  Tapping opens the https url, or runs onClick inside the widget's script (silently);
                                  with no opts a tap opens Weblet. Limited to 1 per 10 s and 20 per hour per widget;
                                  needs "Allow widget notifications and sounds". In the editor preview it only logs here.
                                  opts also accepts app: "com.pkg" or link: "tel:+1…" (must be declared in Allowed apps / link types).
  widget.setTapTarget(zone, target)  Change what a tap zone (or "widget") opens at runtime: { app: "com.spotify.music" },
                                  { link: "tel:+15551234" } or an https string; null clears it. Targets must be declared in the
                                  widget's Allowed apps / Allowed link types (https is always allowed), else an error is raised.
  widget.playSound(name)          Plays a short sound: "notification" (default), "alarm" or "ringtone". 1 per 3 s.
  widget.onUpdate(fn)             Runs on an on-demand update (tap the widget 5 times quickly; needs the "On-demand update action"
                                  setting on). Data is re-fetched first; fn receives the fresh data variables.
  widget.requestUpdate()          Starts an on-demand update from the script (does nothing if the setting is off).
                                  In the editor use Test update to run your onUpdate handlers.
  widget.setInterval(fn, ms)      Repeats. Minimum 100 ms (home screen updates at most about once a second).
  widget.setTimeout(fn, ms)       Runs once.
  widget.clearInterval(id) / clearTimeout(id)

Data and time
  widget.getData(name)            Value of a data variable (string) or undefined.
  widget.getCurrentTime()         { hours, minutes, seconds, milliseconds, hours12, ampm, timestamp, utcOffsetMinutes }
  widget.getDate()                { year, month (1–12), day, weekday (0=Sun), weekdayName, monthName, dayOfYear, iso }
  widget.pad(n, width)            Zero-pad: pad(7, 2) = "07".

Storage (small, survives restarts)
  widget.save(key, value) / widget.load(key, default) / widget.remove(key)
  Up to 16 keys, values up to 256 characters.

Lifecycle (optional global functions)
  Top-level code      Runs once when the widget starts.
  onInit()            Called right after top-level code.
  onRender()          Called just before each frame is drawn.
  onData(vars)        Called when JSON data variables were refreshed.
  onDestroy()         Called when the widget is removed or the script stops.

Also available: console.log / warn / error, Math, Date, JSON, and standard JavaScript (ES6).
Not available: network, files, DOM, Java or Android APIs.
Limits: 250 ms per callback, 8 timers, 32 tap handlers, 20,000 characters of script.
""".trimIndent()
}
