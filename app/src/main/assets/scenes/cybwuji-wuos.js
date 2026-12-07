/* WuOS — three more Cybwuji, made for WuOS's scenes in MemoChat's way (same engine, same faces, same neon):
 * Quartz (Géode), Cubo (Tesseract), Ruban (Flux). Each is a « make(ctx) » like MemoChat's companion/*.ts,
 * run by cybwuji-host.js; added to window.CybwujiMakes next to Nuage, Luna and Mochi. */
(function () {
  'use strict';
  const clamp = (v, a, b) => Math.max(a, Math.min(b, v)), lerp = (a, b, t) => a + (b - a) * t, rnd = (a, b) => a + Math.random() * (b - a);
  const pick = l => l[Math.floor(Math.random() * l.length)], n = v => v.toFixed(1), G = 1100;
  class Spring { constructor(v, k = 90, d = 16) { this.v = v; this.t = v; this.vel = 0; this.k = k; this.d = d; } step(dt) { const a = this.k * (this.t - this.v) - this.d * this.vel; this.vel += a * dt; this.v += this.vel * dt; return this.v; } kick(v) { this.vel += v; } }
  const M = window.CybwujiMakes || (window.CybwujiMakes = {});

  /* A little body with weight (Quartz, Cubo): it falls, lands on the dock or on a row of apps, hops. */
  function body(c, foot) {
    const { g, me, landY } = c;
    const B = { ground: true, on: null };
    B.fall = (dt) => {
      const py = me.y; me.vy += G * dt; me.x += me.vx * dt; me.y += me.vy * dt;
      me.x = clamp(me.x, 16, g.W - 16);
      const s = landY(me.x, py + foot, me.y + foot, 0);
      if (s && me.vy >= 0) { me.y = s.y - foot; const hard = me.vy; me.vy = 0; B.ground = true; B.on = s.el; return hard; }
      B.ground = false; return 0;
    };
    // a jump that lands at (x, y-of-surface): the time it takes, from the height to climb
    B.jumpTo = (x, sy, up = 60) => {
      const top = Math.min(me.y, sy - foot) - up, h1 = me.y - top, h2 = sy - foot - top;
      const t1 = Math.sqrt(2 * h1 / G), t2 = Math.sqrt(2 * Math.max(1, h2) / G);
      me.vy = -Math.sqrt(2 * G * h1); me.vx = (x - me.x) / (t1 + t2); B.ground = false;
    };
    return B;
  }

  /* ── Quartz, le timide qui brille : a little amethyst crystal on two short legs. He hops, hides in a
        row of apps and peeks out, grows little crystals as gifts, and shines when found. ── */
  M.quartz = (c) => {
    const { g, me, hold, follow, face, wait, until, bit, fx, faceSVG, shadow, perchOf } = c;
    const FOOT = 19, S = { sq: new Spring(0, 160, 10), glint: new Spring(0, 30, 8), dim: new Spring(1, 20, 7), sink: new Spring(0, 40, 10) };
    const B = body(c, FOOT), Q = { tx: 200, walking: false, hopT: 0, glintX: -1, swing: 0, gifts: [], sinkY: 0, mode: 'free' };
    me.x = 200; me.y = 300; me.look = { x: 200, y: 300 };
    function* walkTo(x, lim = 8) {
      Q.tx = clamp(x, 20, g.W - 20); Q.walking = true;
      yield* until(() => Math.abs(me.x - Q.tx) < 6 && B.ground, lim); Q.walking = false; me.vx = 0;
    }
    function* jumpOnto(p) { if (!p) return; const x = clamp(rnd(p.left + 16, p.right - 16), 20, g.W - 20); B.jumpTo(x, p.y, 50); S.sq.kick(-80); yield* until(() => B.ground && me.vy === 0, 3); S.sq.kick(120); }
    function* shine(times = 2) {
      face('happy', 'smile');
      for (let i = 0; i < times; i++) { Q.glintX = -1; S.glint.t = 1; for (let t = 0; t < 0.7; t += yield) Q.glintX = -1 + t / 0.7 * 2; S.glint.t = 0; for (let k = 0; k < 4; k++) fx('spark', me.x + rnd(-14, 14), me.y - rnd(4, 22), rnd(-30, 30), -rnd(20, 60), 0.7, 0.8); yield* wait(0.25); }
    }
    const rows = () => g.PR.filter(p => p.y > 70 && p.right - p.left > 40);
    const BH = {
      *wander() { face('open', 'smile'); yield* walkTo(me.x + rnd(-140, 140)); me.look.x = me.x + rnd(-90, 90); me.look.y = me.y - rnd(0, 60); yield* wait(rnd(0.8, 1.8)); },
      *climb() { const ps = rows(); if (!ps.length) return yield* BH.wander(); face('wide', 'o'); yield* jumpOnto(pick(ps)); face('happy', 'smile'); yield* wait(1); },
      *hide() { // timid: he slips behind a row of apps, peeks out, « coucou »
        const ps = rows(); if (!ps.length) return yield* BH.wander();
        const p = pick(ps); yield* jumpOnto(p); const el = p.el; face('wide', 'o'); Q.mode = 'hide'; S.sink.t = 1; yield* wait(1.4);
        for (let k = 0; k < 2; k++) { S.sink.t = 0.45; me.look.x = me.x + (k ? 90 : -90); me.look.y = me.y; yield* wait(0.9); S.sink.t = 1; yield* wait(0.7); }
        S.sink.t = 0; face('happy', 'laugh'); yield* wait(0.4); bit('coucou', me.x, me.y - 34); Q.mode = 'free'; if (!perchOf(el)) B.ground = false; yield* wait(1); face('open', 'smile');
      },
      *gift() { // a little crystal grows by him: his gift
        face('closed', 'smile'); S.sq.t = 0.5; yield* wait(0.5);
        Q.gifts.push({ x: me.x + me.face * 22, y: me.y + FOOT, el: B.on, s: new Spring(0, 40, 9), t: 0, life: 7 }); Q.gifts[Q.gifts.length - 1].s.t = 1;
        S.sq.t = 0; face('happy', 'laugh'); bit('✦', me.x + me.face * 22, me.y - 20); yield* wait(1.4); face('open', 'smile');
      },
      *shine() { yield* shine(3); face('open', 'smile'); },
      *sleep() {
        face('closed', 'flat'); S.dim.t = 0.6; S.sq.t = 0.35;
        for (let tt = 0; tt < 16; tt += yield) if (Math.random() < 0.012) bit('z', me.x + 14, me.y - 28);
        S.dim.t = 1; S.sq.t = 0; face('open', 'smile'); yield* shine(1);
      },
    };
    return {
      life: [['wander', 4], ['climb', 2], ['hide', 1.8], ['gift', 1.4], ['shine', 1.2]], B: BH,
      calm() { Q.walking = false; Q.mode = 'free'; S.sink.t = 0; S.glint.t = 0; S.dim.t = 1; S.sq.t = 0; me.blush.t = 0; },
      step(dt, t) {
        for (const s of Object.values(S)) s.step(dt);
        if (me.held) { follow(dt, 110, 17); Q.swing = lerp(Q.swing, clamp(-me.vx / 300, -1, 1), 0.2); B.ground = false; }
        else if (Q.mode === 'hide') { me.vx = me.vy = 0; }
        else {
          if (Q.walking && B.ground) { // little hops
            const d = Q.tx - me.x; me.face = Math.sign(d) || me.face; Q.hopT -= dt;
            if (Q.hopT <= 0) { Q.hopT = 0.3; me.vy = -170; me.vx = clamp(d * 2, -70, 70); B.ground = false; S.sq.kick(-40); }
          } else if (B.ground) me.vx *= Math.exp(-dt * 12);
          const hard = B.fall(dt); if (hard > 380) { S.sq.kick(150); for (let i = 0; i < 4; i++) fx('spark', me.x + rnd(-10, 10), me.y + FOOT, rnd(-60, 60), -rnd(30, 90), 0.5, 0.7); bit('tink', me.x, me.y - 30); } else if (hard > 60) S.sq.kick(60);
          if (B.on && !perchOf(B.on)) { B.on = null; B.ground = false; } // his row scrolled away: he falls
          Q.swing = lerp(Q.swing, 0, 0.1);
        }
        for (const gft of Q.gifts) { gft.s.step(dt); gft.t += dt; if (gft.t > gft.life) gft.s.t = 0; const p = gft.el && perchOf(gft.el); if (gft.el && p) gft.y = p.y; }
        Q.gifts = Q.gifts.filter(gft => gft.t < gft.life + 1.5 && !(gft.el && !perchOf(gft.el)));
      },
      draw(t) {
        const sq = S.sq.v * 0.012, sx = 1 + sq, sy = 1 - sq, x = me.x, sinkPx = S.sink.v * 34, y = me.y + sinkPx;
        const P = [[0, -17], [10, -8], [10, 7], [0, 13], [-10, 7], [-10, -8]].map(([a, b]) => [x + a * sx, y + b * sy + (sy < 1 ? (1 - sy) * 12 : 0)]);
        const path = 'M' + P.map(p => n(p[0]) + ' ' + n(p[1])).join(' L') + ' Z';
        const mid = [x, y - 3 * sy], facets = `<path class="ln thin" d="M${n(P[0][0])} ${n(P[0][1])} L${n(mid[0])} ${n(mid[1])} L${n(P[3][0])} ${n(P[3][1])} M${n(P[1][0])} ${n(P[1][1])} L${n(mid[0])} ${n(mid[1])} L${n(P[5][0])} ${n(P[5][1])}"/>`;
        const gl = S.glint.v > 0.05 ? `<path class="ln" stroke-width="1.6" opacity="${n(S.glint.v)}" d="M${n(x + Q.glintX * 9 - 3)} ${n(y - 10)} l6 14"/>` : '';
        const legs = [-1, 1].map(s => { const fx0 = x + s * 5, fy0 = y + 12 * sy, dl = me.held ? Math.sin(t * 9 + s) * 2 + Q.swing * 3 : 0; return `<path class="ln" stroke-width="2" d="M${n(fx0)} ${n(fy0)} L${n(fx0 + s * 1.5 + dl)} ${n(y + FOOT - 1)} l${n(s * 3)} 0"/>`; }).join('');
        const gifts = Q.gifts.map(gft => { const s = gft.s.v; if (s < 0.03) return ''; const one = (dx, h, w, r) => `<path class="tln tgl" transform="rotate(${r} ${n(gft.x + dx)} ${n(gft.y)})" d="M${n(gft.x + dx - w)} ${n(gft.y)} L${n(gft.x + dx - w)} ${n(gft.y - h * s * 0.7)} L${n(gft.x + dx)} ${n(gft.y - h * s)} L${n(gft.x + dx + w)} ${n(gft.y - h * s * 0.7)} L${n(gft.x + dx + w)} ${n(gft.y)} Z"/>`; return one(0, 14, 3.4, 0) + one(-6, 9, 2.6, -16) + one(6, 10, 2.6, 14); }).join('');
        const rig = `<g opacity="${n(S.dim.v)}">${me.held || Q.mode !== 'hide' ? legs : ''}<path class="ln gl" d="${path}"/>${facets}${gl}${faceSVG(x + me.fv.v * 1.5, y + 1 * sy, { s: 0.95, gap: 4.4 })}</g>`;
        return { shadow: Q.mode === 'hide' ? '' : shadow(x, me.y + FOOT, 12), back: gifts, rig, front: '' };
      },
      hit: (x, y) => Math.abs(x - me.x) < 16 && y > me.y - 22 && y < me.y + FOOT + 4,
      *message() { yield* BH.shine(); }, *typing() { yield* BH.wander(); },
      *petted() { me.blush.t = 1; S.sq.kick(90); bit('✦', me.x, me.y - 32); yield* shine(2); me.blush.t = 0; face('open', 'smile'); },
      grab() { Q.mode = 'free'; S.sink.t = 0; face('wide', 'o'); B.ground = false; },
      drag(x, y) { hold.x = x; hold.y = y + 6; },
      *drop() { me.vx = clamp(me.vx, -260, 260); me.vy = clamp(me.vy, -300, 200); face('wide', 'o'); yield* until(() => B.ground, 4); face('happy', 'smile'); yield* wait(0.8); face('open', 'smile'); },
      toyHue: 300,
    };
  };

  /* ── Cubo, le curieux carré : a little cube that rolls over its edges, a smaller cube turning inside it
        (his tesseract). Happy, he unfolds like a box and folds back; he stacks on rows; he spins in 4D. ── */
  M.cubo = (c) => {
    const { g, me, hold, follow, face, wait, until, bit, fx, faceSVG, shadow, perchOf } = c;
    const A = 15, FOOT = A, S = { sq: new Spring(0, 160, 11), unfold: new Spring(0, 40, 8), spin: new Spring(0.6, 20, 6), dim: new Spring(1, 20, 7) };
    const B = body(c, FOOT), K = { rolling: 0, dir: 1, ang: 0, pivot: 0, inner: 0, tx: 200 };
    me.x = 200; me.y = 300; me.look = { x: 200, y: 300 };
    function* rollTo(x, lim = 10) { // edge over edge: each roll a quarter turn round its bottom corner
      K.tx = clamp(x, 22, g.W - 22);
      for (let tt = 0; tt < lim && Math.abs(K.tx - me.x) > A; ) {
        if (!B.ground) { tt += yield; continue; }
        K.dir = Math.sign(K.tx - me.x); me.face = K.dir; K.rolling = 1; K.ang = 0; K.pivot = me.x + K.dir * A;
        for (let r = 0; r < 0.32; r += yield) { K.ang = (r / 0.32) * Math.PI / 2; tt += 0; }
        K.ang = 0; K.rolling = 0; me.x = K.pivot + K.dir * A; S.sq.kick(50); tt += yield;
      }
    }
    const rows = () => g.PR.filter(p => p.y > 70 && p.right - p.left > 40);
    const BH = {
      *roll() { face('open', 'smile'); yield* rollTo(me.x + pick([-1, 1]) * rnd(60, 160)); me.look.x = me.x + rnd(-80, 80); me.look.y = me.y - rnd(0, 50); yield* wait(rnd(0.6, 1.5)); },
      *hop() { const ps = rows(); if (!ps.length) return yield* BH.roll(); face('wide', 'o'); const p = pick(ps); B.jumpTo(clamp(rnd(p.left + 18, p.right - 18), 22, g.W - 22), p.y, 46); S.spin.kick(6); yield* until(() => B.ground, 3); S.sq.kick(110); face('happy', 'smile'); yield* wait(0.9); },
      *unfold() { // like a box: his sides open into a cross, then fold back
        face('happy', 'laugh'); S.unfold.t = 1; bit('ta-da', me.x, me.y - 40); for (let k = 0; k < 6; k++) fx('spark', me.x + rnd(-24, 24), me.y + rnd(-24, 10), rnd(-40, 40), -rnd(20, 70), 0.7, 0.8);
        yield* wait(1.6); S.unfold.t = 0; yield* wait(0.6); face('open', 'smile');
      },
      *spin() { face('wide', 'o'); S.spin.t = 7; yield* wait(1.8); S.spin.t = 0.6; face('happy', 'smile'); bit('whoa', me.x, me.y - 36); yield* wait(1); face('open', 'smile'); },
      *peek() { // he hides under a row's edge, then rolls out: « coucou »
        const ps = rows(); if (!ps.length) return yield* BH.roll(); const p = pick(ps);
        face('wide', 'o'); yield* rollTo(clamp(p.left + 20, 22, g.W - 22), 6); S.dim.t = 0.7; yield* wait(1);
        S.dim.t = 1; face('happy', 'laugh'); bit('coucou', me.x, me.y - 36); yield* wait(1.2); face('open', 'smile');
      },
      *sleep() {
        face('closed', 'flat'); S.dim.t = 0.6; S.spin.t = 0.15; S.sq.t = 0.25;
        for (let tt = 0; tt < 16; tt += yield) if (Math.random() < 0.012) bit('z', me.x + 14, me.y - 30);
        S.dim.t = 1; S.spin.t = 0.6; S.sq.t = 0; face('open', 'smile');
      },
    };
    return {
      life: [['roll', 4], ['hop', 2], ['unfold', 1.4], ['spin', 1.2], ['peek', 1.4]], B: BH,
      calm() { K.rolling = 0; K.ang = 0; S.unfold.t = 0; S.spin.t = 0.6; S.dim.t = 1; S.sq.t = 0; me.blush.t = 0; },
      step(dt) {
        for (const s of Object.values(S)) s.step(dt);
        K.inner += dt * S.spin.v;
        if (me.held) { follow(dt, 110, 17); B.ground = false; K.ang = lerp(K.ang, clamp(-me.vx / 600, -0.5, 0.5), 0.2); }
        else if (!K.rolling) {
          if (B.ground) me.vx *= Math.exp(-dt * 10);
          const hard = B.fall(dt); if (hard > 380) { S.sq.kick(150); bit('bonk', me.x, me.y - 34); } else if (hard > 60) S.sq.kick(70);
          if (B.on && !perchOf(B.on)) { B.on = null; B.ground = false; }
          if (!me.held) K.ang = lerp(K.ang, 0, 0.2);
        }
      },
      draw(t) {
        const sq = S.sq.v * 0.012, u = S.unfold.v, a = A;
        // where his body is: rolling, round the bottom corner; else on his base
        let cx = me.x, cy = me.y, rot = K.ang * (K.rolling ? K.dir : 1);
        if (K.rolling) { const ox = me.x - K.pivot, oy = -a, ca = Math.cos(rot), sa = Math.sin(rot); cx = K.pivot + ox * ca - oy * sa; cy = me.y + a + ox * sa + oy * ca; }   // round the bottom corner
        const sxy = (px, py) => { const ca = Math.cos(rot), sa = Math.sin(rot), X = px * (1 + sq), Y = py * (1 - sq) + sq * a; return [cx + X * ca - Y * sa, cy + X * sa + Y * ca]; };
        const quad = (pts, cls) => `<path class="${cls}" d="M${pts.map(p => sxy(p[0], p[1])).map(p => n(p[0]) + ' ' + n(p[1])).join(' L')} Z"/>`;
        // his sides, unfolding outwards like a box's flaps
        const fl = u > 0.02 ? [[0, -1], [1, 0], [0, 1], [-1, 0]].map(([dx, dy], i) => {
          const L = a * 2 * u, w = a; if (i === 2) return '';
          const pts = dx ? [[dx * a, -w], [dx * (a + L), -w * (1 - u * 0.1)], [dx * (a + L), w * (1 - u * 0.1)], [dx * a, w]] : [[-w, dy * a], [-w, dy * (a + L)], [w, dy * (a + L)], [w, dy * a]];
          return quad(pts, 'ln gl');
        }).join('') : '';
        const outer = quad([[-a, -a], [a, -a], [a, a], [-a, a]], 'bd') + quad([[-a, -a], [a, -a], [a, a], [-a, a]], 'ln gl');
        // the little cube inside, turning in its own way (a tesseract's shadow)
        const ir = a * 0.42, ang = K.inner, inner = [];
        for (const [px, py] of [[-1, -1], [1, -1], [1, 1], [-1, 1]]) { const x = px * Math.cos(ang) - py * Math.sin(ang), y = px * Math.sin(ang) * 0.6 + py * Math.cos(ang) * 0.6; inner.push([x * ir, y * ir - 7]); }   // high in him: his face stays clear
        const ip = inner.map(p => sxy(p[0], p[1])), corners = [[-a, -a], [a, -a], [a, a], [-a, a]].map(p => sxy(p[0], p[1]));
        const tess = `<path class="ln thin" d="M${ip.map(p => n(p[0]) + ' ' + n(p[1])).join(' L')} Z ${ip.map((p, i) => `M${n(p[0])} ${n(p[1])} L${n(corners[i][0])} ${n(corners[i][1])}`).join(' ')}" opacity=".28"/>`;
        const fc = sxy(me.fv.v * 2, 2);
        const rig = `<g opacity="${n(S.dim.v)}">${fl}${outer}${tess}${faceSVG(fc[0], fc[1], { s: 1.05, gap: 5, rot: rot * 57.3 })}</g>`;
        return { shadow: shadow(cx, me.y + FOOT, 15), back: '', rig, front: '' };
      },
      hit: (x, y) => Math.abs(x - me.x) < A + 4 && Math.abs(y - me.y) < A + 4,
      *message() { yield* BH.unfold(); }, *typing() { yield* BH.roll(); },
      *petted() { me.blush.t = 1; S.sq.kick(100); yield* BH.unfold(); me.blush.t = 0; },
      grab() { K.rolling = 0; face('wide', 'o'); B.ground = false; },
      drag(x, y) { hold.x = x; hold.y = y; },
      *drop() { me.vx = clamp(me.vx, -260, 260); me.vy = clamp(me.vy, -300, 200); yield* until(() => B.ground, 4); face('happy', 'smile'); S.spin.kick(5); yield* wait(0.8); face('open', 'smile'); },
      toyHue: 60,
    };
  };

  /* ── Ruban, le danseur : a ribbon of light that swims in loops (Flux's curves), his face at its head,
        his body following like a real ribbon. He ties a bow round a row of apps, dances in eights, coils up to sleep. ── */
  M.ruban = (c) => {
    const { g, me, hold, follow, face, wait, until, bit, fx, faceSVG, shadow, perchOf } = c;
    const NPT = 16, SEG = 5.2, R = { tx: 200, ty: 260, max: 90, path: null, pt: 0, coil: new Spring(0, 30, 8), wave: 1, glow: new Spring(0, 30, 8) };
    me.x = 200; me.y = 260; me.look = { x: 200, y: 300 };
    const tail = Array.from({ length: NPT }, (_, i) => ({ x: me.x - i * SEG, y: me.y }));
    function* swimTo(x, y, max = 90, tol = 10, lim = 8) { R.path = null; R.tx = clamp(x, 24, g.W - 24); R.ty = clamp(y, 40, g.GROUND - 24); R.max = max; yield* until(() => Math.hypot(me.x - R.tx, me.y - R.ty) < tol, lim); }
    function* follow8(cx, cy, w, h, secs, speed = 1.6) { R.path = (t) => [cx + Math.sin(t) * w, cy + Math.sin(t * 2) * h]; for (R.pt = 0; R.pt < secs * speed; R.pt += (yield) * speed); R.path = null; }
    const rows = () => g.PR.filter(p => p.y > 70 && p.right - p.left > 40);
    const BH = {
      *swim() { face('open', 'smile'); yield* swimTo(rnd(40, g.W - 40), rnd(70, g.GROUND - 90)); me.look.x = me.x + rnd(-80, 80); me.look.y = me.y + rnd(-50, 50); yield* wait(rnd(0.5, 1.2)); },
      *loop() { face('happy', 'smile'); const cx = clamp(me.x, 80, g.W - 80), cy = clamp(me.y, 100, g.GROUND - 100); R.path = (t) => [cx + Math.cos(t) * 46, cy + Math.sin(t) * 34]; for (R.pt = 0; R.pt < Math.PI * 4; R.pt += (yield) * 2.6); R.path = null; bit('♪', me.x, me.y - 24); face('open', 'smile'); },
      *dance() { face('happy', 'laugh'); R.glow.t = 1; yield* follow8(clamp(me.x, 90, g.W - 90), clamp(me.y, 100, g.GROUND - 100), 60, 30, 4.5); R.glow.t = 0; for (let k = 0; k < 6; k++) fx('spark', me.x + rnd(-20, 20), me.y + rnd(-14, 14), rnd(-40, 40), -rnd(20, 60), 0.7, 0.8); face('open', 'smile'); },
      *wrap() { // round a row of apps: a loop that passes behind it and over it, a bow, and he slips off
        const ps = rows(); if (!ps.length) return yield* BH.loop(); const p = pick(ps), el = p.el;
        face('wide', 'o'); const x0 = clamp(rnd(p.left + 30, p.right - 30), 40, g.W - 40); yield* swimTo(x0 - 50, p.y - 20, 110, 10, 6);
        R.path = (t) => { const q = perchOf(el) || p; return [x0 + Math.cos(t + Math.PI) * 50, (q.y + q.bottom) / 2 + Math.sin(t + Math.PI) * ((q.bottom - q.y) / 2 + 14)]; };
        for (R.pt = 0; R.pt < Math.PI * 2.2; R.pt += (yield) * 2.4); R.path = null;
        face('happy', 'laugh'); bit('un nœud !', me.x, me.y - 26); yield* wait(1); face('open', 'smile');
      },
      *sleep() {
        face('closed', 'flat'); yield* swimTo(clamp(me.x, 50, g.W - 50), g.GROUND - 26, 50); R.coil.t = 1;
        for (let tt = 0; tt < 16; tt += yield) if (Math.random() < 0.012) bit('z', me.x + 14, me.y - 22);
        R.coil.t = 0; face('open', 'smile'); yield* swimTo(me.x, me.y - 60, 60);
      },
    };
    return {
      life: [['swim', 4], ['loop', 2], ['dance', 1.6], ['wrap', 1.6]], B: BH,
      calm() { R.path = null; R.coil.t = 0; R.glow.t = 0; R.max = 90; me.blush.t = 0; },
      step(dt, t) {
        R.coil.step(dt); R.glow.step(dt);
        if (me.held) follow(dt, 110, 17);
        else if (R.coil.v > 0.5) { me.vx *= 0.8; me.vy *= 0.8; }
        else {
          let tx = R.tx, ty = R.ty;
          if (R.path) [tx, ty] = R.path(R.pt);
          const ax = (tx - me.x) * 6 - me.vx * 3.2, ay = (ty - me.y) * 6 - me.vy * 3.2 + Math.sin(t * 2.3) * 30;
          me.vx += ax * dt; me.vy += ay * dt; const sp = Math.hypot(me.vx, me.vy), mx = R.path ? 260 : R.max; if (sp > mx) { me.vx *= mx / sp; me.vy *= mx / sp; }
          me.x += me.vx * dt; me.y += me.vy * dt;
        }
        me.x = clamp(me.x, 10, g.W - 10); me.y = clamp(me.y, 20, g.GROUND - 8);
        if (Math.abs(me.vx) > 8) me.face = Math.sign(me.vx);
        // the ribbon: each point follows the one before at its length; asleep, it coils round the head
        tail[0].x = me.x; tail[0].y = me.y;
        const coil = R.coil.v;
        for (let i = 1; i < NPT; i++) {
          const a = tail[i - 1], b = tail[i]; let dx = b.x - a.x, dy = b.y - a.y + 9 * dt * (1 - coil); const d = Math.hypot(dx, dy) || 1;
          b.x = a.x + dx / d * SEG; b.y = a.y + dy / d * SEG;
          if (coil > 0.02) { const ang = i * 0.62, rr = 3 + i * 1.15; b.x = lerp(b.x, me.x + Math.cos(ang) * rr - 4, coil * 0.25); b.y = lerp(b.y, me.y + 4 + Math.sin(ang) * rr * 0.55, coil * 0.25); }
        }
      },
      draw(t) {
        // a flat ribbon: its two edges, wider in the middle, a little twist travelling down it
        const L = [], Rr = [];
        for (let i = 0; i < NPT; i++) {
          const p = tail[i], q = tail[Math.min(NPT - 1, i + 1)], o = tail[Math.max(0, i - 1)], dx = q.x - o.x, dy = q.y - o.y, d = Math.hypot(dx, dy) || 1;
          const w = (i === 0 ? 6.5 : 5.5 * Math.sin(Math.PI * (1 - i / NPT) * 0.9 + 0.2)) * (0.55 + 0.45 * Math.cos(t * 3 - i * 0.55));
          L.push([p.x - dy / d * w, p.y + dx / d * w]); Rr.push([p.x + dy / d * w, p.y - dx / d * w]);
        }
        const pts = L.concat(Rr.reverse()), d = 'M' + pts.map(p => n(p[0]) + ' ' + n(p[1])).join(' L') + ' Z';
        const mid = 'M' + tail.map(p => n(p.x) + ' ' + n(p.y)).join(' L');
        const glow = R.glow.v > 0.05 ? `<path class="tln" opacity="${n(R.glow.v * 0.8)}" d="${mid}"/>` : '';
        const rig = `${glow}<path class="ln gl" d="${d}"/><path class="ln thin" d="${mid}" opacity=".45"/><circle class="ln gl" cx="${n(me.x)}" cy="${n(me.y)}" r="9"/>${faceSVG(me.x + me.fv.v * 1.5, me.y - 1, { s: 0.9, gap: 3.8 })}`;
        return { shadow: shadow(me.x, me.y + 10, 12), back: '', rig, front: '' };
      },
      hit: (x, y) => tail.some((p, i) => i % 2 === 0 && Math.hypot(x - p.x, y - p.y) < (i ? 10 : 14)),
      *message() { yield* BH.dance(); }, *typing() { yield* BH.loop(); },
      *petted() { me.blush.t = 1; face('happy', 'laugh'); R.glow.t = 1; bit('♡', me.x, me.y - 26); for (let k = 0; k < 3; k++) { me.vy -= 120; yield* wait(0.25); } yield* wait(0.8); R.glow.t = 0; me.blush.t = 0; face('open', 'smile'); },
      grab() { R.path = null; R.coil.t = 0; face('wide', 'o'); },
      drag(x, y) { hold.x = x; hold.y = y; },
      *drop() { R.tx = me.x + me.vx * 0.3; R.ty = me.y + me.vy * 0.3; face('happy', 'smile'); yield* wait(1); face('open', 'smile'); },
      toyHue: 190,
    };
  };
})();
