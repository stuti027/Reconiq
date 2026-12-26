/*
 * Visual effects for the ReconIQ login theme. Keep the strip code in step with
 * frontend/src/components/CurrencyStrip.tsx.
 */
(() => {
  const SYMBOLS = ["₹", "$", "€", "£", "¥"];
  const MATCH_EVERY_MS = 4200;
  const MATCH_MS = 2400;
  // Symbols within this many pixels of the cursor grow, the closest ones the most.
  const LENS_RADIUS = 110;
  const LENS_GROWTH = 1.1;
  const HALO_SIZE = 48;

  const between = (low, high) => low + Math.random() * (high - low);

  /** Random columns. The speeds are spread evenly and then shuffled, so neighbours rarely move together. */
  function makeLanes(width) {
    const count = Math.min(Math.max(Math.round(width / 62), 4), 16);
    const column = width / count;
    const speeds = Array.from({ length: count }, (_, i) => 14 + (i / (count - 1)) * 52 + between(-3, 3));
    for (let i = count - 1; i > 0; i--) {
      const other = Math.floor(Math.random() * (i + 1));
      [speeds[i], speeds[other]] = [speeds[other], speeds[i]];
    }
    return speeds.map((speed, i) => {
      const size = Math.max(column * between(0.26, 0.56), 11);
      return {
        x: (i + 0.5 + between(-0.14, 0.14)) * column,
        speed,
        size,
        opacity: between(0.35, 0.75),
        gap: size * between(2.4, 3.4) + 18,
      };
    });
  }

  /** Each symbol's glow, blurred once and reused. Blurring live on every frame is too slow. */
  function makeHalos() {
    const halos = new Map();
    for (const symbol of [...SYMBOLS, "✓"]) {
      const halo = document.createElement("canvas");
      halo.width = halo.height = HALO_SIZE * 3;
      const ctx = halo.getContext("2d");
      if (!ctx) continue;
      ctx.font = `600 ${HALO_SIZE}px "DM Sans", sans-serif`;
      ctx.textAlign = "center";
      ctx.textBaseline = "middle";
      ctx.shadowColor = "#e6f1f5";
      ctx.shadowBlur = HALO_SIZE * 0.75;
      // The symbol itself is drawn outside the canvas, so only its glow is kept.
      ctx.shadowOffsetX = 1000;
      for (let i = 0; i < 2; i++) ctx.fillText(symbol, HALO_SIZE * 1.5 - 1000, HALO_SIZE * 1.5);
      halos.set(symbol, halo);
    }
    return halos;
  }

  function drawStrip(canvas) {
    const ctx = canvas.getContext("2d");
    if (!ctx) return () => undefined;

    const still = window.matchMedia("(prefers-reduced-motion: reduce)").matches;
    const randomSymbol = () => SYMBOLS[Math.floor(Math.random() * SYMBOLS.length)];
    const halos = makeHalos();
    let width = 0;
    let height = 0;
    let lanes = [];
    let marks = [];
    let match = null;
    let lastMatch = performance.now();
    let previous = lastMatch;
    let frame = 0;
    let cursor = null;

    const resize = () => {
      const ratio = window.devicePixelRatio || 1;
      // A change of height alone (a phone hiding its address bar) keeps the same columns.
      if (canvas.clientWidth !== width) lanes = makeLanes(canvas.clientWidth);
      width = canvas.clientWidth;
      height = canvas.clientHeight;
      canvas.width = width * ratio;
      canvas.height = height * ratio;
      ctx.setTransform(ratio, 0, 0, ratio, 0, 0);
      match = null;
      marks = lanes.flatMap((lane, index) => {
        const start = -Math.random() * lane.gap;
        return Array.from({ length: Math.ceil(height / lane.gap) + 1 }, (_, i) => ({
          lane: index,
          y: start + i * lane.gap,
          symbol: randomSymbol(),
          zoom: 0,
        }));
      });
    };

    const startMatch = (now) => {
      const visible = marks.filter((mark) =>
          mark.y > 60 && mark.y < height - 170 && lanes[mark.lane].x < width * 0.8 && lanes[mark.lane].opacity > 0.45
      );
      const pairs = [];
      visible.forEach((a, i) =>
        visible.slice(i + 1).forEach((b) => {
          const apart = Math.abs(a.lane - b.lane);
          if (a.symbol === b.symbol && apart > 0 && apart < 4 && Math.abs(a.y - b.y) < 200) pairs.push([a, b]);
        })
      );
      if (pairs.length === 0) return;
      const [a, b] = pairs[Math.floor(Math.random() * pairs.length)];
      match = { a, b, start: now };
      lastMatch = now;
    };

    const draw = (now) => {
      const seconds = Math.min((now - previous) / 1000, 0.1);
      previous = now;
      ctx.clearRect(0, 0, width, height);
      ctx.textAlign = "center";
      ctx.textBaseline = "middle";

      for (const mark of marks) {
        const lane = lanes[mark.lane];
        if (!still) mark.y += lane.speed * seconds;
        const distance = cursor ? Math.hypot(lane.x - cursor.x, mark.y - cursor.y) : LENS_RADIUS;
        const near = Math.max(1 - distance / LENS_RADIUS, 0);
        // Eased, so symbols swell and settle back instead of jumping.
        mark.zoom += (near * (2 - near) - mark.zoom) * (1 - Math.exp(-seconds * 9));
        const count = Math.ceil(height / lane.gap) + 1;
        if (mark.y > height + lane.gap / 2) {
          mark.y -= count * lane.gap;
          mark.symbol = randomSymbol();
          mark.zoom = 0;
        }
      }

      if (!still && !match && now - lastMatch > MATCH_EVERY_MS) startMatch(now);
      if (match && now - match.start > MATCH_MS) {
        match.a.symbol = randomSymbol();
        match.b.symbol = randomSymbol();
        match = null;
      }

      const progress = match ? (now - match.start) / MATCH_MS : 0;
      const glow = Math.min(progress / 0.2, 1) * Math.min((1 - progress) / 0.2, 1);

      if (match) {
        const reach = Math.min(Math.max((progress - 0.15) / 0.25, 0), 1);
        const ax = lanes[match.a.lane].x;
        const bx = lanes[match.b.lane].x;
        ctx.globalAlpha = glow * 0.8;
        ctx.strokeStyle = "#d5e0e4";
        ctx.lineWidth = 1.5;
        ctx.beginPath();
        ctx.moveTo(ax, match.a.y);
        ctx.lineTo(ax + (bx - ax) * reach, match.a.y + (match.b.y - match.a.y) * reach);
        ctx.stroke();
      }

      // Enlarged symbols are drawn last, on top of their neighbours.
      for (const mark of [...marks].sort((a, b) => a.zoom - b.zoom)) {
        const lane = lanes[mark.lane];
        const matched = match !== null && (mark === match.a || mark === match.b);
        // A band of light drifts through the columns, so the symbols shine in turn.
        const shine = 0.5 + 0.5 * Math.sin(now / 650 + mark.lane * 1.9 - mark.y / 110);
        ctx.globalAlpha = matched ? lane.opacity + (1 - lane.opacity) * glow : lane.opacity * (0.7 + 0.45 * shine);
        // Matched symbols fade out at the end, so the replacement symbol doesn't pop in at full strength.
        if (matched && progress > 0.8) ctx.globalAlpha = glow * lane.opacity;
        ctx.globalAlpha += (1 - ctx.globalAlpha) * mark.zoom;
        const alpha = ctx.globalAlpha;
        const lit = Math.max(matched ? glow : 0, mark.zoom);
        const symbol = matched && progress > 0.48 ? "✓" : mark.symbol;
        const size = lane.size * (1 + LENS_GROWTH * mark.zoom);
        const halo = halos.get(symbol);
        if (halo) {
          const span = size * 3 * (1 + 0.35 * lit);
          ctx.globalAlpha = alpha * Math.max(0.35 + 0.65 * shine, lit);
          ctx.drawImage(halo, lane.x - span / 2, mark.y - span / 2, span, span);
        }
        ctx.globalAlpha = alpha;
        // Silver: grey metal that turns white as the light passes over it.
        const polish = Math.max(shine ** 2, lit);
        ctx.fillStyle = `rgb(${168 + 87 * polish}, ${182 + 73 * polish}, ${190 + 65 * polish})`;
        ctx.font = `600 ${size}px "DM Sans", sans-serif`;
        ctx.fillText(symbol, lane.x, mark.y);
      }
      ctx.globalAlpha = 1;

      if (!still) frame = requestAnimationFrame(draw);
    };

    const onResize = () => {
      resize();
      if (still) draw(performance.now());
    };

    // Listens on the window but reacts only over the strip, never over the login box.
    const onPointerMove = (event) => {
      const box = canvas.getBoundingClientRect();
      const x = event.clientX - box.left;
      cursor = event.pointerType !== "touch" && x < width ? { x, y: event.clientY - box.top } : null;
    };
    const onPointerLeave = () => {
      cursor = null;
    };

    onResize();
    if (!still) frame = requestAnimationFrame(draw);
    window.addEventListener("resize", onResize);
    window.addEventListener("pointermove", onPointerMove);
    document.documentElement.addEventListener("pointerleave", onPointerLeave);

    return () => {
      cancelAnimationFrame(frame);
      window.removeEventListener("resize", onResize);
      window.removeEventListener("pointermove", onPointerMove);
      document.documentElement.removeEventListener("pointerleave", onPointerLeave);
    };
  }

  function addWordmark() {
    // Colours the "IQ" as in the app. Without the script the plain text wordmark is still there.
    const title = document.getElementById("kc-header-wrapper");
    if (!title || title.textContent.trim() !== "ReconIQ") return;
    const iq = document.createElement("span");
    iq.className = "rq-iq";
    iq.textContent = "IQ";
    title.replaceChildren("Recon", iq);
  }

  function addScale(username, password) {
    const scale = document.getElementById("rq-scale");
    if (!scale || !username || !password) return;
    const update = () => scale.classList.toggle("rq-tilted", username.value !== "" && password.value === "");
    for (const field of [username, password]) {
      field.addEventListener("input", update);
      field.addEventListener("change", update);
    }
    update();
  }

  /*
   * Draws each typed character as a rupee sign, then a dot, on top of the real password field.
   * It reads only the length of the value and never writes to the field, so the submitted value is what was typed.
   */
  function addPasswordMask(password) {
    if (!password) return;
    const RUPEE_MS = 380;
    const holder = password.parentElement;
    const mask = document.createElement("span");
    mask.className = "rq-mask";
    mask.setAttribute("aria-hidden", "true");
    const cells = document.createElement("span");
    cells.style.cssText = "display:flex;width:auto";
    mask.append(cells);
    holder.append(mask);

    // One cell is as wide as one of the browser's own dots, so the caret stays in step.
    const measure = () => {
      const probe = document.createElement("canvas").getContext("2d");
      const style = getComputedStyle(password);
      probe.font = `${style.fontWeight} ${style.fontSize} ${style.fontFamily}`;
      const width = probe.measureText("\u2022").width + parseFloat(style.letterSpacing || "0");
      mask.style.setProperty("--rq-cell", `${width}px`);
    };

    const toDot = (cell) => {
      cell.textContent = "\u2022";
      cell.className = "";
    };

    const newCell = (asRupee) => {
      const cell = document.createElement("span");
      if (asRupee) {
        cell.textContent = "\u20b9";
        cell.className = "rq-rupee";
        setTimeout(toDot, RUPEE_MS, cell);
      } else {
        toDot(cell);
      }
      return cell;
    };

    const followScroll = () => {
      cells.style.transform = `translateX(${-password.scrollLeft}px)`;
    };

    const update = (event) => {
      const length = password.value.length;
      holder.classList.toggle("rq-masked", length > 0);
      if (event && event.inputType === "insertText" && length > 0) {
        const index = Math.max((password.selectionStart ?? length) - 1, 0);
        // Typing over a selection removes the selected characters first.
        for (let extra = cells.children.length + 1 - length; extra > 0; extra--) cells.children[index]?.remove();
        cells.insertBefore(newCell(true), cells.children[index] ?? null);
      }
      while (cells.children.length > length) cells.lastElementChild.remove();
      while (cells.children.length < length) cells.append(newCell(false));
      followScroll();
    };

    measure();
    document.fonts?.ready.then(measure);
    password.addEventListener("input", update);
    password.addEventListener("change", update);
    for (const name of ["scroll", "keyup", "click", "focus", "blur"]) password.addEventListener(name, followScroll);
    update();
  }

  document.addEventListener("DOMContentLoaded", () => {
    const canvas = document.createElement("canvas");
    canvas.className = "rq-strip";
    canvas.setAttribute("aria-hidden", "true");
    document.body.prepend(canvas);
    drawStrip(canvas);

    const username = document.getElementById("username");
    const password = document.getElementById("password");
    const form = document.getElementById("kc-form-login");
    addWordmark();
    if (!form) return;
    addScale(username, password);
    addPasswordMask(password);

    form.addEventListener("submit", () => form.classList.add("rq-submitting"));
    // Coming back with the browser's Back button restores the page as it was left.
    window.addEventListener("pageshow", (event) => {
      if (!event.persisted) return;
      form.classList.remove("rq-submitting");
      document.getElementById("kc-login").disabled = false;
    });
  });
})();
