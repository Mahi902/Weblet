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
