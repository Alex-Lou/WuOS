/* WuOS — la scène « Méduses » de Nyx avec, en plus, la méduse compagnon (Personnaliser › compagnon,
 * thème Méduses). theme-meduses.js reste tel que Nyx l'a fait : ici une copie, ses 7 méduses à
 * l'identique, plus une 8e qui a un visage de lumière et que son petit esprit (plus bas) promène.
 * Chargée seulement quand la compagnon est là (#meduses-compagnon). */
/* La méduse compagnon : son petit esprit (en pixels d'écran). La scène la dessine avec le même
 * nuage de lumière que les sept autres ; ici, elle décide où nager, quoi regarder, quand sourire. */
(function () {
  'use strict';
  // One bridge for every companion's file (all are loaded; only the scene's own companion lives: window.companionNow).
  const LINK = window.companionLink || (window.companionLink = { apps: [], dock: 0 });
  window.companionHome = (apps, dock) => { LINK.apps = apps.map(a => ({ k: a[0], left: a[1], top: a[2], width: a[3], height: a[4] })); LINK.dock = dock; };
  window.companionTap = (x, y) => { const C = window.companionNow; if (C && C.poke) C.poke(x, y); };
  window.companionGrab = (x, y, sure) => { const C = window.companionNow; return !!(C && C.grab && C.grab(x, y, sure)); };
  window.companionDrag = (x, y) => { const C = window.companionNow; if (C && C.drag) C.drag(x, y); };
  window.companionDrop = () => { const C = window.companionNow; if (C && C.drop) C.drop(); };
  // Where he is, for WuOS to know whether a finger lands on him (only one that can be taken).
  window.companionWhere = () => { const C = window.companionNow; return C && C.grab ? [Math.round(C.x), Math.round(C.y)] : null; };
  const rnd = Math.random, clamp = (v, a, b) => Math.max(a, Math.min(b, v)), lerp = (a, b, t) => a + (b - a) * t;
  window.MeduseCompagnon = {
    create(scene) {
      const W = () => innerWidth, H = () => innerHeight;
      const C = {
        sx: W() * .5, sy: H() * .62, vx: 0, vy: 0, wvx: 0, wvy: 0, face: new Float32Array([1, 0, 0, 0]),
        mode: 'swim', mt: 0, step: 0, tx: 0, ty: 0, auto: true, blinkT: 2, blinkAt: 0, happyT: 0, look: 0, app: null,
        set(m) { this.mode = m; this.mt = 0; this.step = 0; this.app = null; window.dispatchEvent(new CustomEvent('meduse', { detail: m })); },
        apps() { return LINK.apps; },
        rect(a) { return LINK.apps.find(b => b.k === a.k) || a; },   // where it is now (the home scrolls)
        dockTop() { return LINK.dock || H() - 90; },
        pick(a) { return a[Math.floor(rnd() * a.length)]; },
        poke(x, y) {
          if (Math.hypot(x - this.sx, y - (this.sy - 20)) > 80) return;
          // shy: a quick contraction away from the finger, eyes shut, then a smile looking back
          const d = Math.hypot(this.sx - x, this.sy - y) + 1;
          this.vx = (this.sx - x) / d * 260; this.vy = (this.sy - y) / d * 200 - 120; this.set('shy');
        },
        next() { this.set(this.auto ? this.pick(['swim', 'swim', 'visit', 'peek', 'dance', 'rest']) : this.mode); },
        update(j, t, dt, f) {
          this.mt += dt;
          const cyc = (t * scene.RATE + j.ph) % 1, c = (cyc < .16 ? cyc / .16 : 1) * (cyc < .16 ? 1 : 1 - clamp((cyc - .16) / .56, 0, 1));
          let speed = 70, open = 1, happy = 0, mouth = 0, pulse = .25 + 1.3 * c;
          const top = 70, bottom = this.dockTop() - 40;
          switch (this.mode) {
            case 'swim':
              if (this.step === 0) { this.tx = 40 + rnd() * (W() - 80); this.ty = top + 60 + rnd() * (bottom - top - 120); this.step = 1; }
              if (Math.hypot(this.tx - this.sx, this.ty - this.sy) < 30 || this.mt > 9) this.next();
              break;
            case 'visit': {   // to an app: above it, the tentacles flowing over it, a smile
              if (!this.app) { const a = this.apps(); this.app = a.length ? this.pick(a) : null; if (!this.app) { this.next(); break; } }
              const r = this.rect(this.app); this.tx = r.left + r.width / 2; this.ty = r.top - 26;
              if (this.step === 0 && Math.hypot(this.tx - this.sx, this.ty - this.sy) < 22) { this.step = 1; this.mt = 0; }
              if (this.step === 1) { speed = 18; happy = 1; if (this.mt > 3.5) this.next(); }
              break; }
            case 'peek': {    // hides behind an app, then a peek round its side, « coucou »
              if (!this.app) { const a = this.apps(); this.app = a.length ? this.pick(a) : null; if (!this.app) { this.next(); break; } this.side = rnd() < .5 ? -1 : 1; }
              const r = this.rect(this.app), cx = r.left + r.width / 2, cy = r.top + r.height / 2 + 14;
              if (this.step === 0) { this.tx = cx; this.ty = cy; if (Math.hypot(cx - this.sx, cy - this.sy) < 10) { this.step = 1; this.mt = 0; } }
              else if (this.step === 1) { speed = 10; open = .2; if (this.mt > 1.4) { this.step = 2; this.mt = 0; } }
              else { this.tx = cx + this.side * r.width * .55; this.ty = cy - 6; speed = 30; this.look = -this.side; happy = this.mt > .6 ? 1 : 0;
                if (this.mt > .7 && !this.said) { this.said = 1; window.dispatchEvent(new CustomEvent('meduse-say', { detail: { t: 'coucou !', x: this.sx, y: this.sy - 70 } })); }
                if (this.mt > 3) { this.said = 0; this.next(); } }
              break; }
            case 'dance':     // round and round, quick pulses, happy
              this.tx = W() / 2 + Math.cos(this.mt * 1.6) * Math.min(120, W() * .3); this.ty = (top + bottom) / 2 + Math.sin(this.mt * 3.2) * 60;
              speed = 150; happy = 1; pulse = .6 + 1.4 * c; if (this.mt > 7) this.next(); break;
            case 'rest':      // sinks gently above the dock, eyes shut, slow breaths
              this.tx = clamp(this.sx, 60, W() - 60); this.ty = bottom - 10; speed = 26; pulse = .2 + .4 * c;
              if (Math.abs(this.ty - this.sy) < 20) open = 0; if (this.mt > 12) this.next(); break;
            case 'shy':
              open = this.mt < .5 ? 0 : 1; happy = this.mt > 1 ? 1 : 0; mouth = this.mt < .5 ? .6 : 0;
              this.tx = this.sx; this.ty = this.sy; if (this.mt > 2.4) this.next(); break;
          }
          // swimming: steered towards its target, pushed in rhythm with its contractions
          if (this.mode !== 'shy' || this.mt > .6) {
            const dx = this.tx - this.sx, dy = this.ty - this.sy, d = Math.hypot(dx, dy) + 1e-3, want = Math.min(speed, d * 1.6) * pulse;
            this.vx = lerp(this.vx, dx / d * want, 1 - Math.exp(-dt * 2.2)); this.vy = lerp(this.vy, dy / d * want, 1 - Math.exp(-dt * 2.2));
          } else { this.vx *= Math.exp(-dt * 2); this.vy *= Math.exp(-dt * 2); }
          this.sx = clamp(this.sx + this.vx * dt, 30, W() - 30); this.sy = clamp(this.sy + this.vy * dt, top, bottom + 30);
          // its eyes: a blink now and then, a look where it swims
          this.blinkT -= dt; if (this.blinkT < 0) { this.blinkT = 2.5 + rnd() * 4; this.blinkAt = .16; }
          const blink = this.blinkAt > 0 ? (this.blinkAt -= dt, Math.abs(this.blinkAt - .08) / .08) : 1;
          this.look = lerp(this.look, clamp(this.vx / 90, -1, 1), 1 - Math.exp(-dt * 3));
          this.face[0] = open * blink; this.face[1] = happy; this.face[2] = this.look; this.face[3] = mouth;
          // into the scene's world (its plane z), its speed there for the tilt and the trailing tentacles
          const p = scene.finger(this.sx, this.sy, j.z);
          j.vx = lerp(j.vx, (p[0] - j.x) / Math.max(dt, 1e-3), .2); j.vy = lerp(j.vy, (p[1] - j.y) / Math.max(dt, 1e-3), .2);
          // its speed as the scene sees it, kept gentle: the tentacles trail, they never stream out flat
          const sp = Math.hypot(j.vx, j.vy), mx = .7; if (sp > mx) { j.vx *= mx / sp; j.vy *= mx / sp; }
          j.x = p[0]; j.y = p[1];
        },
      };
      window.MeduseCompagnonNow = C; window.companionNow = C;
      return C;
    },
  };
})();

