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
