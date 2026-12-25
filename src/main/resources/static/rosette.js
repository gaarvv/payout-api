// Draws the rosette: the woven line pattern found on banknotes. Each line stands for a share of the requests sent.

const POINTS = 720;
const TURN = Math.PI * 2;
const still = matchMedia('(prefers-reduced-motion: reduce)');

// How strongly a line is drawn in each state: [opacity, width]
const LOOK = {
  idle:     [0.62, 0.9],
  waiting:  [0.13, 0.7],
  flash:    [1.00, 1.8],
  repeated: [0.40, 0.8],
  rejected: [0.10, 0.6],
  created:  [1.00, 4.2],
};

const ease = t => 1 - Math.pow(1 - t, 3);

export class Rosette {
  constructor(canvas, count = 100) {
    this.canvas = canvas;
    this.ctx = canvas.getContext('2d');
    this.lines = Array.from({ length: count }, (_, i) => ({
      opacity: LOOK.idle[0], width: LOOK.idle[1], target: 'idle', flashUntil: 0,
      // A private wobble, used when the pattern comes undone.
      wobble: [2 + (i * 7) % 4, 5 + (i * 3) % 5, i * 2.399, i * 1.731],
    }));
    this.shape = { petals: 8, depth: 0.2, inner: 24, fine: 0.05 };
    this.open = 0;    // 0 is a plain ring, 1 is the full pattern
    this.fray = 0;    // 0 is neatly woven, 1 has come undone
    this.drawn = 0;   // how much of each line has been drawn
    this.tweens = new Map();
    this.colourUntil = 0;
    new ResizeObserver(() => this.wake()).observe(canvas);
  }

  /** Weaves the pattern in, line by line. Runs once, when the page opens. */
  weave(shape) {
    this.shape = shape;
    this.tween('drawn', 1, 1700);
    this.tween('open', 1, 2100);
  }

  /** Draws the finished pattern straight away. */
  print(shape) {
    Object.assign(this, { shape, drawn: 1, open: 1 });
    this.wake();
  }

  /** Closes the pattern into a ring, then opens it with another note's shape. */
  async become(shape) {
    this.setAll('idle');
    this.colourUntil = performance.now() + 900;
    this.tween('fray', 0, 300);
    await this.tween('open', 0, 320);
    this.shape = shape;
    await this.tween('open', 1, 900);
  }

  setAll(state) {
    for (const line of this.lines) { line.target = state; line.flashUntil = 0; }
    this.wake();
  }

  /** Marks the lines that belong to request {@code index} out of {@code total}. */
  mark(index, total, state) {
    const share = this.lines.length / total;
    for (let i = Math.floor(index * share); i < Math.floor((index + 1) * share); i++) {
      this.lines[i].target = state === 'created' && i !== Math.floor(index * share) ? 'repeated' : state;
      this.lines[i].flashUntil = performance.now() + 260;
    }
    this.wake();
  }

  tween(name, to, ms) {
    if (still.matches) ms = 0;
    return new Promise(done => {
      this.tweens.set(name, { from: this[name], to, start: performance.now(), ms, done });
      this.wake();
    });
  }

  wake() {
    if (this.frame) return;
    this.frame = requestAnimationFrame(now => { this.frame = 0; if (this.step(now)) this.wake(); });
  }

  /** Moves everything one step and draws it. Returns whether anything is still moving. */
  step(now) {
    let moving = now < this.colourUntil;
    for (const [name, t] of this.tweens) {
      const part = t.ms ? Math.min(1, Math.max(0, (now - t.start) / t.ms)) : 1;
      this[name] = t.from + (t.to - t.from) * ease(part);
      if (part === 1) { this.tweens.delete(name); t.done(); } else moving = true;
    }
    for (const line of this.lines) {
      const flashing = now < line.flashUntil;
      const [opacity, width] = LOOK[flashing ? 'flash' : line.target];
      const pace = still.matches ? 1 : flashing ? 0.6 : 0.12;
      line.opacity += (opacity - line.opacity) * pace;
      line.width += (width - line.width) * pace;
      if (flashing || Math.abs(opacity - line.opacity) > 0.004 || Math.abs(width - line.width) > 0.02) moving = true;
    }
    this.draw();
    return moving || this.tweens.size > 0;
  }

  draw() {
    const { canvas, ctx } = this;
    const scale = Math.min(devicePixelRatio || 1, 2);
    const size = Math.round(canvas.clientWidth * scale);
    if (!size) return;
    if (canvas.width !== size) canvas.width = canvas.height = size;
    ctx.clearRect(0, 0, size, size);
    ctx.strokeStyle = getComputedStyle(canvas).getPropertyValue('--ink');
    ctx.lineJoin = 'round';
    // Faint lines first, so the one that matters is never covered.
    const order = this.lines.map((line, i) => [line, i]).sort((a, b) => a[0].width - b[0].width);
    for (const [line, i] of order) this.drawLine(line, i, size / 2, scale);
    ctx.globalAlpha = 1;
  }

  drawLine(line, index, centre, scale) {
    const { ctx, shape, open, fray } = this;
    const place = index / this.lines.length;
    const phase = TURN * place;
    const [slow, fast, a, b] = line.wobble;
    // Lines start one after another while the pattern is being woven.
    const reach = Math.min(1, Math.max(0, this.drawn * 1.7 - 0.7 * place));
    const last = Math.round(POINTS * reach);
    if (last < 1) return;
    ctx.beginPath();
    for (let p = 0; p <= last; p++) {
      const angle = TURN * p / POINTS;
      let radius = 0.7
        + open * shape.depth * Math.cos(shape.petals * angle + phase)
        + open * shape.fine * Math.cos(shape.inner * angle - 2 * phase);
      if (fray) {
        radius += fray * (0.13 * Math.sin(slow * angle + a) + 0.07 * Math.sin(fast * angle + b));
        radius *= 1 - 0.13 * fray; // loose lines reach further out, so pull them in to stay on the canvas
      }
      const x = centre + centre * radius * Math.cos(angle);
      const y = centre + centre * radius * Math.sin(angle);
      if (p) ctx.lineTo(x, y); else ctx.moveTo(x, y);
    }
    ctx.globalAlpha = line.opacity;
    ctx.lineWidth = line.width * scale;
    ctx.stroke();
  }
}
