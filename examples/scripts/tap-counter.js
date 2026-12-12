// Counter that survives restarts using widget.save / widget.load.
let count = parseInt(widget.load("count", "0"), 10) || 0;

function render() {
  widget.setText("count", count);
  widget.setColor("count", count >= 10 ? "#FFA6E3A1" : "#FFCDD6F4");
}

widget.onTap("widget", function () {
  count++;
  widget.save("count", count);
  render();
});

render();