/* Nyx — Nouvel onglet : thème 3D « Méduses » — 7 méduses bioluminescentes
 * (ombrelle pulsante, festons, cœur à 4 lobes, bras buccaux, tentacules à
 * onde retardée), neige marine, rayons venus de la surface. Seules les 7
 * positions / vitesses passent du JS au GPU (uniformes).
 * Thème clair : mélange normal, cœurs plus grands et plus foncés (uInk). */
(function () {
    'use strict';
    const NJ = 8;          // 7 du décor + la méduse compagnon (indice 7)
    const CJ = 7;
    window.NyxNT.scene3d({
        id: 'meduses-compagnon', name: 'Méduses (compagnon)', seed: 9,
        hint: 'Approche le doigt : les méduses s\'écartent · touche l\'eau pour une onde de lumière',
        thumb(g, s, p) {
            for (const [x, y, r, c] of [[.36, .4, .17, p.a], [.7, .62, .12, p.b]]) {
                const cx = x * s, cy = y * s, R = r * s;
                const gr = g.createRadialGradient(cx, cy, 0, cx, cy, R * 1.6);
                gr.addColorStop(0, p.css(c, .35)); gr.addColorStop(1, p.css(c, 0));
                g.fillStyle = gr; g.fillRect(0, 0, s, s);
                g.strokeStyle = p.css(c, .9); g.lineWidth = 1.2;
                g.beginPath(); g.ellipse(cx, cy, R, R * .8, 0, Math.PI, 0); g.stroke();
                g.lineWidth = .9;
                for (let k = 0; k < 5; k++) {
                    const tx = cx - R * .8 + k * R * .4; g.beginPath(); g.moveTo(tx, cy);
                    for (let j = 1; j <= 8; j++) g.lineTo(tx + Math.sin(j * .9 + k) * R * .12, cy + j * R * .2);
                    g.strokeStyle = p.css(c, .55); g.stroke();
                }
            }
        },
        create(S) {
            const { gl, K, M, G, rnd, ease, clamp } = S;
            return {
                fog: new Float32Array([5.5, .1, .14]),
                bg: S.bgParams({ glow: new Float32Array([.15, 1.05, .9, .2]), glowRole: 'b', fx: new Float32Array([.13, 0, 0, 0]), grad: new Float32Array([-1, 1.1]) }),
                J: [], uJ: new Float32Array(32), uJV: new Float32Array(32), rip: new Float32Array([0, 0, 0, 99]), CAMZ: 7.5, RATE: .42, fov: 1,
                build() {
                    for (let i = 0; i < NJ; i++) {
                        if (i === CJ) { this.J.push({ x: 0, y: -1, z: 1.6, vx: 0, vy: 0, vz: 0, s: .34, ph: .3 }); continue; }
                        const z = -3.6 + i / (CJ - 1) * 4.6 + (rnd() - .5) * .6;
                        const hh = Math.tan(.5) * (this.CAMZ - z);   // abscisses en quinconce, hauteurs étagées
                        this.J.push({ x: (((i * .618 + .2) % 1) - .5) * hh * .78, y: -hh + (i * .43 % 1) * hh * 1.9, z, vx: 0, vy: .2, vz: 0, s: .5 + rnd() * .3, ph: rnd() });
                    }
                    // aD = (méduse, genre, u, v), aR = aléa
                    const D = [], add = (j, kind, u, v) => D.push(j, kind, u, v, rnd());
                    for (let j = 0; j < NJ; j++) {
                        for (let m = 0; m < 22; m++) for (let i = 0; i < 34; i++) add(j, 0, .03 + i / 33 * .97, m / 22);   // méridiens
                        for (const uu of [.32, .55, .76, .9]) for (let i = 0; i < 96; i++) add(j, 0, uu, i / 96);         // parallèles
                        for (let i = 0; i < 260; i++) add(j, 1, 1, i / 260);                                              // bord
                        for (let i = 0; i < 240; i++) add(j, 2, Math.sqrt(rnd()), rnd());                                  // cœur
                        for (let a = 0; a < 4; a++) for (let i = 0; i < 120; i++) add(j, 3, i / 119, a);                  // bras buccaux
                        for (let k = 0; k < 14; k++) for (let i = 0; i < 64; i++) add(j, 4, i / 63, k);                   // tentacules
                    }
                    // Après les 8 corps (les 7 du décor tirent les mêmes aléas que dans theme-meduses.js).
                    // Le visage de la compagnonne : deux yeux et une bouche faits de lumière, des joues en halo.
                    for (let e = 0; e < 2; e++) for (let i = 0; i < 90; i++) add(CJ, 5, e, i / 90);
                    for (let i = 0; i < 40; i++) add(CJ, 6, i / 39, 0);
                    for (let e = 0; e < 2; e++) for (let i = 0; i < 10; i++) add(CJ, 7, e, i / 10);
                    const data = new Float32Array(D), b = K.buffer(data);
                    this.mesh = K.mesh([['aD', b, 4, 20, 0], ['aR', b, 1, 20, 16]], data.length / 5);
                    this.prog = K.program(G.COMMON + `
attribute vec4 aD; attribute float aR;
uniform vec4 uJ[${NJ}], uJV[${NJ}], uRip, uFace; uniform float uRate;
float bump(float c){ return smoothstep(0., .16, c) * (1. - smoothstep(.16, .72, c)); }
vec3 bell(float u, float th, float c){
  float phi = u * 1.38;
  float r = sin(phi) * (1. - .26 * c * u * u) * .92 + .05 * pow(u, 6.) * (1. - c);
  r *= 1. + .03 * sin(th * 16.) * u * u * u;
  float y = cos(phi) * (1. + .18 * c) - .12 * c * u * u;
  return vec3(cos(th) * r, y, sin(th) * r); }
void main(){
  int j = int(aD.x + .5); vec4 J = uJ[j], JV = uJV[j];
  float kind = aD.y, u = aD.z, v = aD.w;
  float c = bump(fract(uT * uRate + JV.w));
  float tilt = clamp(-JV.x * .7, -.45, .45), ct = cos(tilt), st = sin(tilt);
  vec3 hue = mix(uA, uB, fract(aD.x * .41 + .12));
  vec3 p, col = hue; float sz = 1., a = .6, s = 0.;
  if (kind < .5) { p = bell(u, v * 6.2832, c); a = .3 + .45 * u * u; sz = 1.05; col = mix(hue, uHi, .05 + .25 * u * u); }
  else if (kind < 1.5) { p = bell(1., v * 6.2832, c) * (1. + (aR - .5) * .03); a = 1.; sz = 1.9; col = mix(hue, uHi, .45); }
  else if (kind < 2.5) {
    float th = v * 6.2832, lobe = .45 + .55 * pow(abs(cos(2. * th)), 2.), rr = u * .4 * lobe;
    p = vec3(cos(th) * rr, .5 + (aR - .5) * .18 - .06 * c, sin(th) * rr);
    float soft = step(.8, aR); sz = mix(3., 11., soft); a = mix(.2, .07, soft); col = mix(uHi, hue, mix(.4, .7, soft)); }
  else if (kind < 3.5) {
    s = u; float th = v * 1.5708 + .5;
    float wv = sin(s * 6. - uT * 1.3 + v * 1.7 - c * 2.) * .14 * s;
    float fr = (.04 + .08 * sin(s * 3.1416)) * (.6 + .4 * sin(s * 38. + aR * 6.2832)), fa = aR * 6.2832 + s * 16.;
    p = vec3(cos(th) * .1 * (1. + s) + cos(th + 1.57) * wv, .3 - s * 1.7, sin(th) * .1 * (1. + s) + sin(th + 1.57) * wv) + vec3(cos(fa), 0., sin(fa)) * fr;
    sz = 1.35; a = .6 * (1. - s * .55); col = mix(hue, uHi, .2); }
  else if (kind > 4.5 && kind < 5.5) {
    float side = u < .5 ? -1. : 1., ang = v * 6.2832, rr = sqrt(fract(aR * 7.31)) * .075;
    vec3 base = bell(.62, 1.5708 + side * .34 + uFace.z * .12, c);
    float open = uFace.x, hap = uFace.y;
    vec2 d = vec2(cos(ang) * rr * .8, sin(ang) * rr * max(.12, open));
    if (hap > .5) d = vec2(cos(v * 3.1416) * .07, sin(v * 3.1416) * .045 + .01);
    p = base + vec3(d.x, d.y, .03); sz = hap > .5 ? 1.5 : 1.25; a = .95; col = mix(uHi, vec3(1.), .55); }
  else if (kind > 5.5 && kind < 6.5) {
    vec3 base = bell(.76, 1.5708 + uFace.z * .12, c);
    float t = u * 2. - 1., op = uFace.w;
    p = base + vec3(t * .07, -abs(sin(t * 3.1416)) * .02 - op * (1. - t * t) * .05, .03); sz = 1.1; a = .85; col = mix(uHi, hue, .3); }
  else if (kind > 6.5) {
    float side = u < .5 ? -1. : 1.;
    p = bell(.7, 1.5708 + side * .62 + uFace.z * .12, c) + vec3(0., 0., .02); sz = 9.; a = .07; col = vec3(1., .45, .7); }
  else {
    s = u; float k = v, th = (k + .5) / 14. * 6.2832;
    float cd = bump(fract(uT * uRate + JV.w - s * .4));
    vec3 rim = bell(1., th, cd) * .95;
    float len = 2.4 + 1.1 * fract(k * .618);
    p = rim + vec3(-rim.x * s * .3 + sin(s * 8. - uT * 1.8 + k * 1.3) * .16 * s, -s * len, -rim.z * s * .3 + cos(s * 6. - uT * 1.25 + k * 2.1) * .13 * s);
    float bead = pow(fract(s * 4. - uT * .55 + k * .37), 16.);
    sz = .95 + bead * 2.2; a = (.75 + bead * .6) * (1. - s * .78); col = mix(hue, uHi, bead * .8); }
  p = vec3(ct * p.x - st * p.y, st * p.x + ct * p.y, p.z) * J.w;
  p += J.xyz - JV.xyz * pow(s, 1.3) * 1.3;
  float rd = length(p - uRip.xyz), ring = exp(-pow((rd - uRip.w * 2.6) * 2.2, 2.)) * exp(-uRip.w * .7);
  col = mix(col, uHi, clamp(ring * 1.6, 0., 1.)); a = a * (.78 + .45 * c) + ring * .7; sz += ring * 1.4;
  if (uLight > .5) { col = mix(col, uHi, .35); a = min(1., a * 2.2); }
  emit(p, sz, col, a); }`, G.FRAG_PT);
                    // Neige marine + bokeh proches.
                    this.sprog = K.program(G.COMMON + `
attribute vec4 aS; uniform vec4 uRip;
void main(){
  vec3 p = vec3((aS.x - .5) * 10., mod(aS.y * 14. - uT * (.04 + .07 * aS.w), 14.) - 7., -8. + aS.z * 13.);
  p.x += sin(uT * .2 + aS.w * 30.) * .25; p.z += cos(uT * .17 + aS.w * 20.) * .2;
  float tw = .5 + .5 * sin(uT * .9 + aS.w * 50.), big = step(.975, aS.w);
  float rd = length(p - uRip.xyz), ring = exp(-pow((rd - uRip.w * 2.6) * 2., 2.)) * exp(-uRip.w * .7);
  emit(p, mix(.45 + tw * .5, 6., big) + ring * 2., mix(mix(uB, uHi, .5), uHi, ring), mix(.2 + tw * .3, .05, big) + ring * .9); }`, G.FRAG_PT);
                    const n = 2600, d = new Float32Array(n * 4); for (let i = 0; i < n * 4; i++) d[i] = rnd();
                    this.snow = K.mesh([['aS', K.buffer(d), 4]], n);
                },
                // Point du doigt dans le plan z donné (caméra fixe regardant -z).
                finger(x, y, z) {
                    const f = Math.tan(this.fov / 2), dist = M.eye[2] - z;
                    return [M.eye[0] + (x / S.W * 2 - 1) * f * S.W / S.H * dist, M.eye[1] + (1 - y / S.H * 2) * f * dist];
                },
                C: null,
                companion() { return this.C || (this.C = window.MeduseCompagnon && window.MeduseCompagnon.create(this)); },
                tap(x, y) { const C = this.companion(); if (C) C.poke(x, y); const p = this.finger(x, y, -1); this.rip[0] = p[0]; this.rip[1] = p[1]; this.rip[2] = -1; this.rip[3] = 0; },
                update() {
                    const t = S.t, dt = S.dt, W = S.W, H = S.H, P = S.P;
                    this.fov = S.portrait ? 1.0 : .8;
                    M.perspective(this.fov, W / H, .1, 60);
                    M.lookAt(Math.sin(t * .07) * .35, .2 + Math.sin(t * .05) * .2, this.CAMZ, 0, .3, 0);
                    const f = Math.tan(this.fov / 2), damp = Math.exp(-dt * 1.4);
                    let fx = 0, fy = 0;
                    for (let i = 0; i < NJ; i++) {
                        const j = this.J[i];
                        if (i === CJ) { const C = this.companion(); if (C) { C.update(j, t, dt, f); const o = i * 4; this.uJ[o] = j.x; this.uJ[o + 1] = j.y; this.uJ[o + 2] = j.z; this.uJ[o + 3] = j.s; this.uJV[o] = j.vx; this.uJV[o + 1] = j.vy; this.uJV[o + 2] = 0; this.uJV[o + 3] = j.ph; } continue; }
                        const cyc = (t * this.RATE + j.ph) % 1, c = (cyc < .16 ? cyc / .16 : 1) * (cyc < .16 ? 1 : 1 - clamp((cyc - .16) / .56, 0, 1));
                        j.vy += ((.08 + .55 * c) * j.s * 1.6 - j.vy) * ease(2.5);   // poussée au rythme de la contraction
                        j.vx += Math.sin(t * .23 + i * 1.7) * .05 * dt;
                        if (P.down) {
                            const dist = this.CAMZ - j.z; fx = M.eye[0] + (P.x / W * 2 - 1) * f * W / H * dist; fy = M.eye[1] + (1 - P.y / H * 2) * f * dist;
                            const dx = j.x - fx, dy = j.y + .1 - fy, d = Math.hypot(dx, dy) + 1e-3;
                            if (d < 2.1) { const k = (2.1 - d) / 2.1 * 3.2 * dt; j.vx += dx / d * k; j.vy += dy / d * k * .7; }
                        }
                        j.vx *= damp; j.x += j.vx * dt; j.y += j.vy * dt;
                        const hh = f * (this.CAMZ - j.z), hw = hh * W / H;
                        if (j.x > hw * .95) j.vx -= dt * .6;
                        if (j.x < -hw * .95) j.vx += dt * .6;
                        if (j.y > hh + 1.2) { j.y = -hh - 2.6; j.x = (rnd() - .5) * hw * 1.4; }
                        const o = i * 4; this.uJ[o] = j.x; this.uJ[o + 1] = j.y; this.uJ[o + 2] = j.z; this.uJ[o + 3] = j.s;
                        this.uJV[o] = j.vx; this.uJV[o + 1] = j.vy; this.uJV[o + 2] = 0; this.uJV[o + 3] = j.ph;
                    }
                    this.rip[3] += dt;
                },
                draw() {
                    S.ink = 1;
                    S.blendPoints();
                    let u = S.common(this.sprog, this.fog); gl.uniform4fv(u.uRip, this.rip); K.draw(this.sprog, this.snow, 0, S.count(this.snow.n));
                    u = S.common(this.prog, this.fog); gl.uniform4fv(u.uJ, this.uJ); gl.uniform4fv(u.uJV, this.uJV); gl.uniform4fv(u.uRip, this.rip); gl.uniform1f(u.uRate, this.RATE); gl.uniform4fv(u.uFace, (this.C && this.C.face) || new Float32Array([1, 0, 0, 0]));
                    K.draw(this.prog, this.mesh);
                },
            };
        },
    });
})();
