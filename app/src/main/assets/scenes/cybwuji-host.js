/* WuOS — l'hôte des compagnons de MemoChat (les Cybwuji : Nuage, Luna…) sur l'accueil du téléphone.
 * Leurs corps et leurs vies viennent tels quels de MemoChat (cybwuji.js, compilé depuis Usy2 :
 * frontend/src/features/messages/cybwuji/companion/) ; ceci est leur moteur (engine.ts), porté :
 * leurs perchoirs sont les rangées d'applis (au lieu des bulles), le sol est le haut du dock, et les
 * touches arrivent de WuOS par le pont commun (la scène, elle, ne reçoit aucun toucher).
 * Lancé seulement si l'adresse le demande (?c=nuage) ; toujours derrière les applis. */
(function () {
  'use strict';
  // One bridge for every companion's file (all are loaded; only the scene's own companion lives: window.companionNow).
  const LINK = window.companionLink || (window.companionLink = { apps: [], dock: 0 });
  window.companionHome = (apps, dock) => { LINK.apps = apps.map(a => ({ k: a[0], left: a[1], top: a[2], width: a[3], height: a[4] })); LINK.dock = dock; };
  window.companionTap = (x, y) => { const C = window.companionNow; if (C && C.poke) C.poke(x, y); };
  window.companionGrab = (x, y, sure) => { const C = window.companionNow; return !!(C && C.grab && C.grab(x, y, sure)); };
  window.companionDrag = (x, y) => { const C = window.companionNow; if (C && C.drag) C.drag(x, y); };
  window.companionDrop = () => { const C = window.companionNow; if (C && C.drop) C.drop(); };
  // News from WuOS: the battery (Mochi feels it), a new message (it goes to the Messages app's row).
  window.companionBattery = (pct, plugged) => { const C = window.companionNow; if (C && C.battery) C.battery(pct, plugged); };
  window.companionNews = (x, y) => { const C = window.companionNow; if (C && C.news) C.news(x, y); };
  window.companionWhere = () => { const C = window.companionNow; return C && C.grab ? [Math.round(C.x), Math.round(C.y)] : null; };

  const HUE = { nuage: 195, luna: 265, mochi: 38, bulle: 155, quartz: 285, cubo: 150, ruban: 15 };   // (the last three: WuOS's own, cybwuji-wuos.js)   // their own colours (MemoChat's draw.ts)
  const STEP = 1 / 30, SVGNS = 'http://www.w3.org/2000/svg';
  const clamp = (v, a, b) => Math.max(a, Math.min(b, v)), lerp = (a, b, t) => a + (b - a) * t, rnd = (a, b) => a + Math.random() * (b - a), n = v => v.toFixed(1);
  class Spring { constructor(v, k = 90, d = 16) { this.v = v; this.t = v; this.vel = 0; this.k = k; this.d = d; } step(dt) { const a = this.k * (this.t - this.v) - this.d * this.vel; this.vel += a * dt; this.v += this.vel * dt; return this.v; } kick(v) { this.vel += v; } }

  function start(who) {
    const make = window.CybwujiMakes && window.CybwujiMakes[who];
    if (!make) return;
    const layer = document.createElement('div');
    layer.className = 'cyb-pet-layer'; layer.setAttribute('aria-hidden', 'true');
    layer.style.cssText = 'position:fixed;inset:0;pointer-events:none;overflow:hidden';
    document.body.appendChild(layer);
    // light or dark, as the theme is (and when it changes)
    const tone = () => document.documentElement.classList.toggle('msg-light', !!(window.NyxNT && NyxNT.pal && NyxNT.pal.light));
    tone(); if (window.NyxNT && NyxNT.onPalette) NyxNT.onPalette(tone);
    // its shadow, then under one glow its toy, itself, what's in front, what it gives off (as MemoChat's engine now)
    const svg = document.createElementNS(SVGNS, 'svg'), glow = document.createElementNS(SVGNS, 'g'); svg.setAttribute('class', 'cyb-pet-svg'); glow.setAttribute('class', 'cyb-pet-glow');
    const gs = {}; for (const k of ['back', 'rig', 'front', 'fx']) glow.appendChild(gs[k] = document.createElementNS(SVGNS, 'g'));
    svg.append(gs.shadow = document.createElementNS(SVGNS, 'g'), glow);
    layer.appendChild(svg);
    // MemoChat's patcher: the SVG on the page brought to each image's description, its elements reused (no innerHTML 30 times a second)
    const patch = window.CybwujiPatch || ((el, m) => { el.innerHTML = m; });
    const still = matchMedia('(prefers-reduced-motion: reduce)').matches;
    const g = { W: 0, H: 0, GROUND: 0, PR: [], T: 0 };
    const me = { x: 200, y: 300, vx: 0, vy: 0, face: 1, fv: new Spring(1, 200, 24), look: { x: 200, y: 300 }, eyes: 'open', mouth: 'smile',
      blinkAt: 2, blinking: 0, blinkOpen: 1, held: false, blush: new Spring(0, 60, 12), sleepy: 0 };
    const hold = { x: 0, y: 0 }, fxs = [];
    let current = null, last = '', grab = null, power = null;

    // The world: the screen, the dock's top as the ground, each row of apps as one perch (like a bubble's top).
    const rows = new Map();   // a row's identity (its first app), so that a perch stays the same thing from one image to the next
    function measure() { g.W = innerWidth; g.H = innerHeight; g.GROUND = (LINK.dock || g.H) - 10; }
    function perches() {
      const a = LINK.apps.filter(r => r.top > 12 && r.top < g.GROUND - 24).slice().sort((p, q) => p.top - q.top || p.left - q.left), out = [];
      for (const r of a) {
        const row = out.find(p => Math.abs(p.y - r.top) < 6 && r.left - p.right < 40);
        if (row) { row.right = Math.max(row.right, r.left + r.width - 4); row.x1 = row.right - 6; row.bottom = Math.max(row.bottom, r.top + r.height); continue; }
        let el = rows.get(r.k); if (!el) rows.set(r.k, el = { k: r.k });
        out.push({ x0: r.left + 10, x1: r.left + r.width - 10, left: r.left + 4, right: r.left + r.width - 4, y: r.top, bottom: r.top + r.height, el });
      }
      return out;
    }
    const perchOf = el => (el ? g.PR.find(p => p.el === el) || null : null);
    const surfaceBelow = (x, y) => { let s = g.GROUND; for (const p of g.PR) if (x > p.left && x < p.right && p.y >= y - 2 && p.y < s) s = p.y; return s; };
    const landY = (x, py, y, r) => { for (const q of g.PR) if (x > q.left && x < q.right && py + r <= q.y + 7 && y + r >= q.y) return { y: q.y, el: q.el }; return y + r >= g.GROUND ? { y: g.GROUND, el: null } : null; };
    function* wait(s) { let t = 0; while (t < s) t += yield; }
    function* until(fn, max = 10) { let t = 0; while (!fn() && t < max) t += yield; }
    function bit(txt, x, y) {
      if (still) return;
      const e = document.createElement('span'); e.className = 'cyb-pet-bit'; e.textContent = txt; e.style.left = x + 'px'; e.style.top = y + 'px'; layer.appendChild(e);
      e.animate([{ transform: 'translate(-50%,0) scale(.6)', opacity: 0 }, { transform: 'translate(-50%,-14px) scale(1)', opacity: 1, offset: 0.3 }, { transform: 'translate(-50%,-34px) scale(1.1)', opacity: 0 }],
        { duration: 1300, easing: 'ease-out' }).finished.then(() => e.remove(), () => e.remove());
    }
    function faceSVG(cx, cy, o = {}) {   // MemoChat's faces, as they are
      const s = o.s ?? 1, gap = (o.gap ?? 4.2) * s, [rx0, ry0] = o.ref ?? [cx, cy];
      const lx = clamp((me.look.x - rx0) / 60, -1, 1), ly = clamp((me.look.y - ry0) / 60, -1, 1), fx = (o.fx ?? 0) + lx * 1.2 * s, fy = ly * 0.9 * s;
      const open = clamp((me.eyes === 'wide' ? 1.15 : 1) * me.blinkOpen, 0, 1.15), sw = n(1.5 * s);
      let e = '';
      for (const side of [-1, 1]) {
        const x = side * gap + fx, y = fy;
        if (me.eyes === 'happy') e += `<path class="ln" stroke-width="${sw}" d="M${n(x - 2.1 * s)} ${n(y + 0.5 * s)} q${n(2.1 * s)} ${n(-2.5 * s)} ${n(4.2 * s)} 0"/>`;
        else if (me.eyes === 'closed' || open < 0.2) e += `<path class="ln" stroke-width="${sw}" d="M${n(x - 1.7 * s)} ${n(y)} q${n(1.7 * s)} ${n(-1.7 * s)} ${n(3.4 * s)} 0"/>`;
        else if (me.eyes === 'dizzy') { const a = g.T * 9 * side, r = 1.8 * s; e += `<path class="ln" stroke-width="${n(1.1 * s)}" d="M${n(x + Math.cos(a) * r)} ${n(y + Math.sin(a) * r)} A${n(r)} ${n(r)} 0 1 1 ${n(x + Math.cos(a + 2.4) * r)} ${n(y + Math.sin(a + 2.4) * r)}"/>`; }
        else e += `<ellipse class="ey" cx="${n(x)}" cy="${n(y)}" rx="${n(1.5 * s)}" ry="${n(1.9 * s * open)}"/>`;
      }
      const mx = fx * 0.8, my = 4.4 * s + fy * 0.4, k = s, w1 = n(1.3 * k);
      const M = {
        smile: `<path class="ln" stroke-width="${w1}" d="M${n(mx - 2.4 * k)} ${n(my)} q${n(2.4 * k)} ${n(2.3 * k)} ${n(4.8 * k)} 0"/>`,
        cat: `<path class="ln" stroke-width="${w1}" d="M${n(mx - 3 * k)} ${n(my)} q${n(1.5 * k)} ${n(1.6 * k)} ${n(3 * k)} 0 q${n(1.5 * k)} ${n(1.6 * k)} ${n(3 * k)} 0"/>`,
        o: `<ellipse class="ln gl" stroke-width="${n(1.2 * k)}" cx="${n(mx)}" cy="${n(my + 0.8 * k)}" rx="${n(1.6 * k)}" ry="${n(2 * k)}"/>`,
        flat: `<path class="ln" stroke-width="${n(1.2 * k)}" d="M${n(mx - 2 * k)} ${n(my + 0.6 * k)} h${n(4 * k)}"/>`,
        sad: `<path class="ln" stroke-width="${n(1.2 * k)}" d="M${n(mx - 2.4 * k)} ${n(my + 1.6 * k)} q${n(2.4 * k)} ${n(-2 * k)} ${n(4.8 * k)} 0"/>`,
        laugh: `<path class="fl" d="M${n(mx - 3 * k)} ${n(my - 0.4 * k)} h${n(6 * k)} q0 ${n(4.4 * k)} ${n(-3 * k)} ${n(4.4 * k)} q${n(-3 * k)} 0 ${n(-3 * k)} ${n(-4.4 * k)} z"/>`,
        chomp: `<path class="ln gl" stroke-width="${n(1.2 * k)}" d="M${n(mx - 2.8 * k)} ${n(my - 0.4 * k)} q${n(2.8 * k)} ${n(4.6 * k)} ${n(5.6 * k)} 0 z"/>`,
      };
      const bl = Math.max(me.blush.v, me.eyes === 'happy' || me.eyes === 'closed' ? 0.6 : 0, o.cheeks ?? 0);
      const ck = bl > 0.05 ? [-1, 1].map(sd => `<ellipse class="ck" opacity="${n(Math.min(1, bl))}" cx="${n(sd * (gap + 2.8 * s) + fx * 0.8)}" cy="${n(2.6 * s + fy)}" rx="${n(2.3 * s)}" ry="${n(1.3 * s)}"/>`).join('') : '';
      return `<g transform="translate(${n(cx)} ${n(cy)}) rotate(${n(o.rot ?? 0)})">${ck}${e}${M[me.mouth] ?? M.smile}</g>`;
    }
    const ctx = {
      g, me, hold,
      follow(dt, k, d) { me.vx += ((hold.x - me.x) * k - me.vx * d) * dt; me.vy += ((hold.y - me.y) * k - me.vy * d) * dt; me.x += me.vx * dt; me.y += me.vy * dt; },
      face(e, m = 'smile') { me.eyes = e; me.mouth = m; },
      wait, until, bit,
      fx(kind, x, y, vx = 0, vy = 0, life = 0.8, size = 1) { if (fxs.length >= 90) fxs.shift(); fxs.push({ kind, x, y, vx, vy, life, max: life, size }); },
      faceSVG,
      shadow(x, y, w) { const s = surfaceBelow(x, y), air = clamp((s - y) / 120, 0, 1); return `<ellipse class="shadow" cx="${n(x)}" cy="${n(s + 1)}" rx="${n(w * (1 - air * 0.5))}" ry="${n(2.4 * (1 - air * 0.5))}" opacity="${n(0.35 * (1 - air))}"/>`; },
      perchOf, surfaceBelow, landY,
      poke() { /* MemoChat's living scenes: none here */ },
    };
    measure(); g.PR = perches();
    const C = make(ctx);
    layer.style.setProperty('--h', String(HUE[who] ?? 200)); layer.style.setProperty('--th', String(C.toyHue));
    // what it gives off: sparks, rain, splashes (engine.ts)
    function stepFx(dt) {
      for (let i = fxs.length - 1; i >= 0; i--) {
        const p = fxs[i]; p.life -= dt;
        if (p.kind === 'rain') { const py = p.y; p.vy += 600 * dt; p.x += p.vx * dt; p.y += p.vy * dt; const s = landY(p.x, py, p.y, 0); if (s) { fxs.splice(i, 1); for (const d of [-1, 1]) fxs.push({ kind: 'splash', x: p.x, y: s.y - 1, vx: d * rnd(10, 30), vy: -rnd(40, 90), life: 0.35, max: 0.35, size: 0.7 }); continue; } }
        else if (p.kind === 'splash') { p.vy += 500 * dt; p.x += p.vx * dt; p.y += p.vy * dt; }
        else { p.x += p.vx * dt; p.y += p.vy * dt; p.vx *= 0.96; p.vy *= 0.96; }
        if (p.life <= 0) fxs.splice(i, 1);
      }
    }
    function drawFx() {
      return fxs.map(p => {
        const o = n(clamp(p.life / p.max, 0, 1)), r = 3.2 * p.size, x = p.x, y = p.y;
        if (p.kind === 'spark') return `<path class="fl" opacity="${o}" d="M${n(x)} ${n(y - r)} L${n(x + r * 0.28)} ${n(y - r * 0.28)} L${n(x + r)} ${n(y)} L${n(x + r * 0.28)} ${n(y + r * 0.28)} L${n(x)} ${n(y + r)} L${n(x - r * 0.28)} ${n(y + r * 0.28)} L${n(x - r)} ${n(y)} L${n(x - r * 0.28)} ${n(y - r * 0.28)} Z"/>`;
        if (p.kind === 'rain') return `<path class="ln thin" opacity="${o}" d="M${n(x)} ${n(y - 4)} v4"/>`;
        if (p.kind === 'bolt') return `<path class="ln" opacity="${o}" d="M${n(x)} ${n(y)} l-3.5 8 h5 l-3.5 9"/>`;
        const d = 1.1 * p.size; // (a dot as a path too: the same element, reused from one image to the next)
        return `<path class="fl" opacity="${o}" d="M${n(x - d)} ${n(y)} a${n(d)} ${n(d)} 0 1 0 ${n(2 * d)} 0 a${n(d)} ${n(d)} 0 1 0 ${n(-2 * d)} 0"/>`;
      }).join('');
    }
    let asleep = false, tick = 0;
    function choose() {
      me.sleepy += 1; asleep = false;
      if (me.sleepy > 9 && Math.random() < 0.5) { me.sleepy = 0; asleep = true; return C.B.sleep(); }
      const opts = C.life.filter(([k]) => k !== last);
      let r = Math.random() * opts.reduce((a, [, w]) => a + w, 0);
      for (const [k, w] of opts) if ((r -= w) < 0) { last = k; return C.B[k](); }
      return C.B[C.life[0][0]]();
    }
    function interrupt(gen) { C.calm(); current = gen; me.sleepy = 0; asleep = false; }
    function render() { const r = C.draw(g.T); patch(gs.shadow, r.shadow); patch(gs.back, r.back); patch(gs.rig, r.rig); patch(gs.front, r.front); patch(gs.fx, drawFx()); }
    function where() { try { const b = gs.rig.getBBox(); if (b.width > 0) return [b.x + b.width / 2, b.y + b.height / 2]; } catch (e) { /* not drawn yet */ } return [me.x, me.y]; }
    let acc = 0, lastT = performance.now();
    function frame(now) {
      requestAnimationFrame(frame);
      if (document.hidden) { lastT = now; return; }
      acc += Math.min(0.1, (now - lastT) / 1000); lastT = now;
      if (acc < STEP * .9) return;
      const dt = STEP; acc = 0; g.T += dt;
      measure(); g.PR = perches();
      if (still) { render(); return; }
      try {
        if (!me.held) { if (!current) current = choose(); try { if (current.next(dt).done) current = null; } catch (e) { current = null; } }
        me.blinkAt -= dt; if (me.blinkAt <= 0) { me.blinking = 0.18; me.blinkAt = rnd(2, 6); }
        if (me.blinking > 0) { me.blinking -= dt; me.blinkOpen = Math.abs(Math.max(0, me.blinking) - 0.09) / 0.09; } else me.blinkOpen = 1;
        if (me.face) me.fv.t = me.face;
        me.fv.step(dt); me.blush.step(dt);
        C.step(dt, g.T); stepFx(dt); if (!asleep || ++tick % 2 === 0) render();   // asleep: one image in two (its physics keeps 30 steps a second)
      } catch (e) { /* the home never pays for a companion: this image is skipped */ }
    }
    requestAnimationFrame(frame);
    // Touch, from WuOS: taken (a finger down on it), carried, let go; a touch without moving: petted.
    const host = {
      // where it is, as drawn (Mochi, a jelly of points, keeps his own place: the drawing tells it for all of them)
      get x() { return where()[0]; }, get y() { return where()[1]; },
      poke(x, y) { if (!still && C.hit(x, y)) interrupt(C.petted(x, y)); },
      grab(x, y, sure) { if (!sure && !C.hit(x, y)) return false; grab = { x, y, lx: x, ly: y, lt: performance.now(), vx: 0, vy: 0, moved: false }; return true; },
      drag(x, y) {
        const gr = grab; if (!gr) return;
        const now = performance.now(), dtp = Math.max(0.008, (now - gr.lt) / 1000);
        gr.vx = lerp(gr.vx, (x - gr.lx) / dtp, 0.5); gr.vy = lerp(gr.vy, (y - gr.ly) / dtp, 0.5); gr.lx = x; gr.ly = y; gr.lt = now;
        if (!gr.moved && Math.hypot(x - gr.x, y - gr.y) > 8) { gr.moved = true; interrupt(null); me.held = true; me.vx = me.vy = 0; C.grab(x, y); }
        if (gr.moved) C.drag(x, y, gr.vx, gr.vy);
      },
      drop() { const gr = grab; grab = null; if (!gr || !gr.moved || still) return; me.held = false; current = C.drop(gr.vx, gr.vy); },
      play(k) { if (C.B[k]) interrupt(C.B[k]()); },   // (the preview page's buttons)
      // a new message: off to the row of the app it came to, as in MemoChat when one arrives
      news(x, y) { if (still || me.held) return; const p = g.PR.find(q => x >= q.left - 6 && x <= q.right + 6 && y >= q.y - 6 && y <= q.bottom + 6); if (p && C.message) interrupt(C.message(p.el)); },
      // the battery, felt by Mochi (decided with Alex): plugged in, a happy wobble; low, he yawns and naps sooner
      battery(pct, plugged) {
        if (who !== 'mochi' || still) return;
        const was = power; power = { pct, plugged };
        if (was && plugged && !was.plugged && !me.held) { interrupt(C.B.jiggle ? C.B.jiggle() : C.petted(me.x, me.y)); bit('⚡', me.x, me.y - 40); }
        if (!plugged && pct <= 35 && (!was || was.plugged || was.pct > 35)) { bit('aaah…', me.x, me.y - 40); me.sleepy = 10; }
      },
    };
    window.companionNow = host;
  }

  const who = window.companionWho || new URLSearchParams(location.search).get('c');
  // Born only once WuOS has told where the dock and the apps are (a body born on the wrong ground is thrown off it), 3 s at most.
  function whenHome(t0) { if (LINK.dock || performance.now() - t0 > 3000) start(who); else setTimeout(() => whenHome(t0), 100); }
  if (who) { const go = () => whenHome(performance.now()); if (document.readyState === 'loading') addEventListener('DOMContentLoaded', go); else go(); }
})();
