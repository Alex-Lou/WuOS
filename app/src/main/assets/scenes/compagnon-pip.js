/* Pip, l'étoile filante compagnon du Tourbillon : son petit esprit et son corps (en pixels d'écran).
 * Il est fait des mêmes points de lumière que la galaxie (les sprites de la scène) ; il ne touche
 * à aucune de ses particules : il vole devant elles, surfe sur leurs bras, fait la roue sur le dock. */
(function () {
  'use strict';
  const TAU = Math.PI * 2, rnd = Math.random, clamp = (v, a, b) => Math.max(a, Math.min(b, v)), lerp = (a, b, t) => a + (b - a) * t;
  // What WuOS tells him (the scene has no touch): the home's apps [key, left, top, width, height] and the dock's top, CSS px.
  // One link for every companion's file (all are loaded; only the scene's own companion lives).
  const LINK = window.companionLink || (window.companionLink = { apps: [], dock: 0 });
  window.companionHome = (apps, dock) => { LINK.apps = apps.map(a => ({ k: a[0], left: a[1], top: a[2], width: a[3], height: a[4] })); LINK.dock = dock; };
  window.companionTap = (x, y) => { for (const C of [window.PipNow, window.MeduseCompagnonNow]) if (C) C.poke(x, y); };
  // Drag and drop: a finger down on him takes him (true), he follows it as he is, and stays where he's let go.
  window.companionGrab = (x, y, sure) => { const P = window.PipNow; return !!(P && P.grab(x, y, sure)); };
  // Where he is, for WuOS to know whether a finger lands on him (it asks a few times a second).
  window.companionWhere = () => { const P = window.PipNow; return P ? [Math.round(P.x), Math.round(P.y)] : null; };
  window.companionDrag = (x, y) => { const P = window.PipNow; if (P) P.drag(x, y); };
  window.companionDrop = () => { const P = window.PipNow; if (P) P.drop(); };

  // His shape: a rounded five-pointed star, 60 points on its edge and 26 inside, fixed once.
  const EDGE = [], INNER = [];
  for (let i = 0; i < 60; i++) { const a = i / 60 * TAU; EDGE.push([a, .5 + .5 * Math.pow(.5 + .5 * Math.cos(5 * a), 1.6)]); }
  for (let i = 0; i < 26; i++) INNER.push([rnd() * TAU, Math.sqrt(rnd()) * .55, rnd()]);
  const starR = a => .5 + .5 * Math.pow(.5 + .5 * Math.cos(5 * a), 1.6);

  window.PipCompagnon = {
    create() {
      const W = () => innerWidth, H = () => innerHeight, RAD = 18;
      const P = {
        x: W() * .5, y: H() * .4, vx: 0, vy: 0, ang: 0, spin: 0, pop: 0,
        mode: 'fly', mt: 0, step: 0, tx: 0, ty: 0, auto: true, app: null, side: 1, said: 0,
        open: 1, bl: 1, happy: 0, mouth: 0, look: 0, blinkT: 2, blinkAt: 0, glow: 1,
        trail: [], sparks: [], sr: 0, sth: 0,
        set(m) { this.mode = m; this.mt = 0; this.step = 0; this.app = null; this.said = 0; window.dispatchEvent(new CustomEvent('pip', { detail: m })); },
        say(t) { window.dispatchEvent(new CustomEvent('pip-say', { detail: { t, x: this.x, y: this.y - 34 } })); },
        apps() { return LINK.apps; },
        rect(a) { return LINK.apps.find(b => b.k === a.k) || a; },
        top() { return 70; },
        floor() { return (LINK.dock || H() - 90) - 6; },
        pick(a) { return a[Math.floor(rnd() * a.length)]; },
        next() { this.set(this.auto ? this.pick(['fly', 'fly', 'surf', 'wheel', 'visit', 'peek', 'wish', 'rest']) : this.mode); },
        spark(n, sp, x = this.x, y = this.y, big = 1) {
          for (let i = 0; i < n && this.sparks.length < 160; i++) {
            const a = rnd() * TAU, v = sp * (.4 + rnd() * .6);
            this.sparks.push({ x, y, vx: Math.cos(a) * v, vy: Math.sin(a) * v - sp * .3, life: 1, max: (.6 + rnd() * .7) * (big > 1 ? 1.6 : 1), s: (2 + rnd() * 3) * big, tone: (rnd() * 5) | 0, big: big > 1 });
          }
        },
        on(x, y) { return Math.hypot(x - this.x, y - this.y) < 40; },
        grab(x, y, sure) { if (!sure && !this.on(x, y)) return false; this.set('held'); this.hx = x - this.x; this.hy = y - this.y; this.fx = x; this.fy = y; this.vx = this.vy = 0; this.spin = 0; return true; },
        drag(x, y) { if (this.mode === 'held') { this.fx = x; this.fy = y; } },
        drop() { if (this.mode !== 'held') return; this.set('dropped'); this.vx = this.vy = 0; this.spark(12, 90); },
        poke(x, y) {
          if (Math.hypot(x - this.x, y - this.y) > 46) return false;
          this.set('joy'); this.vy = -260; this.vx = (this.x - x) * 3; this.spin = 16; this.spark(26, 220); return true;
        },
        steer(tx, ty, speed, k = 2.4, dt) {
          const dx = tx - this.x, dy = ty - this.y, d = Math.hypot(dx, dy) + 1e-3, want = Math.min(speed, d * 2.2);
          const t = 1 - Math.exp(-dt * k);
          this.vx = lerp(this.vx, dx / d * want, t); this.vy = lerp(this.vy, dy / d * want, t);
          return d;
        },
        // On the galaxy's arms, as its particles go (scene: centre cx, cy, size R).
        onArm(r, th, g) { const base = g.R * .05, phi = th + 2.4 * Math.log(r / base); return [g.cx + Math.cos(phi) * r, g.cy + Math.sin(phi) * r * .86]; },

        update(dt, g) {
          this.mt += dt;
          const d = new Date(), h = d.getHours();
          if (this.auto && this.mode !== 'held' && h >= 18 && h <= 22 && d.getMinutes() === 0 && this.fired !== h && this.mode !== 'fire') { this.fired = h; this.set('fire'); }
          let lean = clamp(this.vx / 500, -.35, .35), open = 1, happy = 0, mouth = 0, upright = true, glow = 1;
          const top = this.top(), floor = this.floor();
          switch (this.mode) {
            case 'fly': {   // curvy flight, a wobble across its way
              if (this.step === 0) { this.tx = 40 + rnd() * (W() - 80); this.ty = top + 30 + rnd() * Math.max(40, floor - top - 110); this.step = 1; }
              const d = this.steer(this.tx, this.ty, 170, 2.2, dt);
              const w = Math.sin(this.mt * 3.1) * 60 * dt; this.vx += -this.vy / (Math.hypot(this.vx, this.vy) + 1) * w * 2; this.vy += this.vx / (Math.hypot(this.vx, this.vy) + 1) * w * 2;
              if (d < 26 || this.mt > 6) this.next();
              break; }
            case 'surf': {  // rides an arm of the spiral, in towards the core, then flung out: « wiii ! »
              if (this.step === 0) { this.sr = g.R * .9; this.sth = rnd() * TAU; this.step = 1; }
              if (this.step === 1) { const [ax, ay] = this.onArm(this.sr, this.sth, g); if (this.steer(ax, ay, 260, 3, dt) < 18) { this.step = 2; this.mt = 0; } break; }
              if (this.step === 2) {
                this.sth += dt * 1.25 * Math.pow(g.R / (this.sr + g.R * .08), .55); this.sr -= this.sr * .32 * dt;
                const [ax, ay] = this.onArm(this.sr, this.sth, g);
                this.vx = (ax - this.x) / Math.max(dt, 1e-3); this.vy = (ay - this.y) / Math.max(dt, 1e-3); this.x = ax; this.y = ay;
                happy = 1; mouth = .5; upright = false; this.spin = 3; glow = 1.3;
                if (rnd() < dt * 14) this.spark(1, 60);
                if (this.sr < g.R * .2) { const s = Math.hypot(this.vx, this.vy) + 1; this.vx = this.vx / s * 420; this.vy = this.vy / s * 420 - 120; this.spin = 12; this.spark(18, 200); this.say('wiii !'); this.step = 3; this.mt = 0; }
                return this.finish(dt, lean, open, happy, mouth, upright, glow, true);
              }
              if (this.step === 3) { happy = 1; this.vx *= Math.exp(-dt * 1.2); this.vy *= Math.exp(-dt * 1.2); if (this.mt > 1.2) this.next(); }
              break; }
            case 'wheel': { // a cartwheel along the dock, sparks where he touches, a hop at the end
              const y = floor - RAD;
              if (this.step === 0) { this.side = this.x < W() / 2 ? 1 : -1; this.tx = this.side > 0 ? 50 : W() - 50; if (this.steer(this.tx, y, 220, 2.6, dt) < 14) { this.step = 1; this.mt = 0; } break; }
              if (this.step === 1) {
                this.vx = lerp(this.vx, this.side * 150, 1 - Math.exp(-dt * 3)); this.vy = 0; this.y = lerp(this.y, y, 1 - Math.exp(-dt * 10));
                this.ang += this.vx * dt / RAD; this.spin = 0; upright = false; happy = 1; mouth = .3;
                if (rnd() < dt * 10) this.spark(1, 50, this.x, this.y + RAD * .9);
                if ((this.side > 0 && this.x > W() - 50) || (this.side < 0 && this.x < 50)) { this.vy = -300; this.vx = -this.side * 60; this.spin = -this.side * 10; this.step = 2; this.mt = 0; this.spark(10, 140); }
                this.x += this.vx * dt; return this.finish(dt, lean, open, happy, mouth, upright, glow, true);
              }
              this.vy += 700 * dt; happy = 1; if (this.y > y && this.vy > 0) { this.y = y; this.vy = 0; } if (this.mt > 1) this.next();
              this.x += this.vx * dt; this.y += this.vy * dt; this.vx *= Math.exp(-dt * 2);
              return this.finish(dt, lean, open, happy, mouth, false, glow, true); }
            case 'visit': { // lands on an app's top, bobs, twinkles over it
              if (!this.app) { const a = this.apps(); this.app = a.length ? this.pick(a) : null; if (!this.app) { this.next(); break; } }
              const r = this.rect(this.app), px = r.left + r.width / 2, py = r.top - RAD * .75;
              if (this.step === 0) { if (this.steer(px, py, 200, 2.6, dt) < 10) { this.step = 1; this.mt = 0; this.spark(8, 90); } break; }
              this.x = lerp(this.x, px, 1 - Math.exp(-dt * 8)); this.y = py + Math.sin(this.mt * 3.2) * 2; this.vx = this.vy = 0;
              happy = this.mt > .5 ? 1 : 0; lean = Math.sin(this.mt * 1.6) * .12;
              if (rnd() < dt * 3) this.spark(1, 40, r.left + rnd() * r.width, r.top + rnd() * r.height);
              if (this.mt > 4.5) { this.vy = -200; this.next(); }
              return this.finish(dt, lean, open, happy, mouth, true, glow, true); }
            case 'peek': {  // hides behind an app, then a peek round its side: « coucou ! »
              if (!this.app) { const a = this.apps(); this.app = a.length ? this.pick(a) : null; if (!this.app) { this.next(); break; } this.side = rnd() < .5 ? -1 : 1; }
              const r = this.rect(this.app), cx = r.left + r.width / 2, cy = r.top + r.height / 2;
              if (this.step === 0) { if (this.steer(cx, cy, 190, 2.6, dt) < 8) { this.step = 1; this.mt = 0; } }
              else if (this.step === 1) { this.steer(cx, cy, 20, 4, dt); open = .1; if (this.mt > 1.4) { this.step = 2; this.mt = 0; } }
              else { this.steer(cx + this.side * (r.width * .5 + RAD * .35), cy - 4, 60, 4, dt); this.look = -this.side; happy = this.mt > .5 ? 1 : 0; lean = -this.side * .25;
                if (this.mt > .6 && !this.said) { this.said = 1; this.say('coucou !'); }
                if (this.mt > 3) this.next(); }
              break; }
            case 'wish': {  // a real shooting star: from a top corner, a long streak across the screen
              if (this.step === 0) { this.side = rnd() < .5 ? 1 : -1; if (this.steer(this.side > 0 ? 36 : W() - 36, top + 20, 240, 2.4, dt) < 16) { this.step = 1; this.mt = 0; } break; }
              if (this.step === 1) { open = .1; this.vx *= .9; this.vy *= .9; if (this.mt > .6) { this.step = 2; this.mt = 0; this.vx = this.side * 620; this.vy = 330; this.say('fais un vœu !'); } break; }
              if (this.step === 2) { glow = 1.5; happy = 1; upright = false; this.spin = this.side * 6;
                if (rnd() < dt * 30) this.spark(1, 30);
                if (this.x < 40 || this.x > W() - 40 || this.y > floor - 40) { this.step = 3; this.mt = 0; this.spark(16, 120); } }
              if (this.step === 3) { happy = 1; this.vx *= Math.exp(-dt * 3); this.vy *= Math.exp(-dt * 3); if (this.mt > 1.4) this.next(); }
              this.x += this.vx * dt; this.y += this.vy * dt;
              return this.finish(dt, lean, open, happy, mouth, upright, glow, true); }
            case 'rest': {  // asleep on the dock, dimmer, tiny « z » of light rising
              const y = floor - RAD * .9;
              if (this.step === 0) { this.tx = clamp(this.x, 50, W() - 50); if (this.steer(this.tx, y, 120, 2.4, dt) < 8) { this.step = 1; this.mt = 0; } break; }
              this.x = lerp(this.x, this.tx, 1 - Math.exp(-dt * 6)); this.y = y + Math.sin(this.mt * 1.3) * 1.2; this.vx = this.vy = 0;
              open = 0; lean = .28; glow = .55 + .2 * Math.sin(this.mt * 1.3);
              if (rnd() < dt * .9) this.sparks.push({ x: this.x + 10, y: this.y - 14, vx: 8, vy: -22, life: 1, max: 2.2, s: 3, tone: 4, z: 1 });
              if (this.mt > 12) { this.vy = -160; this.spark(10, 90); this.next(); }
              return this.finish(dt, lean, open, happy, mouth, true, glow, true); }
            case 'fire': {  // the evening hours (18 h – 22 h, on the hour): up high, a spin, three bursts of sparks
              if (this.step === 0) { if (this.steer(W() / 2, top + 90, 230, 2.6, dt) < 14) { this.step = 1; this.mt = 0; } break; }
              this.steer(W() / 2, top + 90, 30, 3, dt); happy = 1; upright = false; this.spin = 8; glow = 1.5;
              for (const [at, n] of [[.3, 34], [1.1, 44], [1.9, 56]]) if (this.mt - dt < at && this.mt >= at) this.spark(n, 170 + n * 2, this.x + (rnd() - .5) * 90, this.y + (rnd() - .5) * 50, 2.4);
              if (this.mt > .3 && !this.said) { this.said = 1; this.say(new Date().getHours() + ' h !'); }
              if (this.mt > 3.2) this.next();
              break; }
            case 'held': {  // in her finger: right under it, as he is (no stretch, no spin), surprised then happy
              const px = this.fx - this.hx, py = this.fy - this.hy;
              this.x = lerp(this.x, px, 1 - Math.exp(-dt * 30)); this.y = lerp(this.y, py, 1 - Math.exp(-dt * 30)); this.vx = this.vy = 0;
              happy = this.mt > .5 ? 1 : 0; mouth = this.mt < .5 ? .8 : 0; lean = clamp((px - this.x) / 60, -.25, .25);
              if (rnd() < dt * 6) this.spark(1, 30);
              return this.finish(dt, lean, open, happy, mouth, true, 1.2, true); }
            case 'dropped': { // let go: he stays right there, a little puff, then goes on from there
              this.vx = this.vy = 0; happy = 1; if (this.mt > 1.4) this.next();
              return this.finish(dt, lean, open, happy, mouth, true, glow, true); }
            case 'joy': {   // touched: a hop, a spin, a burst
              happy = 1; mouth = this.mt < .8 ? 1 : .4; upright = false;
              if (this.mt > .5) this.steer(this.x, this.y - 10, 40, 3, dt); else { this.vy += 600 * dt; }
              if (this.mt > 1.6) this.next();
              break; }
          }
          this.x += this.vx * dt; this.y += this.vy * dt;
          return this.finish(dt, lean, open, happy, mouth, upright, glow, false);
        },

        finish(dt, lean, open, happy, mouth, upright, glow, moved) {
          const W0 = W();
          this.x = clamp(this.x, RAD, W0 - RAD); this.y = clamp(this.y, this.top() - 20, this.floor() - RAD * .6);
          // turning: a spin dies out; upright, he leans gently where he flies
          if (Math.abs(this.spin) > .05) { this.ang += this.spin * dt; this.spin *= Math.exp(-dt * 1.6); }
          else if (upright) { const k = Math.round(this.ang / TAU) * TAU; this.ang = lerp(this.ang, k + lean, 1 - Math.exp(-dt * 5)); }
          this.blinkT -= dt; if (this.blinkT < 0) { this.blinkT = 2.5 + rnd() * 4; this.blinkAt = .16; }
          const blink = this.blinkAt > 0 ? (this.blinkAt -= dt, Math.abs(this.blinkAt - .08) / .08) : 1;
          this.open = lerp(this.open, open, 1 - Math.exp(-dt * 12)); this.bl = blink;
          this.happy = lerp(this.happy, happy, 1 - Math.exp(-dt * 8)); this.mouth = lerp(this.mouth, mouth, 1 - Math.exp(-dt * 8));
          this.glow = lerp(this.glow, glow, 1 - Math.exp(-dt * 4));
          if (this.mode !== 'peek') this.look = lerp(this.look, clamp(this.vx / 200, -1, 1), 1 - Math.exp(-dt * 4));
          // the trail: where he was (longer when he streaks)
          const L = this.mode === 'wish' || this.mode === 'surf' ? 46 : 22, t = this.trail, last = t[t.length - 1];
          if (!last || Math.hypot(last[0] - this.x, last[1] - this.y) > 2.5) t.push([this.x, this.y]);
          else if (t.length > 1) t.shift();
          while (t.length > L) t.shift();
          for (const s of this.sparks) { s.life -= dt / s.max; s.x += s.vx * dt; s.y += s.vy * dt; if (!s.z) s.vy += 160 * dt; s.vx *= Math.exp(-dt * 1.5); }
          this.sparks = this.sparks.filter(s => s.life > 0);
        },

        // Drawn with the scene's own sprites (SPR.ramp: its five tones, SPR.hi: its core's light).
        draw(ctx, SPR, now, g) {
          const img = (s, x, y, r, a) => { if (r <= .2 || a <= .01) return; ctx.globalAlpha = Math.min(1, a); ctx.drawImage(s, x - r, y - r, r * 2, r * 2); };
          const t = this.trail, n = t.length;
          for (let i = 0; i < n - 1; i++) {
            const f = i / n, tw = .7 + .3 * Math.sin(now * .02 + i * 1.7);
            img(SPR.ramp[Math.min(4, (4 - f * 4) | 0)], t[i][0], t[i][1], (2.5 + f * 7) * tw, f * .55 * this.glow);
          }
          for (const s of this.sparks) { img(SPR.ramp[s.tone], s.x, s.y, s.s * (s.z ? 1 : s.life), s.life * .9); if (s.big) img(SPR.hi, s.x, s.y, s.s * .45 * s.life, s.life); }
          ctx.save(); ctx.translate(this.x, this.y);
          // a little stretch along his way when he goes fast
          const sp = Math.hypot(this.vx, this.vy), st = this.mode === 'held' ? 0 : Math.min(.3, sp / 1400);
          if (st > .01) { const va = Math.atan2(this.vy, this.vx); ctx.rotate(va); ctx.scale(1 + st, 1 - st * .6); ctx.rotate(-va); }
          ctx.rotate(this.ang);
          const G = this.glow;
          img(SPR.hi, 0, 0, RAD * 1.5, .14 * G);
          for (const [a, r, k] of INNER) img(SPR.ramp[2 + ((k * 3) | 0) % 3], Math.cos(a - Math.PI / 2) * r * RAD * starR(a), Math.sin(a - Math.PI / 2) * r * RAD * starR(a), 4 + k * 3, .1 * G);
          for (let i = 0; i < EDGE.length; i++) { const [a, r] = EDGE[i]; img(SPR.ramp[r > .8 ? 4 : 3], Math.cos(a - Math.PI / 2) * r * RAD, Math.sin(a - Math.PI / 2) * r * RAD, 2.6 + (r > .95 ? 1.4 : 0), .9 * G); }
          // his face: crisp lines of light (dark ink on a light theme): eyes, « ^ ^ » when happy, a smile
          const lx = this.look * RAD * .1, ey = -RAD * .06, ex = RAD * .28, eo = this.open * this.bl;
          ctx.globalCompositeOperation = 'source-over'; ctx.globalAlpha = 1;
          const ink = g.light ? 'rgba(20,16,30,.9)' : 'rgba(255,250,255,.97)';
          ctx.fillStyle = ink; ctx.strokeStyle = ink; ctx.lineCap = 'round'; ctx.lineWidth = 1.6;
          if (!g.light) { ctx.shadowColor = 'rgba(255,200,240,.9)'; ctx.shadowBlur = 5; }
          for (const s of [-1, 1]) {
            const x = s * ex + lx;
            ctx.beginPath();
            if (this.happy > .5) { ctx.moveTo(x - 2.6, ey + 1); ctx.quadraticCurveTo(x, ey - 3.4, x + 2.6, ey + 1); ctx.stroke(); }
            else if (eo < .3) { ctx.moveTo(x - 2.4, ey + .6); ctx.quadraticCurveTo(x, ey + 2.2, x + 2.4, ey + .6); ctx.stroke(); }
            else { ctx.ellipse(x, ey, 2.1, 2.9 * eo, 0, 0, TAU); ctx.fill(); }
          }
          const my = RAD * .24; ctx.beginPath();
          if (this.mouth > .6) { ctx.ellipse(lx, my + 1, 2.2, 2.6, 0, 0, TAU); ctx.fill(); }
          else { const w = RAD * .17, d = 1.4 + this.happy * 1.4; ctx.moveTo(lx - w, my); ctx.quadraticCurveTo(lx, my + d * 2, lx + w, my); ctx.stroke(); }
          ctx.shadowBlur = 0; ctx.globalCompositeOperation = g.light ? 'source-over' : 'lighter';
          for (const s of [-1, 1]) img(SPR.ramp[4], s * RAD * .5 + lx, RAD * .18, 5, .3 * G);   // cheeks
          ctx.restore(); ctx.globalAlpha = 1;
        },

        frame(ctx, SPR, dt, now, g) { this.update(Math.min(dt, .05), g); this.draw(ctx, SPR, now, g); },
      };
      window.PipNow = P;
      return P;
    },
  };
})();
