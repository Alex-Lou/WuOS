/* WuOS — the Cybwuji companions' bodies and lives, from MemoChat, as they are: built with esbuild from
 * Usy2 (commit 15a2a2a) frontend/src/features/messages/cybwuji/companion/ kit.ts, nuage.ts, luna.ts, mochi.ts, bulle.ts
 * (entry: window.CybwujiMakes = { nuage, luna, mochi, bulle }). Not to be edited here: rebuilt from MemoChat. */
(() => {
  var __defProp = Object.defineProperty;
  var __defNormalProp = (obj, key, value) => key in obj ? __defProp(obj, key, { enumerable: true, configurable: true, writable: true, value }) : obj[key] = value;
  var __publicField = (obj, key, value) => __defNormalProp(obj, typeof key !== "symbol" ? key + "" : key, value);

  // ../../../../../../home/user/alex-lou/usy2/frontend/src/features/messages/cybwuji/companion/kit.ts
  var Spring = class {
    constructor(v, k = 90, d = 16) {
      this.k = k;
      this.d = d;
      __publicField(this, "v");
      __publicField(this, "t");
      __publicField(this, "vel", 0);
      this.v = v;
      this.t = v;
    }
    step(dt) {
      const a = this.k * (this.t - this.v) - this.d * this.vel;
      this.vel += a * dt;
      this.v += this.vel * dt;
      return this.v;
    }
    kick(v) {
      this.vel += v;
    }
  };
  var clamp = (v, a, b) => Math.max(a, Math.min(b, v));
  var lerp = (a, b, t) => a + (b - a) * t;
  var rnd = (a, b) => a + Math.random() * (b - a);
  var pick = (l) => l[Math.floor(Math.random() * l.length)];
  var n = (v) => v.toFixed(1);
  var DEG = Math.PI / 180;
  var G = 1100;
  function ik(ax, ay, tx, ty, l1, l2, bend) {
    let dx = tx - ax, dy = ty - ay, d = Math.hypot(dx, dy);
    const max = l1 + l2 - 0.01;
    if (d > max) {
      tx = ax + dx / d * max;
      ty = ay + dy / d * max;
      dx = tx - ax;
      dy = ty - ay;
      d = max;
    }
    d = Math.max(d, 0.01);
    const a = Math.atan2(dy, dx), c = clamp((l1 * l1 + d * d - l2 * l2) / (2 * l1 * d), -1, 1), ang = a + bend * Math.acos(c);
    return [ax + Math.cos(ang) * l1, ay + Math.sin(ang) * l1, tx, ty];
  }
  function inPoly(x, y, pts) {
    let inside = false;
    for (let i = 0, j = pts.length - 1; i < pts.length; j = i++) {
      const a = pts[i], b = pts[j];
      if (a.y > y !== b.y > y && x < (b.x - a.x) * (y - a.y) / (b.y - a.y) + a.x) inside = !inside;
    }
    return inside;
  }

  // ../../../../../../home/user/alex-lou/usy2/frontend/src/features/messages/cybwuji/companion/nuage.ts
  var make = (c) => {
    const { g, me, hold, follow, face, wait, until, bit, fx, faceSVG, shadow, perchOf, landY } = c;
    const say = (_what) => {
    };
    const PUFF = [[-15, 3, 8.5], [-7, -5, 10], [5, -8, 11], [15, -1, 9.5], [17, 6, 7], [-17, 8, 6.5], [-6, 7, 8.5], [6, 7, 8.5]];
    const puffs = PUFF.map(([ox, oy, r], i) => ({ ox, oy, r, dx: 0, dy: 0, vx: 0, vy: 0, m: 0.5 + i * 37 % 10 / 14 }));
    const S = { puff: new Spring(1, 70, 7), spread: new Spring(1, 20, 7), fade: new Spring(1, 20, 7), bow: new Spring(0, 20, 6), sad: new Spring(0, 20, 7), sq: new Spring(0, 160, 10) };
    const Nu = { tx: 210, ty: 230, max: 45, rain: 0, juggle: false, seed: rnd(0, 9), shake: 0, angry: false };
    me.x = 210;
    me.y = 230;
    me.look = { x: 200, y: 300 };
    const drop = { x: 0, y: 0, vx: 0, vy: 0, alive: false, sq: new Spring(0, 220, 9), n: 0 };
    function* driftTo(x, y, max = 45, tol = 6, lim = 12) {
      Nu.tx = clamp(x, 30, g.W - 30);
      Nu.ty = clamp(y, 26, g.GROUND - 22);
      Nu.max = max;
      yield* until(() => Math.hypot(me.x - Nu.tx, me.y - Nu.ty) < tol, lim);
    }
    function* hideBehind(bub) {
      let p = perchOf(bub);
      if (!p) return;
      const x = clamp(rnd(p.left + 30, p.right - 30), 30, g.W - 30);
      yield* driftTo(x, p.y + 26, 70, 6);
      face("wide", "o");
      yield* wait(0.6);
      for (let k = 0; k < 2; k++) {
        p = perchOf(bub);
        if (!p) return;
        say("\u2026 et jette un \u0153il par-dessus");
        yield* driftTo(x + (k ? 18 : -18), p.y - 2, 30, 2.5, 4);
        me.look.x = me.x + (k ? 80 : -80);
        me.look.y = me.y;
        yield* wait(1);
        me.look.x = me.x - (k ? 80 : -80);
        yield* wait(0.8);
        p = perchOf(bub);
        if (!p) return;
        yield* driftTo(me.x, p.y + 24, 40, 3, 3);
        yield* wait(0.5);
      }
      p = perchOf(bub);
      if (!p) return;
      say("coucou !");
      face("happy", "laugh");
      yield* driftTo(me.x, p.y - 28, 90, 4, 3);
      bit("coucou", me.x, me.y - 36);
      yield* wait(1.2);
      face("open", "smile");
    }
    const BH = {
      *drift() {
        say("il d\xE9rive au gr\xE9 du vent");
        face("open", "smile");
        yield* driftTo(rnd(50, g.W - 50), rnd(50, g.GROUND - 80), rnd(30, 50));
        me.look.x = me.x + rnd(-80, 80);
        me.look.y = me.y + rnd(-40, 60);
        yield* wait(rnd(1, 2.5));
      },
      *hide() {
        const ps = g.PR.filter((p) => p.right - p.left > 90 && p.y > 40 && p.y < g.GROUND - 60);
        if (!ps.length) return yield* BH.drift();
        say("timide : il se cache derri\xE8re une bulle");
        yield* hideBehind(pick(ps).el);
      },
      *rain() {
        say("un coup de blues : il pleut");
        face("closed", "sad");
        S.sad.t = 1;
        S.puff.t = 0.94;
        Nu.rain = 1;
        yield* wait(4);
        Nu.rain = 0;
        S.sad.t = 0;
        S.puff.t = 1;
        say("\u2026 puis le soleil revient : arc-en-ciel");
        face("happy", "laugh");
        S.bow.t = 1;
        yield* wait(3);
        S.bow.t = 0;
        face("open", "smile");
      },
      *juggle() {
        say("il lance sa goutte et la fait rebondir sur sa t\xEAte");
        face("wide", "smile");
        yield* driftTo(clamp(me.x, 60, g.W - 60), clamp(me.y, 150, g.GROUND - 150), 60);
        Object.assign(drop, { alive: true, x: me.x, y: me.y - 14, vx: 0, vy: -320, n: 0 });
        Nu.juggle = true;
        Nu.max = 140;
        const ty = me.y;
        for (let tt = 0; tt < 7 && drop.alive && drop.n < 5; tt += yield) {
          Nu.tx = drop.x;
          Nu.ty = ty;
          me.look.x = drop.x;
          me.look.y = drop.y;
        }
        Nu.juggle = false;
        face("happy", "laugh");
        say("\u2026 et la laisse filer : plic");
        Nu.tx = me.x + me.face * 40;
        for (let tt = 0; tt < 2.5 && drop.alive; tt += yield) {
          me.look.x = drop.x;
          me.look.y = drop.y;
        }
        yield* wait(0.6);
        face("open", "smile");
        Nu.max = 45;
      },
      *puff() {
        say("il se gonfle\u2026 et pfff");
        face("wide", "o");
        S.puff.t = 1.3;
        yield* wait(1.3);
        S.puff.t = 1;
        face("happy", "smile");
        for (let i = 0; i < 5; i++) fx("dot", me.x + me.face * 22, me.y + rnd(-6, 6), me.face * rnd(60, 110), rnd(-10, 10), 0.6, 1.2);
        bit("pfff", me.x + me.face * 30, me.y - 18);
        yield* wait(0.8);
        face("open", "smile");
      },
      *sleep() {
        say("il s'endort et devient brume");
        face("closed", "flat");
        yield* driftTo(clamp(me.x, 40, g.W - 40), g.GROUND - 22, 30);
        S.spread.t = 1.3;
        S.fade.t = 0.55;
        for (let tt = 0; tt < 20; tt += yield) if (Math.random() < 0.012) bit("z", me.x + 20, me.y - 26);
        S.spread.t = 1;
        S.fade.t = 1;
        face("open", "smile");
        yield* driftTo(me.x, me.y - 50, 40);
      }
    };
    return {
      life: [["drift", 4], ["hide", 2.2], ["rain", 1.4], ["juggle", 2], ["puff", 1.2]],
      B: BH,
      calm() {
        Nu.rain = 0;
        Nu.juggle = false;
        Nu.max = 45;
        S.bow.t = 0;
        S.sad.t = 0;
        S.puff.t = 1;
        S.spread.t = 1;
        S.fade.t = 1;
        me.blush.t = 0;
      },
      step(dt, t) {
        for (const s of Object.values(S)) s.step(dt);
        drop.sq.step(dt);
        const vx0 = me.vx, vy0 = me.vy;
        if (me.held) follow(dt, 110, 17);
        else {
          const wx = Math.sin(t * 0.5 + Nu.seed) * 7, wy = Math.sin(t * 0.8 + Nu.seed * 2) * 3;
          const ax2 = (Nu.tx + wx - me.x) * 1.4 - me.vx * 1.8, ay2 = (Nu.ty + wy - me.y) * 1.4 - me.vy * 1.8;
          me.vx += ax2 * dt;
          me.vy += ay2 * dt;
          const sp = Math.hypot(me.vx, me.vy);
          if (sp > Nu.max) {
            me.vx *= Nu.max / sp;
            me.vy *= Nu.max / sp;
          }
          me.x += me.vx * dt;
          me.y += me.vy * dt;
          if (Math.abs(me.vx) > 8) me.face = Math.sign(me.vx);
        }
        const ax = clamp((me.vx - vx0) / dt, -1500, 1500), ay = clamp((me.vy - vy0) / dt, -1500, 1500);
        for (const p of puffs) {
          p.vx += (-70 * p.dx - 8 * p.vx - ax * 0.3 * p.m) * dt;
          p.vy += (-70 * p.dy - 8 * p.vy - ay * 0.3 * p.m) * dt;
          p.dx = clamp(p.dx, -7, 7);
          p.dy = clamp(p.dy, -7, 7);
          p.dx += p.vx * dt;
          p.dy += p.vy * dt;
        }
        if (Nu.rain > 0 && Math.random() < Nu.rain * 0.9) fx("rain", me.x + rnd(-15, 15), me.y + 12, me.vx * 0.3, 160, 2, 1);
        if (drop.alive) {
          const py = drop.y;
          drop.vy += 800 * dt;
          drop.x += drop.vx * dt;
          drop.y += drop.vy * dt;
          if (drop.x < 6) {
            drop.x = 6;
            drop.vx = Math.abs(drop.vx) * 0.6;
          }
          if (drop.x > g.W - 6) {
            drop.x = g.W - 6;
            drop.vx = -Math.abs(drop.vx) * 0.6;
          }
          const top = me.y - 13 * S.puff.v;
          if (Nu.juggle && drop.vy > 0 && Math.abs(drop.x - me.x) < 20 && py <= top + 4 && drop.y >= top - 1) {
            drop.y = top - 1;
            drop.vy = -rnd(330, 380);
            drop.vx = (me.x - drop.x) * 1.2 + rnd(-25, 25);
            S.sq.kick(90);
            drop.sq.kick(120);
            drop.n++;
          }
          const s = landY(drop.x, py, drop.y, 0);
          if (s && drop.vy > 0) {
            if (drop.vy > 520) {
              for (let i = 0; i < 6; i++) fx("splash", drop.x, s.y - 1, rnd(-70, 70), -rnd(60, 160), 0.6, 1.2);
              drop.alive = false;
            } else {
              drop.y = s.y;
              drop.vy *= -0.55;
              drop.vx *= 0.8;
              drop.sq.kick(160);
              if (Math.abs(drop.vy) < 40) drop.vy = 0;
            }
          }
        }
      },
      draw(t) {
        const f = me.fv.v, sc = S.puff.v, sp = S.spread.v, sq = S.sq.v * 0.02;
        const cs = puffs.map((p, i) => [me.x + p.ox * sp * (1 + sq) + p.dx, me.y + p.oy * sp * (1 - sq) + p.dy + sq * 6, p.r * sc * (1 + Math.sin(t * 1.4 + i) * 0.025)]);
        const ring = cs.map(([x, y, r]) => `<circle class="fl" cx="${n(x)}" cy="${n(y)}" r="${n(r + 1.25)}"/>`).join("");
        const fill = cs.map(([x, y, r]) => `<circle class="bd" cx="${n(x)}" cy="${n(y)}" r="${n(r)}"/>`).join("");
        const tint = `<g opacity=".16">` + cs.map(([x, y, r]) => `<circle class="fs" cx="${n(x)}" cy="${n(y)}" r="${n(r)}"/>`).join("") + `</g>`;
        const grey = S.sad.v > 0.02 ? cs.map(([x, y, r]) => `<circle cx="${n(x)}" cy="${n(y)}" r="${n(r)}" class="grey" opacity="${n(S.sad.v * 0.3)}"/>`).join("") : "";
        const bow = S.bow.v > 0.02 ? [1, 2, 3, 4].map((a, i) => `<path d="M${n(me.x - 32 + i * 3)} ${n(me.y - 2)} A${32 - i * 3} ${32 - i * 3} 0 0 1 ${n(me.x + 32 - i * 3)} ${n(me.y - 2)}" class="arc-${a}" fill="none" stroke-width="2.4" opacity="${n(S.bow.v * 0.8)}"/>`).join("") : "";
        const body = `<g opacity="${n(S.fade.v)}">${bow}${ring}${fill}${tint}${grey}${faceSVG(me.x + f * 4 * sp, me.y - 1, { s: 1.15, gap: 5 })}</g>`;
        let dr = "";
        if (drop.alive) {
          const st = clamp(Math.abs(drop.vy) / 600, 0, 0.45), q = drop.sq.v * 0.01, dd = "M0 -9.5 C1.2 -7 3.8 -5.2 3.8 -3.4 A3.8 3.8 0 0 1 -3.8 -3.4 C-3.8 -5.2 -1.2 -7 0 -9.5 Z";
          dr = `<g transform="translate(${n(drop.x)} ${n(drop.y)}) scale(${n(1 - st * 0.3 + q)} ${n(1 + st - q)})"><path class="tln bd" d="${dd}"/><path class="tgl" d="${dd}"/></g>`;
        }
        return { shadow: shadow(me.x, me.y + 15, 20), back: "", rig: body, front: dr };
      },
      hit: (x, y) => puffs.some((p) => Math.hypot(x - (me.x + p.ox + p.dx), y - (me.y + p.oy + p.dy)) < p.r + 4),
      *message(bub) {
        say("un message : timide, il se cache derri\xE8re");
        yield* hideBehind(bub);
      },
      *typing() {
        say("elle \xE9crit : il bruine d'impatience");
        face("wide", "smile");
        yield* driftTo(90, g.GROUND - 60, 60);
        Nu.rain = 0.25;
        for (let tt = 0; tt < 3.4; tt += yield) {
          me.look.x = 70;
          me.look.y = g.H + 20;
        }
        Nu.rain = 0;
        face("open", "smile");
      },
      *petted() {
        say("caress\xE9 : il rosit, un petit arc-en-ciel");
        face("happy", "smile");
        me.blush.t = 1;
        S.bow.t = 0.8;
        S.sq.kick(60);
        bit("\u2661", me.x, me.y - 34);
        yield* wait(1.8);
        S.bow.t = 0;
        me.blush.t = 0;
        face("open", "smile");
      },
      grab() {
        face("wide", "o");
        Nu.shake = 0;
        say("on le tire : il s'\xE9tire comme du coton");
      },
      drag(x, y, vx, vy) {
        hold.x = x;
        hold.y = y;
        Nu.shake = Math.hypot(vx, vy) > 700 ? Nu.shake + 1 : Math.max(0, Nu.shake - 0.3);
        if (Nu.shake > 10 && !Nu.angry) {
          Nu.angry = true;
          face("closed", "flat");
          S.sad.t = 1;
          bit("grr", me.x, me.y - 36);
          fx("bolt", me.x - 4, me.y + 12, 0, 0, 0.5);
          fx("bolt", me.x + 8, me.y + 12, 0, 0, 0.5);
        }
      },
      *drop() {
        me.vx = clamp(me.vx, -120, 120);
        me.vy = clamp(me.vy, -120, 120);
        Nu.tx = me.x + me.vx * 0.4;
        Nu.ty = me.y + me.vy * 0.4;
        if (Nu.angry) {
          say("il gronde un peu, pleut\u2026 puis se calme");
          Nu.rain = 0.6;
          yield* wait(1.5);
          Nu.rain = 0;
          S.sad.t = 0;
          Nu.angry = false;
        } else say("l\xE2ch\xE9 : il reprend sa place, tout doux");
        face("open", "smile");
        yield* wait(1);
      },
      toyHue: 205
    };
  };

  // ../../../../../../home/user/alex-lou/usy2/frontend/src/features/messages/cybwuji/companion/luna.ts
  var make2 = (c) => {
    const { g, me, hold, follow, face, wait, until, bit, faceSVG, shadow, perchOf } = c;
    const say = (_what) => {
    };
    const R = 20, RI = 15.5, K = 54400;
    const S = { psi: new Spring(-Math.PI / 2 + 0.7, 30, 8), d: new Spring(8.5, 30, 8), glow: new Spring(0, 30, 8) };
    const Lm = { mode: "float", tx: 220, ty: 240, th: 0, om: 0, x0: 0, perchEl: null, push: 0, spin: 1, flicked: false };
    me.x = 220;
    me.y = 240;
    me.look = { x: 200, y: 300 };
    const chain = Array.from({ length: 4 }, (_, i) => ({ x: me.x + 14, y: me.y - 18 + i * 4.2, px: me.x + 14, py: me.y - 18 + i * 4.2 }));
    const planet = { rx: 34, rz: 0, vx: 0, vz: 40 };
    function geom() {
      const psi = S.psi.v, d = Math.max(5.2, S.d.v), ux = Math.cos(psi), uy = Math.sin(psi), nx = -uy, ny = ux;
      const a = (d * d + R * R - RI * RI) / (2 * d), hh = Math.sqrt(Math.max(0.01, R * R - a * a));
      const cx = me.x, cy = me.y + (Lm.mode === "float" && !me.held ? Math.sin(g.T * 1.3) * 2 : 0);
      return { psi, d, ux, uy, cx, cy, P1: [cx + a * ux + hh * nx, cy + a * uy + hh * ny], P2: [cx + a * ux - hh * nx, cy + a * uy - hh * ny], beta: Math.atan2(hh, a), g1: Math.atan2(hh, a - d) };
    }
    function path(gm) {
      const p = [];
      for (let i = 0; i <= 22; i++) {
        const ang = gm.psi + gm.beta + i / 22 * (2 * Math.PI - 2 * gm.beta);
        p.push([gm.cx + Math.cos(ang) * R, gm.cy + Math.sin(ang) * R]);
      }
      const icx = gm.cx + gm.ux * gm.d, icy = gm.cy + gm.uy * gm.d;
      for (let i = 1; i < 22; i++) {
        const ang = gm.psi - gm.g1 - i / 22 * (2 * Math.PI - 2 * gm.g1);
        p.push([icx + Math.cos(ang) * RI, icy + Math.sin(ang) * RI]);
      }
      return "M" + p.map((q) => n(q[0]) + " " + n(q[1])).join(" L") + " Z";
    }
    function* floatTo(x, y, tol = 4, max = 12) {
      Lm.mode = "float";
      Lm.perchEl = null;
      Lm.tx = clamp(x, 28, g.W - 28);
      Lm.ty = clamp(y, 30, g.GROUND - R - 2);
      yield* until(() => Math.hypot(me.x - Lm.tx, me.y - Lm.ty) < tol && Math.hypot(me.vx, me.vy) < 14, max);
    }
    function* settle(p, x) {
      const sy = () => {
        var _a, _b;
        return p ? (_b = (_a = perchOf(p.el)) == null ? void 0 : _a.y) != null ? _b : g.GROUND : g.GROUND;
      };
      yield* floatTo(x, sy() - R - 16, 5);
      for (let t = 0; t < 4 && Math.abs(me.y - (sy() - R)) > 1.5; t += yield) {
        Lm.ty = sy() - R;
        Lm.tx = x;
      }
      Lm.mode = "rock";
      Lm.perchEl = p ? p.el : null;
      Lm.x0 = me.x;
      Lm.th = 0;
      Lm.om = clamp(me.vx / R, -0.6, 0.6);
    }
    const perchList = () => g.PR.filter((p) => p.right - p.left > 70 && p.y > 60);
    const BH = {
      *drift() {
        say("elle flotte, r\xEAveuse");
        face("open", "smile");
        yield* floatTo(rnd(50, g.W - 50), rnd(60, g.GROUND - 90), 6);
        me.look.x = me.x + rnd(-80, 80);
        me.look.y = me.y + rnd(-60, 40);
        yield* wait(rnd(1, 2));
      },
      *dream() {
        say("elle r\xEAvasse");
        face("closed", "smile");
        for (let i = 0; i < 5; i++) {
          bit(pick(["\u2727", "\xB7", "\u2726"]), me.x + rnd(-40, 40), me.y - rnd(20, 50));
          yield* wait(0.7);
        }
        face("open", "smile");
      },
      *rock() {
        say("elle se pose sur une bulle et se berce");
        const ps = perchList(), p = ps.length && Math.random() < 0.8 ? pick(ps) : null;
        yield* settle(p, p ? rnd(p.left + 26, p.right - 26) : rnd(50, g.W - 50));
        face("closed", "smile");
        for (let tt = 0; tt < 7 && Lm.mode === "rock"; tt += yield) {
          Lm.push = Math.sin(tt * 2.65) * 1.1;
          if (Math.random() < 0.02) bit("\u266A", me.x + rnd(-10, 20), me.y - 30);
        }
        Lm.push = 0;
        yield* wait(1.2);
        face("open", "smile");
        yield* floatTo(me.x, me.y - 40, 6);
      },
      *planet() {
        say("elle joue avec sa petite plan\xE8te");
        face("open", "smile");
        for (let tt = 0; tt < 6; tt += yield) {
          me.look.x = me.x + planet.rx;
          me.look.y = me.y + planet.rz * 0.3;
          if (tt > 1.5 && !Lm.flicked && planet.rz > 15) {
            Lm.flicked = true;
            planet.vx *= 1.8;
            planet.vz *= 1.8;
            face("happy", "laugh");
            bit("hop", me.x + planet.rx, me.y - 10);
          }
        }
        Lm.flicked = false;
        face("open", "smile");
      },
      *phases() {
        say("elle change de phase");
        face("closed", "smile");
        S.d.t = 16;
        yield* wait(1.6);
        S.d.t = 5.4;
        yield* wait(1.8);
        S.d.t = 8.5;
        yield* wait(1.2);
        face("open", "smile");
      },
      *sleep() {
        say("elle s'endort en se ber\xE7ant");
        const ps = perchList(), p = ps.length ? pick(ps) : null;
        yield* settle(p, p ? rnd(p.left + 26, p.right - 26) : rnd(50, g.W - 50));
        face("closed", "smile");
        for (let tt = 0; tt < 20 && Lm.mode === "rock"; tt += yield) {
          Lm.push = Math.sin(tt * 2.65) * 0.45;
          if (Math.random() < 0.012) bit("z", me.x + 16, me.y - 28);
        }
        Lm.push = 0;
        face("open", "smile");
        yield* floatTo(me.x, me.y - 40, 6);
      }
    };
    return {
      life: [["drift", 4], ["dream", 1.6], ["rock", 2.4], ["planet", 2], ["phases", 1]],
      B: BH,
      calm() {
        Lm.push = 0;
        S.glow.t = 0;
        Lm.spin = 1;
        me.blush.t = 0;
        if (Lm.mode === "rock") {
          Lm.mode = "float";
          Lm.tx = me.x;
          Lm.ty = me.y - 10;
        }
      },
      step(dt) {
        for (const s of Object.values(S)) s.step(dt);
        const vx0 = me.vx;
        if (me.held) follow(dt, 70, 13);
        else if (Lm.mode === "float") {
          const ax2 = (Lm.tx - me.x) * 1.3 - me.vx * 1.8, ay = (Lm.ty - me.y) * 1.3 - me.vy * 1.8;
          me.vx += ax2 * dt;
          me.vy += ay * dt;
          const sp = Math.hypot(me.vx, me.vy);
          if (sp > 75) {
            me.vx *= 75 / sp;
            me.vy *= 75 / sp;
          }
          me.x += me.vx * dt;
          me.y += me.vy * dt;
          if (Math.abs(me.vx) > 6) me.face = Math.sign(me.vx);
          S.psi.t = -Math.PI / 2 + 0.75 * me.fv.v;
        } else {
          const q = perchOf(Lm.perchEl);
          if (Lm.perchEl && !q) {
            Lm.mode = "float";
            Lm.tx = me.x;
            Lm.ty = me.y;
          }
          Lm.om += (-7 * Lm.th - 0.45 * Lm.om + Lm.push) * dt;
          Lm.th = clamp(Lm.th + Lm.om * dt, -0.9, 0.9);
          me.x = Lm.x0 + R * Lm.th;
          me.y = (q ? q.y : g.GROUND) - R;
          me.vx = R * Lm.om;
          me.vy = 0;
          S.psi.v = lerp(S.psi.v, -Math.PI / 2 + Lm.th, 0.35);
          S.psi.t = S.psi.v;
          S.psi.vel = 0;
        }
        const ax = clamp((me.vx - vx0) / dt, -2e3, 2e3), r = Math.max(12, Math.hypot(planet.rx, planet.rz)), pull = -K / (r * r * r);
        planet.vx += (pull * planet.rx - ax * 0.5) * dt;
        planet.vz += pull * planet.rz * dt;
        const vr = (planet.vx * planet.rx + planet.vz * planet.rz) / r;
        planet.vx -= planet.rx / r * vr * 0.4 * dt;
        planet.vz -= planet.rz / r * vr * 0.4 * dt;
        const vt = (planet.rx * planet.vz - planet.rz * planet.vx) / r, dv = (Math.sign(vt || 1) * Math.sqrt(K / r) * Lm.spin - vt) * 0.3 * dt;
        planet.vx += -planet.rz / r * dv;
        planet.vz += planet.rx / r * dv;
        if (r > 55) {
          planet.vx -= planet.rx / r * 30 * dt;
          planet.vz -= planet.rz / r * 30 * dt;
        }
        planet.rx += planet.vx * dt;
        planet.rz += planet.vz * dt;
        const gm = geom(), horn = gm.P1[1] < gm.P2[1] ? gm.P1 : gm.P2;
        chain[0].x = horn[0];
        chain[0].y = horn[1];
        for (let i = 1; i < chain.length; i++) {
          const p = chain[i], vx = (p.x - p.px) * 0.985, vy = (p.y - p.py) * 0.985;
          p.px = p.x;
          p.py = p.y;
          p.x += vx;
          p.y += vy + 500 * dt * dt;
        }
        for (let k = 0; k < 4; k++) for (let i = 1; i < chain.length; i++) {
          const a = chain[i - 1], b = chain[i], dx = b.x - a.x, dy = b.y - a.y, dd = Math.hypot(dx, dy) || 1, e = (dd - 4.2) / dd;
          if (i > 1) {
            a.x += dx * e * 0.5;
            a.y += dy * e * 0.5;
            b.x -= dx * e * 0.5;
            b.y -= dy * e * 0.5;
          } else {
            b.x -= dx * e;
            b.y -= dy * e;
          }
        }
      },
      draw() {
        const gm = geom(), d = path(gm), tk = R - RI + gm.d, s = clamp(tk / 13, 0.75, 1.35) * 0.92;
        const fc = [gm.cx - gm.ux * (R + RI - gm.d) / 2, gm.cy - gm.uy * (R + RI - gm.d) / 2], rot = (gm.psi + Math.PI / 2) / DEG * 0.6;
        const halo = S.glow.v > 0.02 ? `<circle cx="${n(gm.cx)}" cy="${n(gm.cy)}" r="${n(R * 1.9)}" fill="var(--pg)" opacity="${n(S.glow.v * 0.35)}"/>` : "";
        const last = chain[chain.length - 1], prev = chain[chain.length - 2], sa = Math.atan2(last.y - prev.y, last.x - prev.x) / DEG - 90;
        const thread = `<path class="ln thin" d="M${chain.map((p) => n(p.x) + " " + n(p.y)).join(" L")}"/><path class="fl" transform="translate(${n(last.x)} ${n(last.y)}) rotate(${n(sa)}) translate(0 3)" d="M0 -3.4 l1 2.2 2.4 .3 -1.8 1.6 .5 2.4 -2.1 -1.2 -2.1 1.2 .5 -2.4 -1.8 -1.6 2.4 -.3 z"/>`;
        const ps = 1 + planet.rz / 140, px = gm.cx + planet.rx, py = gm.cy + 5 + planet.rz * 0.3;
        const pl = `<gm transform="translate(${n(px)} ${n(py)}) scale(${n(ps)})"><gm transform="rotate(-16)"><ellipse class="tln" stroke-width="1.4" rx="8" ry="2.3"/></gm><circle class="tln bd" r="4.6"/><circle class="tgl" r="4.6"/><gm transform="rotate(-16)"><path class="tln" stroke-width="1.4" d="M-8 0 A8 2.3 0 0 0 8 0"/></gm></gm>`;
        const body = halo + `<path class="ln bd" d="${d}"/><path class="gl" d="${d}"/>` + faceSVG(fc[0], fc[1], { s, gap: 3.4, rot }) + thread;
        const front = planet.rz >= 0;
        return { shadow: shadow(gm.cx, me.y + R, 18), back: front ? "" : pl, rig: body, front: front ? pl : "" };
      },
      hit: (x, y) => Math.hypot(x - me.x, y - me.y) < R + 6,
      *message(bub) {
        say("un message : \xAB oh \xBB");
        face("wide", "o");
        bit("oh", me.x, me.y - 34);
        const p = perchOf(bub);
        if (!p) return;
        const mid = (p.left + p.right) / 2;
        me.look.x = mid;
        me.look.y = p.y + 10;
        yield* wait(0.8);
        yield* floatTo(clamp(mid + (me.x < mid ? -30 : 30), 30, g.W - 30), p.y - R - 14, 8);
      },
      *typing() {
        say("elle \xE9crit : son \xE9toile bat la mesure");
        face("wide", "smile");
        yield* floatTo(90, g.GROUND - 60, 8);
        for (let tt = 0; tt < 3.6; tt += yield) {
          Lm.tx = 90 + Math.sin(tt * 4) * 12;
          me.look.x = 70;
          me.look.y = g.H + 20;
        }
        face("open", "smile");
      },
      *petted() {
        say("caress\xE9e : elle rosit et brille");
        face("happy", "smile");
        me.blush.t = 1;
        S.glow.t = 1;
        Lm.spin = 1.6;
        chain[chain.length - 1].px -= 5;
        bit("\u2661", me.x, me.y - 36);
        yield* wait(1.8);
        S.glow.t = 0;
        me.blush.t = 0;
        Lm.spin = 1;
        face("open", "smile");
      },
      grab() {
        Lm.mode = "float";
        Lm.perchEl = null;
        face("wide", "o");
        say("attrap\xE9e : elle flotte au bout du doigt");
      },
      drag(x, y) {
        hold.x = x;
        hold.y = y;
      },
      *drop() {
        me.vx = clamp(me.vx * 0.6, -100, 100);
        me.vy = clamp(me.vy * 0.6, -100, 100);
        Lm.tx = me.x + me.vx * 0.6;
        Lm.ty = me.y - 24;
        say("l\xE2ch\xE9e : elle remonte doucement, comme un ballon");
        face("open", "smile");
        yield* wait(1.5);
      },
      toyHue: 25
    };
  };

  // ../../../../../../home/user/alex-lou/usy2/frontend/src/features/messages/cybwuji/companion/mochi.ts
  var make3 = (c) => {
    const { g, me, face, wait, until, bit, faceSVG, shadow, perchOf, landY } = c;
    const say = (_what) => {
    };
    const N = 18, rest = [];
    for (let i = 0; i < N; i++) {
      const a = -Math.PI / 2 + i / N * Math.PI * 2, s = Math.sin(a);
      rest.push([22 * Math.cos(a), s < 0 ? 20 * s : 10 * s]);
    }
    {
      let cx = 0, cy = 0;
      for (const r of rest) {
        cx += r[0];
        cy += r[1];
      }
      cx /= N;
      cy /= N;
      for (const r of rest) {
        r[0] -= cx;
        r[1] -= cy;
      }
    }
    const maxR = Math.max(...rest.map((r) => r[1])), X0 = 150;
    const pts = rest.map(([x, y]) => ({ x: X0 + x, y: g.GROUND - maxR - 0.5 + y, px: X0 + x, py: g.GROUND - maxR - 0.5 + y }));
    const S = { sx: new Spring(1, 110, 8), sy: new Spring(1, 110, 8), shear: new Spring(0, 80, 8), dent: new Spring(0, 160, 13) };
    const M = { ox: 0, oy: 0, want: null, speed: 30, ph: 0, th: 0, cx: X0, cy: g.GROUND - maxR, k: 0.2, bsx: 1, bsy: 1, shearT: 0, grab: -1, gx: 0, gy: 0, dentX: 0, contact: true, perchEl: null, bottom: g.GROUND, arms: 0, armsT: 0, fly: null, beanFront: false };
    const bean = { x: 260, y: g.GROUND - 3, vx: 0, vy: 0, rot: 0, vis: true };
    me.x = X0;
    me.y = g.GROUND;
    me.look = { x: 260, y: g.GROUND - 10 };
    const shape = (sx, sy, k = 0.2) => {
      M.bsx = sx;
      M.bsy = sy;
      M.k = k;
    };
    const toWorld = (x, y) => {
      const c2 = Math.cos(M.th), s = Math.sin(M.th);
      return [M.cx + x * c2 - y * s, M.cy + x * s + y * c2];
    };
    const mouthPt = () => toWorld(me.fv.v * 3 * S.sx.v, -3 + 5.5 * 1.25);
    function jumpTo(x, y, apex = 24) {
      const g2 = 900, dy = y - M.bottom, up = Math.max(apex, -dy + apex * 0.6), vy = -Math.sqrt(2 * g2 * up), tUp = -vy / g2, tDown = Math.sqrt(Math.max(1e-3, 2 * (up + dy) / g2));
      const vx = (x - M.cx) / (tUp + tDown), h = 1 / 60;
      for (const p of pts) {
        p.px = p.x - vx * h;
        p.py = p.y - vy * h;
      }
      M.contact = false;
    }
    function* inchTo(x, speed = 30) {
      M.want = clamp(x, 28, g.W - 28);
      M.speed = speed;
      yield* until(() => M.want === null, 14);
      M.want = null;
    }
    function* down() {
      const p = perchOf(M.perchEl);
      if (!p) return;
      const dir = M.cx < (p.left + p.right) / 2 ? -1 : 1;
      yield* inchTo(dir < 0 ? p.left - 34 : p.right + 34, 34);
      yield* until(() => M.contact && !M.perchEl, 3);
    }
    const BH = {
      *inch() {
        say("il avance en se tortillant");
        face("open", "cat");
        const p = perchOf(M.perchEl);
        yield* inchTo(p ? rnd(p.left + 24, p.right - 24) : rnd(40, g.W - 40), rnd(22, 34));
        me.look.x = M.cx + rnd(-90, 90);
        me.look.y = M.cy - rnd(0, 80);
        yield* wait(rnd(0.5, 1.2));
      },
      *flop() {
        say("il s'\xE9tale, tout mou");
        face("closed", "flat");
        shape(1.38, 0.58, 0.12);
        yield* wait(0.6);
        bit("pfff", M.cx + me.face * 16, M.bottom - 30);
        yield* wait(rnd(2.5, 4));
        face("open", "cat");
        shape(1, 1);
        yield* wait(0.6);
      },
      *jiggle() {
        say("il gigote, tout content");
        face("happy", "cat");
        for (let i = 0; i < 8; i++) {
          shape(i % 2 ? 1.14 : 0.9, i % 2 ? 0.86 : 1.12);
          yield* wait(0.13);
        }
        shape(1, 1);
        yield* wait(0.5);
        face("open", "cat");
      },
      *bean() {
        say("il pousse son haricot");
        face("open", "cat");
        yield* down();
        if (!bean.vis) {
          Object.assign(bean, { vis: true, x: M.cx, y: M.cy - 20, vx: me.face * 120, vy: -200 });
          yield* wait(1);
        }
        for (let k = 0; k < 2; k++) {
          const side2 = bean.x > M.cx ? -1 : 1;
          yield* inchTo(bean.x + side2 * 27, 34);
          me.face = -side2;
          me.look.x = bean.x;
          me.look.y = bean.y;
          face("wide", "cat");
          shape(1.16, 0.84);
          yield* wait(0.18);
          shape(0.9, 1.12);
          bean.vx = me.face * rnd(90, 150);
          bean.vy = -rnd(80, 160);
          face("happy", "cat");
          yield* wait(0.25);
          shape(1, 1);
          for (let t = 0; t < 2.5 && Math.abs(bean.vx) > 5; t += yield) {
            me.look.x = bean.x;
            me.look.y = bean.y;
          }
        }
        say("\u2026 et le mange : miam");
        const side = bean.x > M.cx ? -1 : 1;
        yield* inchTo(bean.x + side * 23, 30);
        me.face = -side;
        face("wide", "o");
        M.armsT = 1;
        yield* wait(0.25);
        M.fly = { t: 0, x: bean.x, y: bean.y };
        M.beanFront = true;
        yield* until(() => !bean.vis, 1);
        M.armsT = 0;
        for (let i = 0; i < 6; i++) {
          face("happy", i % 2 ? "cat" : "chomp");
          shape(i % 2 ? 1 : 1.1, i % 2 ? 1 : 0.92);
          yield* wait(0.16);
        }
        shape(1, 1);
        bit("miam", M.cx, M.bottom - 46);
        yield* wait(1);
        say("pop ! il le recrache");
        face("wide", "o");
        shape(0.9, 1.14);
        const m = mouthPt();
        Object.assign(bean, { vis: true, x: m[0] + me.face * 4, y: m[1], vx: me.face * 150, vy: -230 });
        M.beanFront = false;
        yield* wait(0.2);
        shape(1, 1);
        face("happy", "cat");
        yield* wait(0.8);
        face("open", "cat");
      },
      *hide() {
        if (!bean.vis) return yield* BH.jiggle();
        say("il cache son haricot sous lui");
        face("open", "cat");
        yield* down();
        yield* inchTo(bean.x, 26);
        say("\u2026 et fait l'innocent");
        face("open", "smile");
        me.look.x = M.cx - me.face * 70;
        me.look.y = M.cy - 60;
        for (let i = 0; i < 3; i++) {
          bit("\u266A", M.cx + me.face * 20, M.bottom - 36);
          yield* wait(0.8);
        }
        Object.assign(bean, { x: M.cx, y: M.bottom - 4, vx: -me.face * 170, vy: -220 });
        face("wide", "o");
        shape(0.9, 1.15);
        bit("!", M.cx, M.bottom - 48);
        yield* wait(0.3);
        shape(1, 1);
        face("happy", "cat");
        yield* wait(0.8);
        face("open", "cat");
      },
      *climb() {
        const ps = g.PR.filter((p) => p.right - p.left > 80 && p.y > g.GROUND - 250 && p.y < g.GROUND - 40);
        if (M.perchEl || !ps.length) return yield* BH.inch();
        const p0 = pick(ps), under = clamp((p0.left + p0.right) / 2, 40, g.W - 40);
        say("il vise une bulle");
        face("wide", "cat");
        yield* inchTo(under + (M.cx < under ? -48 : 48), 34);
        me.face = Math.sign(under - M.cx) || 1;
        me.look.x = under;
        me.look.y = p0.y;
        shape(1.22, 0.68);
        yield* wait(0.4);
        shape(0.88, 1.16);
        const q = perchOf(p0.el);
        if (!q) return;
        say("boing !");
        jumpTo(under, q.y, 34);
        yield* wait(0.2);
        shape(1, 1);
        yield* until(() => M.contact, 3);
        face("happy", "cat");
        yield* wait(0.7);
        const r = perchOf(M.perchEl);
        if (!r) return;
        const dir = Math.random() < 0.5 ? -1 : 1, edge = dir < 0 ? r.left : r.right;
        yield* inchTo(edge - dir * 6, 24);
        say("il d\xE9gouline du bord de la bulle");
        face("closed", "smile");
        shape(1.25, 0.72, 0.05);
        yield* wait(4);
        say("\u2026 et se laisse tomber");
        shape(1, 1, 0.2);
        yield* inchTo(edge + dir * 44, 30);
        yield* until(() => M.contact && !M.perchEl, 3);
        face("wide", "o");
        shape(1.3, 0.66);
        yield* wait(0.3);
        shape(1, 1);
        face("happy", "cat");
        yield* wait(0.6);
        face("open", "cat");
      },
      *sleep() {
        say("il fond de sommeil");
        face("closed", "flat");
        shape(1.32, 0.62, 0.14);
        for (let t = 0; t < 22; t += yield) {
          M.bsy = 0.62 + Math.sin(t * 1.7) * 0.03;
          M.bsx = 1.32 - Math.sin(t * 1.7) * 0.03;
          if (Math.random() < 0.012) bit("z", M.cx + me.face * 14, M.bottom - 26);
        }
        face("open", "cat");
        shape(0.9, 1.2);
        yield* wait(0.4);
        shape(1, 1);
      }
    };
    return {
      life: [["inch", 4], ["flop", 1.6], ["jiggle", 1.2], ["bean", 2.4], ["hide", 1.2], ["climb", 1.8]],
      B: BH,
      calm() {
        M.want = null;
        M.armsT = 0;
        M.shearT = 0;
        shape(1, 1);
        S.dent.t = 0;
        me.blush.t = 0;
        if (M.fly) {
          M.fly = null;
          bean.vis = true;
          M.beanFront = false;
        }
      },
      step(dt) {
        var _a;
        const h = dt / 2, moving = M.want !== null && !me.held;
        if (moving) M.ph += dt * (M.speed / 6);
        S.sx.t = M.bsx * (moving ? 1 + 0.1 * Math.sin(M.ph) : 1);
        S.sy.t = M.bsy * (moving ? 1 - 0.1 * Math.sin(M.ph) : 1);
        S.shear.t = moving ? me.face * 0.22 * Math.sin(M.ph + 1.2) : M.shearT;
        for (const s of Object.values(S)) s.step(dt);
        M.arms = lerp(M.arms, M.armsT, 0.25);
        for (let sub = 0; sub < 2; sub++) {
          let avx = 0;
          for (const p of pts) avx += p.x - p.px;
          avx /= N;
          if (moving && M.contact) {
            const dx = ((_a = M.want) != null ? _a : M.cx) - M.cx;
            if (Math.abs(dx) < 3) M.want = null;
            else {
              me.face = Math.sign(dx);
              const surge = 0.3 + 0.7 * Math.max(0, Math.sin(M.ph)), vw = Math.sign(dx) * Math.min(M.speed, Math.abs(dx) * 3 + 6) * surge * h;
              for (const p of pts) p.px -= (vw - avx) * 0.3;
            }
          }
          for (const p of pts) {
            const vx = (p.x - p.px) * 0.99, vy = (p.y - p.py) * 0.99;
            p.px = p.x;
            p.py = p.y;
            p.x += vx;
            p.y += vy + 900 * h * h;
          }
          let cx = 0, cy = 0;
          for (const p of pts) {
            cx += p.x;
            cy += p.y;
          }
          cx /= N;
          cy /= N;
          let a = 0, bb = 0;
          for (let i = 0; i < N; i++) {
            const qx = pts[i].x - cx, qy = pts[i].y - cy, [rx, ry] = rest[i];
            a += rx * qy - ry * qx;
            bb += rx * qx + ry * qy;
          }
          let th = Math.atan2(a, bb);
          th = me.held ? clamp(th, -0.35, 0.35) : clamp(th, -0.4, 0.4) * 0.6;
          const c2 = Math.cos(th), s = Math.sin(th), k = me.held ? 0.16 : M.k;
          for (let i = 0; i < N; i++) {
            const rx = rest[i][0] * S.sx.v - S.shear.v * rest[i][1];
            let ry = rest[i][1] * S.sy.v;
            if (S.dent.v > 0.01 && ry < 0) ry += S.dent.v * 8 * Math.exp(-((cx + rx - M.dentX) ** 2) / 70);
            const p = pts[i];
            p.x += (cx + rx * c2 - ry * s - p.x) * k;
            p.y += (cy + rx * s + ry * c2 - p.y) * k;
          }
          if (M.grab >= 0) {
            const dx = (M.gx - M.ox - cx) * 0.16, dy = (M.gy - M.oy - cy) * 0.16;
            for (const p of pts) {
              p.x += dx;
              p.y += dy;
            }
          }
          let contact = false;
          for (const p of pts) {
            if (p.y > g.GROUND) {
              p.y = g.GROUND;
              contact = true;
              p.px = p.x - (p.x - p.px) * 0.5;
            }
            for (const q of g.PR) if (p.x > q.left && p.x < q.right && p.py <= q.y + 7 && p.y > q.y && p.y < q.y + 24) {
              p.y = q.y;
              contact = true;
              p.px = p.x - (p.x - p.px) * 0.5;
            }
            if (p.x < 4) p.x = 4;
            if (p.x > g.W - 4) p.x = g.W - 4;
          }
          M.contact = contact;
          M.cx = cx;
          M.cy = cy;
          M.th = th;
        }
        let by = -1e9;
        for (const p of pts) by = Math.max(by, p.y);
        M.bottom = by;
        M.perchEl = null;
        for (const q of g.PR) if (Math.abs(q.y - by) < 1.5 && M.cx > q.left && M.cx < q.right) M.perchEl = q.el;
        me.x = M.cx;
        me.y = by;
        if (M.fly) {
          M.fly.t += dt / 0.35;
          const m = mouthPt(), k = Math.min(1, M.fly.t);
          bean.x = lerp(M.fly.x, m[0], k);
          bean.y = lerp(M.fly.y, m[1], k) - Math.sin(k * Math.PI) * 14;
          if (M.fly.t >= 1) {
            M.fly = null;
            bean.vis = false;
          }
        } else if (bean.vis) {
          const py = bean.y;
          bean.vy += 900 * dt;
          bean.x += bean.vx * dt;
          bean.y += bean.vy * dt;
          if (bean.x < 5) {
            bean.x = 5;
            bean.vx = Math.abs(bean.vx) * 0.5;
          }
          if (bean.x > g.W - 5) {
            bean.x = g.W - 5;
            bean.vx = -Math.abs(bean.vx) * 0.5;
          }
          const s = landY(bean.x, py, bean.y, 3);
          if (s && bean.vy > 0) {
            bean.y = s.y - 3;
            bean.vy = bean.vy > 60 ? -bean.vy * 0.35 : 0;
            bean.vx *= Math.pow(0.2, dt);
          }
          bean.rot += bean.vx * dt / 3.5;
        }
      },
      draw() {
        const f = me.fv.v, P = pts;
        let d = `M${n(P[0].x)} ${n(P[0].y)}`;
        for (let i = 0; i < N; i++) {
          const p0 = P[(i - 1 + N) % N], p1 = P[i], p2 = P[(i + 1) % N], p3 = P[(i + 2) % N];
          d += ` C${n(p1.x + (p2.x - p0.x) / 6)} ${n(p1.y + (p2.y - p0.y) / 6)} ${n(p2.x - (p3.x - p1.x) / 6)} ${n(p2.y - (p3.y - p1.y) / 6)} ${n(p2.x)} ${n(p2.y)}`;
        }
        d += "Z";
        const ear = (i) => {
          const p = P[i], dx = p.x - M.cx, dy = p.y - M.cy, l = Math.hypot(dx, dy) || 1, x = p.x + dx / l * 2.5, y = p.y + dy / l * 2.5;
          return `<circle class="ln bd" cx="${n(x)}" cy="${n(y)}" r="6.4"/><circle class="gl" cx="${n(x)}" cy="${n(y)}" r="6.4"/>`;
        };
        const m = mouthPt();
        const arm = (i, side) => {
          const p = P[i], ex = lerp(p.x + side * 5, m[0] + side * 4, M.arms), ey = lerp(p.y + 6, m[1] + 1, M.arms), q = `M${n(p.x - side)} ${n(p.y)} Q${n(p.x + side * 5)} ${n(p.y + 1)} ${n(ex)} ${n(ey)}`;
          return `<path class="leg" stroke-width="4" d="${q}"/><path class="legin" stroke-width="1.6" d="${q}"/>`;
        };
        const fc = toWorld(f * 3 * S.sx.v, -3);
        const rig = ear(N - 2) + ear(2) + `<path class="ln bd" d="${d}"/><path class="gl" d="${d}"/>` + faceSVG(fc[0], fc[1], { s: 1.25, gap: 5.8, rot: M.th / DEG, cheeks: 0.5 }) + arm(13, -1) + arm(5, 1);
        const beanSVG = bean.vis ? `<g transform="translate(${n(bean.x)} ${n(bean.y)}) rotate(${n(bean.rot / DEG)})"><path class="tln bd" d="M-4.6 -0.6 C-4.6 -3.6 -0.8 -3.8 0.2 -2.2 C1 -1 2.4 -3.2 4 -1.8 C5.4 -0.4 4.2 3 0 3 C-3 3 -4.6 1.8 -4.6 -0.6 Z"/><path class="tgl" d="M-4.6 -0.6 C-4.6 -3.6 -0.8 -3.8 0.2 -2.2 C1 -1 2.4 -3.2 4 -1.8 C5.4 -0.4 4.2 3 0 3 C-3 3 -4.6 1.8 -4.6 -0.6 Z"/></g>` : "";
        return { shadow: shadow(M.cx, M.bottom, 22), back: M.beanFront ? "" : beanSVG, rig, front: M.beanFront ? beanSVG : "" };
      },
      hit: (x, y) => inPoly(x, y, pts) || Math.hypot(x - M.cx, y - M.cy) < 18,
      *message(bub) {
        say("un message : il sursaute");
        face("wide", "o");
        bit("!", M.cx, M.bottom - 48);
        jumpTo(M.cx, M.bottom, 26);
        yield* until(() => M.contact, 2);
        const r = perchOf(bub);
        if (!r) return;
        const mid = (r.left + r.right) / 2;
        me.look.x = mid;
        me.look.y = r.y + 10;
        if (!M.perchEl) yield* inchTo(clamp(mid + (M.cx < mid ? -60 : 60), 40, g.W - 40), 40);
        say("il s'\xE9tire pour voir");
        shape(0.84, 1.3);
        face("open", "o");
        yield* wait(2.2);
        shape(1, 1);
        face("happy", "cat");
        yield* wait(0.5);
        face("open", "cat");
      },
      *typing() {
        say("elle \xE9crit : il s'allonge pour voir");
        yield* down();
        yield* inchTo(70, 38);
        me.face = 1;
        me.look.x = 60;
        me.look.y = g.H + 20;
        face("wide", "cat");
        for (let i = 0; i < 6; i++) {
          shape(0.86, 1.26);
          M.shearT = i % 2 ? 0.25 : -0.25;
          yield* wait(0.5);
        }
        M.shearT = 0;
        shape(1, 1);
        face("open", "cat");
      },
      *petted(x) {
        say("on appuie dessus : il s'enfonce, ravi");
        M.dentX = x;
        S.dent.t = 1;
        face("happy", "cat");
        me.blush.t = 1;
        bit("mmh", x, M.bottom - 46);
        yield* wait(0.45);
        S.dent.t = 0;
        yield* wait(0.25);
        yield* BH.jiggle();
        me.blush.t = 0;
      },
      grab(x, y) {
        let best = 0, bd = 1e9;
        pts.forEach((p, i) => {
          const d = Math.hypot(p.x - x, p.y - y);
          if (d < bd) {
            bd = d;
            best = i;
          }
        });
        M.grab = best;
        M.gx = x;
        M.gy = y;
        M.ox = x - M.cx;
        M.oy = y - M.cy;
        M.want = null;
        shape(0.9, 1.14);
        face("wide", "o");
        say("port\xE9 : il pend un peu, tout mou");
      },
      drag(x, y) {
        M.gx = x;
        M.gy = y;
      },
      *drop() {
        M.grab = -1;
        shape(1, 1);
        for (const p of pts) {
          p.px = p.x - clamp(p.x - p.px, -6, 6);
          p.py = p.y - clamp(p.y - p.py, -6, 6);
        }
        say("l\xE2ch\xE9 : splatch");
        yield* until(() => M.contact, 4);
        face("closed", "flat");
        shape(1.3, 0.65);
        yield* wait(0.35);
        shape(1, 1);
        face("happy", "cat");
        yield* wait(0.7);
        face("open", "cat");
      },
      toyHue: 355
    };
  };

  // ../../../../../../home/user/alex-lou/usy2/frontend/src/features/messages/cybwuji/companion/bulle.ts
  var make4 = (c) => {
    const { g, me, hold, follow, face, wait, until, bit, faceSVG, shadow, perchOf } = c;
    const say = (_what) => {
    };
    const S = { swing: new Spring(0, 70, 7), sq: new Spring(0, 220, 13), crouch: new Spring(0, 140, 15), aL: new Spring(0.35, 80, 8), aR: new Spring(0.35, 80, 8), wag: new Spring(0, 90, 5), tilt: new Spring(0, 70, 9) };
    const B = { ground: true, perchEl: null, want: null, talk: null, wag: 0, hands: null, hL: [0, 0], hR: [0, 0], feet: [[0, 0], [0, 0]] };
    const L = { x: 290, y: g.GROUND - 4, vx: 0, vy: 0, rot: 0, flap: new Spring(0, 120, 12), held: false, ground: true, seed: rnd(0, 6) };
    me.x = 150;
    me.y = g.GROUND;
    me.look = { x: 290, y: g.GROUND - 20 };
    B.feet = [[me.x - 5, g.GROUND], [me.x + 5, g.GROUND]];
    B.hL = [me.x - 19, g.GROUND - 26];
    B.hR = [me.x + 19, g.GROUND - 26];
    const surf = () => {
      var _a, _b;
      return (_b = (_a = perchOf(B.perchEl)) == null ? void 0 : _a.y) != null ? _b : g.GROUND;
    };
    const talk = (txt, life = 1.1) => B.talk = { txt, t: 0, life };
    function body() {
      const f = me.fv.v, sx = 1 + S.sq.v * 0.045, sy = 1 - S.sq.v * 0.045;
      const hipY = me.y - 9 * (1 - S.crouch.v * 0.65) - 1, w = 34 * sx, h = 26 * sy, bx = me.x, by = hipY - h / 2;
      return { f, w, h, bx, by, hipY, top: by - h / 2 };
    }
    function jump(x, y, el, apex = 16) {
      const dy = y - me.y, up = Math.max(apex, -dy + apex * 0.6);
      const vy = -Math.sqrt(2 * G * up), tUp = -vy / G, tDown = Math.sqrt(Math.max(1e-3, 2 * (up + dy) / G));
      me.vy = vy;
      me.vx = (x - me.x) / (tUp + tDown);
      B.ground = false;
      B.perchEl = null;
      B.want = el;
      if (Math.abs(me.vx) > 5) me.face = Math.sign(me.vx);
      S.sq.kick(-45);
    }
    function land(p) {
      B.ground = true;
      B.perchEl = p ? p.el : null;
      me.y = p ? p.y : g.GROUND;
      S.sq.kick(Math.min(150, me.vy * 0.32));
      me.vy = 0;
      me.vx = 0;
      B.want = null;
    }
    function* hopTo(x, fast = false) {
      B.wag = 1;
      for (let k = 0; k < 24; k++) {
        const p = perchOf(B.perchEl);
        const to = p ? clamp(x, p.x0 + 4, p.x1 - 4) : clamp(x, 22, g.W - 22), dx = to - me.x;
        if (Math.abs(dx) < 3) break;
        me.face = Math.sign(dx);
        S.crouch.t = 1;
        S.sq.t = 3;
        yield* wait(fast ? 0.07 : 0.12);
        S.crouch.t = 0;
        S.sq.t = 0;
        jump(me.x + clamp(dx, fast ? -42 : -30, fast ? 42 : 30), surf(), B.perchEl, fast ? 13 : rnd(10, 18));
        yield* until(() => B.ground, 2);
        yield* wait(fast ? 0.02 : rnd(0.04, 0.12));
      }
      B.wag = 0;
    }
    function* hopDown() {
      const p = perchOf(B.perchEl);
      if (!p) return;
      const dir = me.x < (p.x0 + p.x1) / 2 ? -1 : 1, edge = dir < 0 ? p.x0 : p.x1;
      yield* hopTo(edge - dir * 3);
      me.face = dir;
      me.look.x = me.x + dir * 30;
      me.look.y = g.GROUND;
      S.crouch.t = 0.8;
      yield* wait(0.2);
      S.crouch.t = 0;
      jump(clamp(edge + dir * 34, 24, g.W - 24), g.GROUND, null, 12);
      yield* until(() => B.ground, 3);
    }
    const BH = {
      *hop() {
        say("elle sautille");
        face("open", "smile");
        const p = perchOf(B.perchEl);
        yield* hopTo(p ? rnd(p.x0, p.x1) : rnd(40, g.W - 40));
        me.look.x = me.x + rnd(-90, 90);
        me.look.y = me.y - rnd(10, 90);
        yield* wait(rnd(0.4, 1));
      },
      *chatter() {
        say("elle bavarde toute seule");
        face("happy", "laugh");
        for (const w of [pick(["bla", "bla bla"]), pick(["!", "?!"]), pick(["hihi", "oh !"]), pick(["\u266A", "bla"])]) {
          talk(w, 0.9);
          S.aR.t = 2.6;
          S.sq.kick(40);
          B.wag = 1;
          me.eyes = pick(["happy", "open", "wide"]);
          yield* wait(0.35);
          S.aR.t = 0.35;
          yield* wait(0.5);
        }
        B.wag = 0;
        face("open", "smile");
      },
      *letter() {
        if (B.perchEl) yield* hopDown();
        if (!L.ground) yield* until(() => L.ground, 4);
        say("elle va chercher sa lettre");
        face("wide", "o");
        me.look.x = L.x;
        me.look.y = L.y;
        yield* hopTo(L.x + (L.x > me.x ? -12 : 12));
        me.face = Math.sign(L.x - me.x) || 1;
        S.crouch.t = 1;
        B.hands = "down";
        yield* wait(0.35);
        L.held = true;
        B.hands = "up";
        S.crouch.t = 0;
        face("happy", "smile");
        talk("!");
        yield* wait(0.4);
        say("elle la porte fi\xE8rement au-dessus de sa t\xEAte");
        yield* hopTo(rnd(50, g.W - 50));
        say("elle l'ouvre");
        B.hands = "front";
        L.flap.t = 1;
        face("open", "o");
        yield* wait(0.6);
        say("elle la lit");
        me.eyes = "open";
        me.mouth = "smile";
        for (let i = 0; i < 4; i++) {
          me.look.x = L.x + (i % 2 ? 30 : -30);
          me.look.y = L.y + 10;
          yield* wait(0.35);
        }
        talk("\u2661");
        face("happy", "smile");
        B.wag = 1;
        me.blush.t = 1;
        yield* wait(0.9);
        say("elle la relance en l'air");
        L.flap.t = 0;
        B.hands = "up";
        yield* wait(0.25);
        L.held = false;
        L.ground = false;
        L.vx = me.face * rnd(20, 50);
        L.vy = -340;
        B.hands = null;
        S.aL.t = S.aR.t = 2.8;
        S.sq.kick(50);
        yield* wait(0.3);
        S.aL.t = S.aR.t = 0.35;
        B.wag = 0;
        me.blush.t = 0;
        for (let t = 0; !L.ground && t < 4; t += yield) {
          me.look.x = L.x;
          me.look.y = L.y;
        }
        face("open", "smile");
      },
      *climb() {
        const ps = g.PR.filter((p2) => p2.x1 - p2.x0 > 50 && p2.y > 40 && p2.y > g.GROUND - 330 && p2.y < g.GROUND - 40);
        if (B.perchEl || !ps.length) return yield* BH.hop();
        const p0 = pick(ps), under = clamp(lerp(p0.x0, p0.x1, Math.random() < 0.5 ? 0.2 : 0.8), 30, g.W - 30);
        say("elle vise une bulle");
        face("wide", "smile");
        yield* hopTo(under + (me.x < under ? -32 : 32));
        me.face = Math.sign(under - me.x) || 1;
        me.look.x = under;
        me.look.y = p0.y - 10;
        S.crouch.t = 1;
        S.sq.t = 3;
        for (let i = 0; i < 4; i++) {
          S.tilt.t = i % 2 ? 4 : -4;
          yield* wait(0.1);
        }
        S.tilt.t = 0;
        S.crouch.t = 0;
        S.sq.t = 0;
        const p = perchOf(p0.el);
        if (!p) return;
        say("hop !");
        jump(under, p.y, p.el, 22);
        yield* until(() => B.ground, 3);
        if (!B.perchEl) return;
        face("happy", "smile");
        talk("!");
        yield* hopTo(rnd(p.x0 + 8, p.x1 - 8));
        const q = perchOf(B.perchEl);
        if (!q) return;
        const dir = Math.random() < 0.5 ? -1 : 1;
        yield* hopTo(dir < 0 ? q.x0 : q.x1);
        me.face = dir;
        say("elle se penche pour lire par-dessus");
        S.tilt.t = dir * 28;
        me.look.x = me.x + dir * 30;
        me.look.y = me.y + 60;
        face("open", "o");
        yield* wait(1.4);
        talk("?!");
        face("happy", "laugh");
        yield* wait(1.2);
        S.tilt.t = 0;
        face("open", "smile");
        yield* wait(0.4);
        yield* hopDown();
      },
      *sit(long = rnd(2.5, 4.5)) {
        say("elle s'assoit et regarde autour");
        S.crouch.t = 1;
        face("open", "smile");
        for (let t = 0; t < long; t += yield) {
          if (Math.random() < 0.02) {
            me.look.x = rnd(0, g.W);
            me.look.y = rnd(0, g.H);
          }
          if (Math.random() < 0.01) talk(pick(["?", "\u266A", "hm"]));
        }
        S.crouch.t = 0;
      },
      *sleep() {
        say("elle se d\xE9gonfle doucement : elle dort");
        face("closed", "flat");
        S.crouch.t = 1;
        B.talk = null;
        for (let t = 0; t < 22; t += yield) {
          S.sq.t = 3.5 + Math.sin(t * 1.7);
          if (Math.random() < 0.012) bit("z", me.x + me.face * 14, me.y - 44);
        }
        S.sq.t = 0;
        S.crouch.t = 0;
        face("open", "smile");
        talk("!");
        yield* wait(0.5);
      }
    };
    return {
      life: [["hop", 4], ["chatter", 2], ["letter", 2.4], ["climb", 2], ["sit", 2]],
      B: BH,
      calm() {
        B.hands = null;
        B.wag = 0;
        S.crouch.t = 0;
        S.tilt.t = 0;
        S.sq.t = 0;
        me.blush.t = 0;
        L.flap.t = 0;
        if (L.held) {
          L.held = false;
          L.ground = false;
          L.vy = -60;
        }
      },
      step(dt, t) {
        if (me.held) {
          follow(dt, 160, 20);
          S.swing.t = clamp(me.vx * 0.06, -24, 24);
        } else {
          S.swing.t = 0;
          if (B.ground) {
            const p = perchOf(B.perchEl);
            if (B.perchEl && !p) B.perchEl = null;
            me.y = p ? p.y : g.GROUND;
            if (p && (me.x < p.x0 - 6 || me.x > p.x1 + 6)) {
              B.ground = false;
              B.perchEl = null;
              me.vy = 0;
              B.want = null;
            }
          } else {
            const py = me.y;
            me.vy += G * dt;
            me.x += me.vx * dt;
            me.y += me.vy * dt;
            if (me.vy > 0) {
              for (const p of g.PR) if (me.x > p.x0 - 6 && me.x < p.x1 + 6 && me.y >= p.y && py <= p.y + 7 && (B.want === p.el || B.want === "any")) {
                land(p);
                break;
              }
              if (!B.ground && me.y >= g.GROUND) land(null);
            }
          }
          me.x = clamp(me.x, 20, g.W - 20);
        }
        if (!B.hands) {
          if (me.held) {
            S.aL.t = 2.5 + Math.sin(t * 5) * 0.15;
            S.aR.t = 2.5 + Math.sin(t * 5 + 1.5) * 0.15;
          } else if (!B.ground) S.aL.t = S.aR.t = me.vy < 0 ? 2.4 : 1.5;
          else if (S.aL.t > 2) S.aL.t = S.aR.t = 0.35;
        }
        S.wag.t = B.wag ? Math.sin(t * 17) : 0;
        for (const s of Object.values(S)) s.step(dt);
        L.flap.step(dt);
        if (B.talk && (B.talk.t += dt) > B.talk.life) B.talk = null;
        const b = body();
        if (L.held) {
          if (B.hands === "front") {
            L.x = b.bx + b.f * 15;
            L.y = b.by + 3;
          } else {
            L.x = b.bx;
            L.y = b.top - 6;
          }
          L.rot = lerp(L.rot, 0, 0.3);
        } else if (!L.ground) {
          L.vy += (L.vy < 0 ? 900 : 380) * dt;
          if (L.vy > 75) L.vy = lerp(L.vy, 75, 0.2);
          L.vx = lerp(L.vx, Math.sin(t * 3.6 + L.seed) * 50, 0.06);
          L.x = clamp(L.x + L.vx * dt, 12, g.W - 12);
          L.y += L.vy * dt;
          L.rot = lerp(L.rot, Math.sin(t * 3.6 + L.seed) * 0.6, 0.15);
          if (L.y >= g.GROUND - 4) {
            L.y = g.GROUND - 4;
            L.ground = true;
            L.vx = L.vy = 0;
          }
        } else {
          L.rot = lerp(L.rot, 0, 0.2);
          L.y = g.GROUND - 4;
        }
        for (const i of [0, 1]) {
          const side = i ? 1 : -1;
          let tx, ty;
          if (me.held) {
            tx = b.bx + side * 5.5 + Math.sin(t * 6 + i * Math.PI) * 1.5;
            ty = b.hipY + 9.5 - Math.max(0, Math.sin(t * 6 + i * Math.PI)) * 2.5;
          } else if (!B.ground) {
            tx = b.bx + side * 4.5 - me.vx * 0.015;
            ty = b.hipY + 6;
          } else {
            tx = me.x + side * 5.5 + b.f * 1.2;
            ty = surf();
          }
          B.feet[i][0] = lerp(B.feet[i][0], tx, 0.6);
          B.feet[i][1] = lerp(B.feet[i][1], ty, 0.6);
        }
        for (const i of [0, 1]) {
          const side = i ? 1 : -1, a = i ? S.aR.v : S.aL.v, sx = side < 0 ? b.bx - b.w / 2 + 1.5 : b.bx + b.w / 2 - 1.5, sy = b.by + 2;
          let tx, ty;
          if (B.hands === "up" || B.hands === "front") {
            tx = L.x + side * 7;
            ty = L.y + 1;
          } else if (B.hands === "down") {
            tx = L.x + side * 6;
            ty = L.y;
          } else {
            tx = sx + side * Math.sin(a) * 10;
            ty = sy + Math.cos(a) * 10;
          }
          const hd = i ? B.hR : B.hL;
          hd[0] = lerp(hd[0], tx, 0.5);
          hd[1] = lerp(hd[1], ty, 0.5);
        }
      },
      draw(t) {
        const b = body(), f = b.f, x0 = b.bx - b.w / 2, x1 = b.bx + b.w / 2, y0 = b.top, y1 = b.by + b.h / 2, rr = Math.min(9, b.h / 2);
        const tx = b.bx - f * b.w * 0.12, tip = [tx - f * 4.5 + S.wag.v * 3.5, y1 + 6.5];
        const d = `M${n(x0 + rr)} ${n(y0)} H${n(x1 - rr)} Q${n(x1)} ${n(y0)} ${n(x1)} ${n(y0 + rr)} V${n(y1 - rr)} Q${n(x1)} ${n(y1)} ${n(x1 - rr)} ${n(y1)} H${n(tx + 3.6)} L${n(tip[0])} ${n(tip[1])} L${n(tx - 3.6)} ${n(y1)} H${n(x0 + rr)} Q${n(x0)} ${n(y1)} ${n(x0)} ${n(y1 - rr)} V${n(y0 + rr)} Q${n(x0)} ${n(y0)} ${n(x0 + rr)} ${n(y0)} Z`;
        const leg = (i) => {
          const side = i ? 1 : -1, hx = b.bx + side * 5 + f, hy = b.hipY - 3, [fx2, fy2] = B.feet[i];
          const [kx, ky, ex, ey] = ik(hx, hy, fx2, fy2 - 1.2, 5.2, 5.6, -Math.sign(f || 1));
          const p = `M${n(hx)} ${n(hy)} L${n(kx)} ${n(ky)} L${n(ex)} ${n(ey)}`;
          return `<path class="leg" stroke-width="5.4" d="${p}"/><path class="legin" stroke-width="2.2" d="${p}"/><ellipse class="ln gl" cx="${n(ex + f * 1.3)}" cy="${n(ey + 0.2)}" rx="3.3" ry="2"/>`;
        };
        const arm = (i) => {
          const side = i ? 1 : -1, sx = side < 0 ? x0 + 1.5 : x1 - 1.5, sy = b.by + 2, [hx, hy] = i ? B.hR : B.hL, cx = (sx + hx) / 2 + side * 2.5, cy = (sy + hy) / 2 + 2;
          const p = `M${n(sx)} ${n(sy)} Q${n(cx)} ${n(cy)} ${n(hx)} ${n(hy)}`;
          return `<path class="leg" stroke-width="4" d="${p}"/><path class="legin" stroke-width="1.5" d="${p}"/><circle class="ln gl" stroke-width="1.6" cx="${n(hx)}" cy="${n(hy)}" r="1.9"/>`;
        };
        let tb = "";
        if (B.talk) {
          const k = clamp(B.talk.t / 0.15, 0, 1), fade = clamp((B.talk.life - B.talk.t) / 0.2, 0, 1), txt = B.talk.txt;
          const bw = txt === "\u2026" ? 24 : 10 + txt.length * 5.6, cx = b.bx + f * 13, cy = y0 - 12;
          const inner = txt === "\u2026" ? [0, 1, 2].map((j) => `<circle class="fl" cx="${-6 + j * 6}" cy="${n(-Math.max(0, Math.sin(t * 9 - j * 0.9)) * 2)}" r="1.6"/>`).join("") : `<text text-anchor="middle" y="3.2">${txt}</text>`;
          tb = `<g transform="translate(${n(cx)} ${n(cy)}) scale(${n(k)})" opacity="${n(fade)}"><rect class="ln bd" stroke-width="1.6" x="${n(-bw / 2)}" y="-7.5" width="${n(bw)}" height="15" rx="7.5"/><path class="ln" stroke-width="1.6" d="M${n(-f * 3)} 7.5 l${n(-f * 3)} 4.5"/>${inner}</g>`;
        }
        const v = L.flap.v;
        const letter = `<g transform="translate(${n(L.x)} ${n(L.y)}) rotate(${n(L.rot / DEG)})">` + (v > 0.05 ? `<rect class="tln tgl" x="-5.5" y="${n(-3 - 6 * v)}" width="11" height="8" rx="1"/><path class="tln" stroke-width="1" d="M-3.5 ${n(-1 - 6 * v)} h7 M-3.5 ${n(1.2 - 6 * v)} h5"/>` : "") + `<rect class="tln bd" x="-7.5" y="-4.5" width="15" height="10" rx="1.6"/><rect class="tgl" x="-7.5" y="-4.5" width="15" height="10" rx="1.6"/><path class="tln" d="M-7.5 -4.5 L0 ${n(lerp(1.2, -11, v))} L7.5 -4.5"/>` + (v < 0.3 ? `<path class="tfl" d="M0 1.8 l-1.8 -1.7 a1.05 1.05 0 0 1 1.8 -1.2 a1.05 1.05 0 0 1 1.8 1.2 z"/>` : "") + `</g>`;
        const upper = `<g transform="rotate(${n(S.tilt.v)} ${n(b.bx)} ${n(b.hipY)})"><path class="ln bd" d="${d}"/><path class="gl" d="${d}"/>${faceSVG(b.bx + f * 3, b.by - 1, { s: 1.15, gap: 5 })}${arm(0)}${arm(1)}</g>`;
        return { shadow: shadow(me.x, me.y, 15), back: L.held ? "" : letter, rig: `<g transform="rotate(${n(S.swing.v)} ${n(b.bx)} ${n(b.top)})">${leg(0)}${leg(1)}${upper}${tb}</g>`, front: L.held ? letter : "" };
      },
      hit: (x, y) => {
        const b = body();
        return Math.abs(x - b.bx) < b.w / 2 + 8 && Math.abs(y - b.by) < b.h / 2 + 10;
      },
      *message(bub) {
        say("un message ! elle saute dessus");
        face("wide", "o");
        talk("!");
        const p0 = perchOf(bub);
        if (!p0) return;
        me.look.x = (p0.x0 + p0.x1) / 2;
        me.look.y = p0.y;
        yield* wait(0.4);
        if (B.perchEl && B.perchEl !== bub) yield* hopDown();
        if (B.perchEl !== bub) {
          const p = perchOf(bub);
          if (!p || p.y < g.GROUND - 330) return;
          const under = clamp((p.x0 + p.x1) / 2 + rnd(-20, 20), 30, g.W - 30);
          yield* hopTo(under + (me.x < under ? -30 : 30), true);
          me.face = Math.sign(under - me.x) || 1;
          S.crouch.t = 1;
          yield* wait(0.18);
          S.crouch.t = 0;
          const q = perchOf(bub);
          if (!q) return;
          jump(under, q.y, q.el, 20);
          yield* until(() => B.ground, 3);
        }
        face("happy", "laugh");
        B.wag = 1;
        for (let i = 0; i < 3; i++) {
          const q = perchOf(bub);
          if (!q || B.perchEl !== bub) break;
          jump(me.x, q.y, q.el, 9);
          yield* until(() => B.ground, 2);
        }
        talk("coucou !", 1.4);
        yield* wait(1.6);
        B.wag = 0;
        face("open", "smile");
      },
      *typing() {
        say("elle \xE9crit : Bulle fait les petits points avec elle");
        if (B.perchEl) yield* hopDown();
        yield* hopTo(70, true);
        me.face = 1;
        me.look.x = 60;
        me.look.y = g.H + 20;
        face("wide", "smile");
        talk("\u2026", 3.4);
        for (let i = 0; i < 6; i++) {
          S.tilt.t = i % 2 ? 8 : -8;
          yield* wait(0.5);
        }
        S.tilt.t = 0;
        face("open", "smile");
      },
      *petted() {
        say("chatouill\xE9e : elle glousse");
        talk("hihi", 1.2);
        face("happy", "laugh");
        me.blush.t = 1;
        B.wag = 1;
        for (let i = 0; i < 4; i++) {
          S.tilt.t = i % 2 ? 8 : -8;
          S.sq.kick(30);
          yield* wait(0.18);
        }
        S.tilt.t = 0;
        B.wag = 0;
        yield* wait(0.5);
        me.blush.t = 0;
        face("open", "smile");
      },
      grab() {
        B.ground = false;
        B.perchEl = null;
        face("wide", "o");
        talk("h\xE9 !", 1.5);
        say("attrap\xE9e par le haut : elle gigote des pattes");
      },
      drag(x, y) {
        hold.x = x;
        hold.y = y + 36;
      },
      *drop() {
        me.vx = clamp(me.vx, -260, 260);
        me.vy = clamp(me.vy, -400, 250);
        B.want = "any";
        say("l\xE2ch\xE9e : elle retombe sur ses pattes");
        yield* until(() => B.ground, 4);
        talk("ouf");
        face("happy", "smile");
        yield* wait(0.8);
        face("open", "smile");
      },
      toyHue: 32
    };
  };

  // entry.ts
  window.CybwujiMakes = { nuage: make, luna: make2, mochi: make3, bulle: make4 };
})();
