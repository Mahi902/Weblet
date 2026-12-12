// Percent of the day elapsed; refreshes every 10 seconds.
function update() {
  const t = widget.getCurrentTime();
  const p = ((t.hours * 3600 + t.minutes * 60 + t.seconds) / 86400) * 100;
  widget.setText("percent", Math.floor(p) + "%");
  widget.setValue("bar", p);
  widget.setColor("bar", p > 80 ? "#FFF38BA8" : "#FF89B4FA");
}

update();
widget.setInterval(update, 10000);
