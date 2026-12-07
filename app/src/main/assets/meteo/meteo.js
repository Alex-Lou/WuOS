/* WuOS — la fenêtre météo : le petit monde en 3D (three.js r128, MIT), tel que validé avec Alex
 * (maquette « Fenêtre météo »). WuOS lui dit le temps, l'heure du lieu et le paysage par meteoSet() ;
 * la page ne charge rien d'autre que ses fichiers et ne parle à personne. ?big=1 : la vue en grand,
 * qu'on tourne du doigt ; sinon la fenêtre (vitre, gouttes, buée), qui ne prend aucun toucher. */
(function () {
'use strict';
const T3 = window.THREE, TAU = Math.PI * 2, clamp = (v, a, b) => Math.max(a, Math.min(b, v)), lerp = (a, b, t) => a + (b - a) * t;
const still = matchMedia('(prefers-reduced-motion: reduce)').matches;
const KIND = {
  sun: { cloud: .15, rain: 0, snow: 0, fog: 0, wind: .12, storm: 0 }, clouds: { cloud: .8, rain: 0, snow: 0, fog: 0, wind: .25, storm: 0 },
  rain: { cloud: .95, rain: 1, snow: 0, fog: .15, wind: .3, storm: 0 }, snow: { cloud: .85, rain: 0, snow: 1, fog: .1, wind: .12, storm: 0 },
  wind: { cloud: .5, rain: 0, snow: 0, fog: 0, wind: 1, storm: 0 }, fog: { cloud: .4, rain: 0, snow: 0, fog: 1, wind: 0, storm: 0 },
  storm: { cloud: 1, rain: 1, snow: 0, fog: .1, wind: .8, storm: 1 } };
const NAMES = [['day', 'Comme aujourd\'hui'], ['sun', 'Soleil'], ['clouds', 'Nuages'], ['rain', 'Pluie'], ['snow', 'Neige'], ['wind', 'Vent'], ['fog', 'Brouillard'], ['storm', 'Orage']];
const DAY = [[0, 'sun', 9], [3, 'sun', 8], [6, 'fog', 7], [8, 'sun', 10], [11, 'sun', 16], [13, 'clouds', 18], [15, 'clouds', 17], [16, 'rain', 15], [19, 'rain', 13], [20, 'clouds', 12], [21, 'sun', 11], [24, 'sun', 9]];
const seg = h => { let i = 0; while (i < DAY.length - 2 && DAY[i + 1][0] <= h) i++; return i; };
const at = h => DAY[seg(h)];
const tempAt = h => { const i = seg(h), [h0, , t0] = DAY[i], [h1, , t1] = DAY[i + 1]; return lerp(t0, t1, (h - h0) / (h1 - h0)); };
const fmtH = h => Math.floor(h) + ' h' + (h % 1 ? ' ' + String(Math.round(h % 1 * 60)).padStart(2, '0') : '');
const moonAge = () => { const jd = Date.now() / 864e5 + 2440587.5, a = ((jd - 2451550.1) / 29.530588853) % 1; return a < 0 ? a + 1 : a; };
const SKY = [[0, '#070b1f', '#1a2347'], [5, '#10163a', '#3b3463'], [6.4, '#d9785f', '#ffc996'], [8, '#4f97ea', '#cfe7ff'], [13, '#3a8ced', '#c2e2ff'], [17.4, '#5682cf', '#ffd2a2'], [18.6, '#c9583f', '#ffb37a'], [19.6, '#2f2356', '#7b4775'], [21, '#0b1030', '#20264f'], [24, '#070b1f', '#1a2347']];
const hex = c => [1, 3, 5].map(i => parseInt(c.slice(i, i + 2), 16) / 255);
const mixv = (a, b, t) => a.map((v, i) => lerp(v, b[i], t));
function skyAt(h) { let i = 0; while (i < SKY.length - 2 && SKY[i + 1][0] <= h) i++; const [h0, a0, b0] = SKY[i], [h1, a1, b1] = SKY[i + 1], t = (h - h0) / (h1 - h0); return [mixv(hex(a0), hex(a1), t), mixv(hex(b0), hex(b1), t)]; }
const daylight = h => clamp(Math.min((h - 5.6) / 1.6, (20 - h) / 1.6), 0, 1);
let seed = 11; const rnd = () => (seed = seed * 16807 % 2147483647) / 2147483647;

// the glass over the window (and the miniature's soft focus): drops that refract, mist, frost; pixel art if asked
const POST_VS = 'varying vec2 vUv;void main(){vUv=uv;gl_Position=vec4(position.xy,0.,1.);}';
const POST_FS = `
uniform sampler2D uScene;uniform vec2 uRes;uniform float uT,uRain,uFog,uCold,uGlass,uDay,uPixel;varying vec2 vUv;
float h21(vec2 p){vec3 q=fract(vec3(p.xyx)*.1031);q+=dot(q,q.yzx+33.33);return fract((q.x+q.y)*q.z);}
float noise(vec2 p){vec2 i=floor(p),f=fract(p);f=f*f*(3.-2.*f);return mix(mix(h21(i),h21(i+vec2(1,0)),f.x),mix(h21(i+vec2(0,1)),h21(i+vec2(1,1)),f.x),f.y);}
float fbm(vec2 p){float v=0.,a=.5;for(int i=0;i<4;i++){v+=a*noise(p);p*=2.03;a*=.5;}return v;}
void main(){
  vec2 uv=vUv;float asp=uRes.x/uRes.y;vec2 p=vec2(uv.x*asp,uv.y);vec2 off=vec2(0.);float dm=0.,edge=0.,wipe=0.,spec=0.;
  if(uGlass>.5){
    for(int k=0;k<2;k++){float sc=14.+float(k)*12.;vec2 g=p*sc;vec2 id=floor(g),f=fract(g)-.5;float h=h21(id+float(k)*31.);vec2 o=vec2(h-.5,fract(h*91.)-.5)*.7;vec2 dv=f-o;float rr=.1+.16*fract(h*7.);
      float on=step(1.-uRain*.75,fract(h*3.))*sin(fract(uT*.05+h)*3.1416);float m=smoothstep(rr,rr*.55,length(dv))*on;
      off-=dv/sc*m*1.4;dm=max(dm,m);edge=max(edge,smoothstep(rr*.55,rr,length(dv))*smoothstep(rr*1.15,rr,length(dv))*on);spec=max(spec,smoothstep(rr*.3,0.,length(dv+vec2(.3,-.35)*rr))*m);}
    float cx=floor(p.x*7.);float h=h21(vec2(cx,5.));
    if(h<uRain*.85){float cy=1.15-fract(uT*(.05+.09*h)+h*7.)*1.4;float wx=(cx+.5+.22*sin(cy*18.+h*9.))/7.;vec2 dv=p-vec2(wx,cy);float rr=.024+h*.012;vec2 e=dv*vec2(1.,.82);
      float m=smoothstep(rr,rr*.6,length(e));off-=dv*m*1.3;dm=max(dm,m);spec=max(spec,smoothstep(rr*.35,0.,length(dv+vec2(.35,-.35)*rr))*m);edge=max(edge,smoothstep(rr*.6,rr,length(e))*smoothstep(rr*1.2,rr,length(e)));
      float tr=step(0.,dv.y)*smoothstep(.35,0.,dv.y);float tx=dv.x-.004*sin(dv.y*60.);wipe=max(wipe,smoothstep(rr*.9,rr*.3,abs(tx))*tr);}
  }
  float cond=uGlass*clamp(uFog*.6+uCold*.12+uRain*.06,0.,.7)*(1.-max(wipe,dm));
  vec2 su=uv+off/vec2(asp,1.);
  if(uPixel>.5){vec2 g=vec2(96.*asp,96.);su=(floor(su*g)+.5)/g;}
  // the miniature's soft focus: sharp in the middle, a little blur at the top and bottom
  float tilt=(1.-uPixel)*smoothstep(.3,.5,abs(uv.y-.5))*.0028+cond*.009;
  vec3 c=texture2D(uScene,su).rgb;
  if(tilt>.0005){vec3 b=c;for(int i=0;i<8;i++){float a=float(i)*.785;b+=texture2D(uScene,su+vec2(cos(a),sin(a)*asp)*tilt).rgb;}c=b/9.;}
  c=mix(c,vec3(.78,.82,.88)*mix(.3,1.,uDay),cond*.22);
  c*=1.-edge*.28;c+=vec3(1.)*spec*.55;
  float fr=uGlass*smoothstep(.62,1.05,length((uv-.5)*vec2(1.3,1.))+fbm(p*26.)*.22)*uCold;c=mix(c,vec3(.9,.94,1.)*mix(.45,1.,uDay),fr*.7);
  if(uPixel>.5)c=floor(c*15.+.5)/15.;
  c*=.9+.1*smoothstep(1.2,.3,length(uv-.5)*1.4);
  gl_FragColor=vec4(c,1.);}`;

function moonTexture() {
  const cv = document.createElement('canvas'); cv.width = cv.height = 128; const g = cv.getContext('2d'), a = moonAge(), k = Math.cos(a * TAU), R = 44, x = 64, y = 64;
  const glow = g.createRadialGradient(x, y, R * .8, x, y, 64); glow.addColorStop(0, 'rgba(200,210,255,.35)'); glow.addColorStop(1, 'rgba(200,210,255,0)'); g.fillStyle = glow; g.fillRect(0, 0, 128, 128);
  g.fillStyle = 'rgba(90,100,140,.55)'; g.beginPath(); g.arc(x, y, R, 0, TAU); g.fill();
  g.fillStyle = '#fff7e0'; g.beginPath();
  if (a < .5) { g.arc(x, y, R, -Math.PI / 2, Math.PI / 2, false); g.ellipse(x, y, R * Math.abs(k) + .01, R, 0, Math.PI / 2, -Math.PI / 2, k > 0); }
  else { g.arc(x, y, R, -Math.PI / 2, Math.PI / 2, true); g.ellipse(x, y, R * Math.abs(k) + .01, R, 0, Math.PI / 2, -Math.PI / 2, k <= 0); }
  g.fill(); return new T3.CanvasTexture(cv);
}
function dotTexture() { const cv = document.createElement('canvas'); cv.width = cv.height = 32; const g = cv.getContext('2d'), r = g.createRadialGradient(16, 16, 0, 16, 16, 16); r.addColorStop(0, 'rgba(255,255,255,1)'); r.addColorStop(.5, 'rgba(255,255,255,.8)'); r.addColorStop(1, 'rgba(255,255,255,0)'); g.fillStyle = r; g.fillRect(0, 0, 32, 32); return new T3.CanvasTexture(cv); }

// the little world: a floating island, its house, trees, lamp, pond, flowers; sky, sun, moon, stars, clouds, rain, snow
function makeWorld(canvas, opts) {
  const renderer = new T3.WebGLRenderer({ canvas, antialias: true, powerPreference: 'low-power' });
  renderer.shadowMap.enabled = true; renderer.shadowMap.type = T3.PCFSoftShadowMap;
  const scene = new T3.Scene(), cam = new T3.PerspectiveCamera(30, 1, .1, 400);
  scene.fog = new T3.Fog(0xffffff, 40, 120);
  const std = (c, o = {}) => new T3.MeshStandardMaterial(Object.assign({ color: c, roughness: .9, metalness: 0, flatShading: true }, o));
  const add = (geo, mat, x, y, z, cast = true, recv = true) => { const m = new T3.Mesh(geo, mat); m.position.set(x, y, z); m.castShadow = cast; m.receiveShadow = recv; return m; };
  // sky dome
  const skyMat = new T3.ShaderMaterial({ side: T3.BackSide, depthWrite: false, fog: false, uniforms: { top: { value: new T3.Color() }, bot: { value: new T3.Color() }, sunDir: { value: new T3.Vector3() }, glow: { value: 0 } },
    vertexShader: 'varying vec3 vP;void main(){vP=normalize(position);gl_Position=projectionMatrix*modelViewMatrix*vec4(position,1.);}',
    fragmentShader: 'uniform vec3 top,bot,sunDir;uniform float glow;varying vec3 vP;void main(){float h=clamp(vP.y*1.3+.15,0.,1.);vec3 c=mix(bot,top,pow(h,.75));float s=max(dot(vP,normalize(sunDir)),0.);c+=vec3(1.,.86,.6)*(pow(s,900.)*1.6+pow(s,30.)*.3+pow(s,6.)*.12)*glow;gl_FragColor=vec4(c,1.);}' });
  scene.add(new T3.Mesh(new T3.SphereGeometry(150, 32, 16), skyMat));
  const starGeo = new T3.BufferGeometry(), sp = []; for (let i = 0; i < 400; i++) { const a = rnd() * TAU, e = .08 + rnd() * 1.3; sp.push(Math.cos(a) * Math.cos(e) * 140, Math.sin(e) * 140, Math.sin(a) * Math.cos(e) * 140); }
  starGeo.setAttribute('position', new T3.Float32BufferAttribute(sp, 3));
  const starMat = new T3.PointsMaterial({ color: 0xffffff, size: 1.6, sizeAttenuation: false, transparent: true, opacity: 0, fog: false, depthWrite: false }); scene.add(new T3.Points(starGeo, starMat));
  const moon = new T3.Sprite(new T3.SpriteMaterial({ map: moonTexture(), transparent: true, fog: false, depthWrite: false })); moon.scale.set(16, 16, 1); scene.add(moon);
  // lights
  const hemi = new T3.HemisphereLight(0xbfdcff, 0x4a6a3a, .55); scene.add(hemi);
  const sun = new T3.DirectionalLight(0xffffff, 1.2); sun.castShadow = true; sun.shadow.mapSize.set(1024, 1024); Object.assign(sun.shadow.camera, { left: -7, right: 7, top: 7, bottom: -7, near: 1, far: 60 }); sun.shadow.bias = -.0008; sun.shadow.radius = 3; scene.add(sun); scene.add(sun.target);
  // the island: grass top, earth, a rocky underside
  const top = 0, grass = std(0x6fae55), earth = std(0x8a5f3c), rock = std(0x6d6a72);
  const isl = new T3.Group(); scene.add(isl);
  const tg = new T3.CylinderGeometry(3.3, 3.2, .35, 28, 1); const pos = tg.attributes.position; for (let i = 0; i < pos.count; i++) { const x = pos.getX(i), z = pos.getZ(i), r = Math.hypot(x, z); if (r > 3) { const k = 1 + (Math.sin(Math.atan2(z, x) * 7) * .03); pos.setX(i, x * k); pos.setZ(i, z * k); } } tg.computeVertexNormals();
  isl.add(add(tg, grass, 0, top - .175, 0, false, true));
  isl.add(add(new T3.CylinderGeometry(3.2, 2.7, .9, 20), earth, 0, top - .8, 0, false, true));
  const landOnly = new T3.Group(), seaOnly = new T3.Group(); isl.add(landOnly); scene.add(seaOnly);
  const under = new T3.ConeGeometry(2.7, 2.6, 9); under.rotateX(Math.PI); landOnly.add(add(under, rock, 0, top - 2.55, 0, false, false));
  for (const [x, z, s] of [[1.6, .9, .7], [-1.3, -1.1, .6], [.2, 1.8, .5]]) { const c = new T3.ConeGeometry(.6 * s, 1.6 * s, 6); c.rotateX(Math.PI); landOnly.add(add(c, rock, x, top - 1.6 - s * .8, z, false, false)); }
  // the island in the ocean: a rocky base going into the water, a beach, rocks at the waterline, the sea all round
  const SEA = -1.15, sand = std(0xe6cf98);
  const cliff = new T3.CylinderGeometry(3.25, 3.7, 1.2, 22, 2); const cp = cliff.attributes.position; for (let i = 0; i < cp.count; i++) { const x = cp.getX(i), z = cp.getZ(i), k = 1 + Math.sin(Math.atan2(z, x) * 5 + cp.getY(i) * 3) * .05; cp.setX(i, x * k); cp.setZ(i, z * k); } cliff.computeVertexNormals();
  seaOnly.add(add(cliff, rock, 0, top - .95, 0, false, true));
  seaOnly.add(add(new T3.CylinderGeometry(3.95, 4.3, .3, 28), sand, 0, SEA - .02, 0, false, true));
  for (let i = 0; i < 9; i++) { const a = i / 9 * TAU + rnd() * .4, r = 3.9 + rnd() * .5, g = new T3.DodecahedronGeometry(.18 + rnd() * .22, 0); seaOnly.add(add(g, rock, Math.cos(a) * r, SEA + .05, Math.sin(a) * r, true, true)); }
  const seaMat = new T3.ShaderMaterial({ uniforms: { uT: { value: 0 }, uTop: { value: new T3.Color() }, uBot: { value: new T3.Color() }, uSun: { value: new T3.Vector3() }, uDay: { value: 1 }, uWind: { value: 0 }, uFog: { value: 0 }, uCam: { value: new T3.Vector3() } },
    vertexShader: `uniform float uT,uWind;varying vec3 vW;varying vec3 vN;
float wv(vec2 p){float a=1.+uWind*1.6;return (sin(p.x*.55+uT*1.1)*.06+sin(p.y*.7-uT*.9)*.05+sin((p.x+p.y)*1.3+uT*1.7)*.025)*a;}
void main(){vec3 p=position;vec2 q=vec2(p.x,-p.y);float d=length(q);float k=smoothstep(3.6,6.,d);float h=wv(q)*k;
  float e=.08;float hx=wv(q+vec2(e,0.))*k,hz=wv(q+vec2(0.,e))*k;vN=normalize(vec3(-(hx-h)/e,1.,-(hz-h)/e));
  vec4 w=modelMatrix*vec4(p.x,p.y,p.z+h,1.);vW=w.xyz;gl_Position=projectionMatrix*viewMatrix*w;}`,
    fragmentShader: `uniform float uT,uDay,uFog;uniform vec3 uTop,uBot,uSun,uCam;varying vec3 vW;varying vec3 vN;
float h21(vec2 p){vec3 q=fract(vec3(p.xyx)*.1031);q+=dot(q,q.yzx+33.33);return fract((q.x+q.y)*q.z);}
float noise(vec2 p){vec2 i=floor(p),f=fract(p);f=f*f*(3.-2.*f);return mix(mix(h21(i),h21(i+vec2(1,0)),f.x),mix(h21(i+vec2(0,1)),h21(i+vec2(1,1)),f.x),f.y);}
void main(){vec3 V=normalize(uCam-vW);vec3 N=normalize(vN+vec3(noise(vW.xz*3.+uT*.4)-.5,0.,noise(vW.zx*3.-uT*.3)-.5)*.12);
  float d=length(vW.xz);vec3 deep=mix(vec3(.02,.06,.14),vec3(.05,.33,.52),uDay),shallow=mix(vec3(.04,.14,.2),vec3(.18,.72,.74),uDay);
  vec3 c=mix(shallow,deep,smoothstep(4.,9.,d));
  float fr=pow(1.-max(dot(N,V),0.),4.);c=mix(c,mix(uBot,uTop,.4),fr*.75);
  vec3 L=normalize(uSun);float sp=pow(max(dot(reflect(-L,N),V),0.),80.);c+=vec3(1.,.9,.7)*sp*1.4*uDay;
  float foam=smoothstep(.55,1.,noise(vW.xz*4.+vec2(uT*.3,0.)))*smoothstep(5.,4.,d)*smoothstep(3.85,4.25,d)+smoothstep(4.5,4.2,d)*smoothstep(4.05,4.25,d)*(.6+.4*sin(uT*2.+atan(vW.z,vW.x)*8.));
  c=mix(c,vec3(.95,.97,1.)*mix(.35,1.,uDay),clamp(foam,0.,1.)*.85);
  float far=smoothstep(14.,70.,d);c=mix(c,uBot,far*.85);c=mix(c,uBot,uFog*smoothstep(4.,16.,length(uCam-vW))*.9);
  gl_FragColor=vec4(c,1.);}` });
  const ocean = new T3.Mesh(new T3.PlaneGeometry(160, 160, 160, 160), seaMat); ocean.rotation.x = -Math.PI / 2; ocean.position.y = SEA; seaOnly.add(ocean);
  // palm trees, for the island
  const palms = [], palmLeaf = std(0x4f9a3e), palmTrunk = std(0x9a7650);
  for (const [x, z, s, lean] of [[2.3, 1.0, 1, .35], [-2.3, 1.2, .85, -.3]]) {
    const pm = new T3.Group(); pm.position.set(x, top, z); pm.scale.setScalar(s); pm.userData.p = rnd() * TAU; isl.add(pm); palms.push(pm);
    let y = 0, px = 0; for (let i = 0; i < 6; i++) { const sgm = add(new T3.CylinderGeometry(.08 - i * .006, .1 - i * .006, .32, 6), palmTrunk, px, y + .16, 0); sgm.rotation.z = -lean * .25; pm.add(sgm); y += .3; px += lean * .09 * (i + 1) * .3; }
    const crown = new T3.Group(); crown.position.set(px, y, 0); pm.add(crown); pm.userData.crown = crown;
    for (let i = 0; i < 7; i++) { const lf = new T3.ConeGeometry(.16, 1.1, 4); lf.translate(0, .55, 0); lf.scale(1, 1, .25); const m = add(lf, palmLeaf, 0, 0, 0); m.rotation.set(0, i / 7 * TAU, 1.25 + (i % 2) * .2); crown.add(m); }
    crown.add(add(new T3.SphereGeometry(.09, 6, 5), std(0x5a3d22), .08, -.05, .06));
  }
  // the house
  const house = new T3.Group(); house.position.set(.7, top, -.5); house.rotation.y = -.45; isl.add(house);
  const wall = std(0xf0dcc0), roofM = std(0xc4504a), wood = std(0x7a4f32), winM = std(0x9fc4dc, { emissive: new T3.Color(0), roughness: .3 });
  house.add(add(new T3.BoxGeometry(1.7, 1.15, 1.3), wall, 0, .575, 0));
  const rs = new T3.Shape(); rs.moveTo(-1.05, 0); rs.lineTo(1.05, 0); rs.lineTo(0, .85); rs.lineTo(-1.05, 0);
  const roofG = new T3.ExtrudeGeometry(rs, { depth: 1.6, bevelEnabled: false }); roofG.translate(0, 0, -.8); house.add(add(roofG, roofM, 0, 1.15, 0));
  const snowRoof = new T3.Mesh(roofG, std(0xffffff, { transparent: true, opacity: 0 })); snowRoof.position.set(0, 1.19, 0); snowRoof.scale.set(1.03, 1.06, 1.03); house.add(snowRoof);
  house.add(add(new T3.BoxGeometry(.25, .6, .25), std(0x8a5a48), .45, 1.65, .25));
  house.add(add(new T3.BoxGeometry(.38, .62, .06), wood, -.35, .31, .66));
  const wins = []; for (const [x, z, ry] of [[.38, .66, 0], [.86, .2, Math.PI / 2], [-.86, -.2, Math.PI / 2]]) { const w = add(new T3.BoxGeometry(.34, .32, .05), winM, x, .68, z, false, false); w.rotation.y = ry; house.add(w); }
  const homeLight = new T3.PointLight(0xffb45a, 0, 3.2, 2); homeLight.position.set(.3, .8, 1.4); house.add(homeLight);
  // trees, a lamp, a pond, a path, flowers and grass tufts
  const leafM = std(0x3f8a4a), leafM2 = std(0x5ba455), trunkM = std(0x6b4630), trees = [];
  for (const [x, z, s, kind] of [[-1.9, -.9, 1, 'pine'], [-.6, -2.1, .8, 'pine'], [2.2, 1.1, .9, 'round'], [-2.3, 1.2, .7, 'round']]) {
    const t = new T3.Group(); t.position.set(x, top, z); t.scale.setScalar(s); t.userData.p = rnd() * TAU; t.userData.round = kind === 'round'; isl.add(t); trees.push(t);
    t.add(add(new T3.CylinderGeometry(.09, .13, .7, 6), trunkM, 0, .35, 0));
    if (kind === 'pine') for (let i = 0; i < 3; i++) t.add(add(new T3.ConeGeometry(.75 - i * .18, .9, 7), i % 2 ? leafM2 : leafM, 0, .85 + i * .45, 0));
    else for (const [dx, dy, dz, r] of [[0, 1.15, 0, .62], [-.3, .95, .15, .42], [.32, .98, -.1, .45]]) t.add(add(new T3.IcosahedronGeometry(r, 1), leafM2, dx, dy, dz));
  }
  const lamp = new T3.Group(); lamp.position.set(1.4, top, 1.6); isl.add(lamp);
  lamp.add(add(new T3.CylinderGeometry(.04, .05, 1.1, 6), std(0x3b3540), 0, .55, 0));
  const bulbM = std(0xfff1c8, { emissive: new T3.Color(0) }); lamp.add(add(new T3.SphereGeometry(.12, 10, 8), bulbM, 0, 1.15, 0, false, false));
  const lampLight = new T3.PointLight(0xffc97a, 0, 2.6, 2); lampLight.position.set(0, 1.1, 0); lamp.add(lampLight);
  const pondM = new T3.MeshStandardMaterial({ color: 0x5aa6d6, roughness: .12, metalness: .3 }); const pond = new T3.Mesh(new T3.CircleGeometry(.65, 24), pondM); pond.rotation.x = -Math.PI / 2; pond.position.set(-1.25, top + .012, .9); pond.scale.set(1.3, 1, 1); pond.receiveShadow = true; isl.add(pond);
  for (let i = 0; i < 6; i++) { const st = add(new T3.CylinderGeometry(.16, .18, .05, 8), std(0xb8b2a8), -.15 + i * .1 + Math.sin(i) * .08, top + .02, .55 + i * .38, false, true); isl.add(st); }
  const tuftG = new T3.ConeGeometry(.04, .11, 3); tuftG.translate(0, .055, 0);
  const tuft = new T3.InstancedMesh(tuftG, std(0x4f9440), 260), flow = new T3.InstancedMesh(new T3.IcosahedronGeometry(.05, 0), std(0xffffff), 70);
  const dm = new T3.Object3D(), tuftBase = []; let n = 0, f = 0;
  while (n < 260 || f < 70) { const a = rnd() * TAU, r = Math.sqrt(rnd()) * 3, x = Math.cos(a) * r, z = Math.sin(a) * r; if (Math.hypot(x - .7, z + .5) < 1.3 || Math.hypot(x + 1.25, (z - .9) / 1) < .9) continue;
    if (n < 260) { const b = { x, z, ry: rnd() * TAU, rz: (rnd() - .5) * .5, sx: 1.4 + rnd() * .8, sy: .6 + rnd() * .7 }; tuftBase.push(b); dm.position.set(x, top, z); dm.rotation.set(0, b.ry, b.rz); dm.scale.set(b.sx, b.sy, b.sx); dm.updateMatrix(); tuft.setMatrixAt(n++, dm.matrix); }
    else { dm.position.set(x, top + .12, z); dm.scale.setScalar(.8 + rnd() * .6); dm.updateMatrix(); flow.setMatrixAt(f, dm.matrix); flow.setColorAt(f++, new T3.Color(['#ff8fc6', '#ffd65c', '#ffffff', '#b58cff'][f % 4])); } }
  tuft.castShadow = false; isl.add(tuft, flow);
  // clouds: puffy, they cast their shadows on the island
  const cloudM = new T3.MeshStandardMaterial({ color: 0xffffff, roughness: 1, emissive: new T3.Color(0x666a72) }), clouds = [];   // soft and round, lit a little from within (never like rocks)
  for (let i = 0; i < 6; i++) { const c = new T3.Group(); for (let k = 0; k < 6; k++) { const m = add(new T3.IcosahedronGeometry(.5 + rnd() * .5, 3), cloudM, (k - 2.5) * .55 + rnd() * .2, rnd() * .35, (rnd() - .5) * .7, true, false); c.add(m); } c.position.set(-9 + i * 3.4, 2.2 + rnd() * .7, -6.2 + rnd() * 1.8); /* behind and above the island, in the window's view, never in front of the camera */ c.userData.v = .25 + rnd() * .25; c.scale.set(1 + rnd() * .4, .75 + rnd() * .2, .9); scene.add(c); clouds.push(c); }
  // the wind, seen: thin trails curling through the air, leaves tumbling by
  const trails = []; for (let i = 0; i < 7; i++) { const g = new T3.BufferGeometry(); g.setAttribute('position', new T3.BufferAttribute(new Float32Array(28 * 3), 3)); const l = new T3.Line(g, new T3.LineBasicMaterial({ color: 0xffffff, transparent: true, opacity: 0, depthWrite: false })); l.userData = { x: -10 + rnd() * 20, y: .6 + rnd() * 2.4, z: -2.5 + rnd() * 5, ph: rnd() * TAU, sp: 4 + rnd() * 3 }; scene.add(l); trails.push(l); }
  const leafG = new T3.PlaneGeometry(.13, .07), leaves = new T3.InstancedMesh(leafG, new T3.MeshStandardMaterial({ side: T3.DoubleSide, roughness: .8 }), 36), leafS = [];
  for (let i = 0; i < 36; i++) { leafS.push({ x: -9 + rnd() * 18, y: .3 + rnd() * 2.5, z: -3 + rnd() * 6, r: rnd() * TAU, s: 1 + rnd() }); leaves.setColorAt(i, new T3.Color(['#e0a24a', '#c2603e', '#8fbf4a', '#d9c25a'][i % 4])); }
  scene.add(leaves);
  // smoke from the chimney
  const smoke = []; for (let i = 0; i < 11; i++) { const m = new T3.Mesh(new T3.IcosahedronGeometry(.13, 1), new T3.MeshStandardMaterial({ color: 0xe8e8ee, transparent: true, opacity: 0, flatShading: true, roughness: 1 })); m.userData.t = i / 11; scene.add(m); smoke.push(m); }
  // rain and snow
  const NR = 700, rPos = new Float32Array(NR * 6), rGeo = new T3.BufferGeometry(); rGeo.setAttribute('position', new T3.BufferAttribute(rPos, 3));
  const rainDrops = Array.from({ length: NR }, () => ({ x: (rnd() - .5) * 11, y: rnd() * 10, z: (rnd() - .5) * 9, v: 11 + rnd() * 5 }));
  const rain = new T3.LineSegments(rGeo, new T3.LineBasicMaterial({ color: 0xc9d8ee, transparent: true, opacity: .55 })); scene.add(rain);
  const NS = 900, sPos = new Float32Array(NS * 3), sGeo = new T3.BufferGeometry(); sGeo.setAttribute('position', new T3.BufferAttribute(sPos, 3));
  const flakes = Array.from({ length: NS }, () => ({ x: (rnd() - .5) * 12, y: rnd() * 10, z: (rnd() - .5) * 10, v: .6 + rnd() * .6, p: rnd() * TAU }));
  const snow = new T3.Points(sGeo, new T3.PointsMaterial({ map: dotTexture(), size: .13, transparent: true, depthWrite: false, color: 0xffffff })); scene.add(snow);
  // the post pass (glass, soft focus, pixels)
  const rt = new T3.WebGLRenderTarget(2, 2, { minFilter: T3.LinearFilter, magFilter: T3.LinearFilter });
  const post = new T3.ShaderMaterial({ vertexShader: POST_VS, fragmentShader: POST_FS, uniforms: { uScene: { value: rt.texture }, uRes: { value: new T3.Vector2(1, 1) }, uT: { value: 0 }, uRain: { value: 0 }, uFog: { value: 0 }, uCold: { value: 0 }, uGlass: { value: opts.glass ? 1 : 0 }, uDay: { value: 1 }, uPixel: { value: 0 } } });
  const postScene = new T3.Scene(), postCam = new T3.OrthographicCamera(-1, 1, 1, -1, 0, 1); postScene.add(new T3.Mesh(new T3.PlaneGeometry(2, 2), post));
  const S = { island: false, h: 16, w: { ...KIND.rain }, want: KIND.rain, acc: 0, flash: 0, t: rnd() * 40, yaw: opts.yaw || 0, yawV: 0, pixel: false, W: 0, H: 0 };
  const C = (a) => new T3.Color(a[0], a[1], a[2]);
  function size() { const r = canvas.getBoundingClientRect(); if (r.width === S.W && r.height === S.H) return; S.W = r.width; S.H = r.height;
    const pr = Math.min(devicePixelRatio || 1, 2); renderer.setPixelRatio(pr); renderer.setSize(r.width, r.height, false);
    rt.setSize(Math.max(2, Math.round(r.width * pr)), Math.max(2, Math.round(r.height * pr))); post.uniforms.uRes.value.set(r.width, r.height); cam.aspect = r.width / r.height; cam.updateProjectionMatrix(); }
  function frame(dt) {
    size(); const w = S.w, e = 1 - Math.exp(-dt * 1.3); for (const k in w) w[k] = lerp(w[k], S.want[k], dt ? e : 1);
    S.t += dt; const t = S.t, h = S.h, day = daylight(h), night = 1 - day;
    S.acc = clamp(S.acc + (w.snow > .5 ? dt * .06 : -dt * .05), 0, 1);
    if (!still && w.storm > .5 && Math.random() < dt * .3) S.flash = 1; S.flash = Math.max(0, S.flash - dt * 2.6);
    // sky and light by the hour, greyed by clouds
    let [st, sb] = skyAt(h); const grey = day > .3 ? [.55, .6, .67] : [.1, .11, .16];
    st = mixv(st, grey, w.cloud * .55); sb = mixv(sb, mixv(grey, [.8, .82, .86], day * .5), w.cloud * .45);
    st = mixv(st, [.12, .13, .17], w.storm * .6); sb = mixv(sb, [.3, .31, .37], w.storm * .5);
    skyMat.uniforms.top.value.copy(C(st)); skyMat.uniforms.bot.value.copy(C(sb));
    const a = (h - 6) / 12 * Math.PI, sd = new T3.Vector3(-Math.cos(a) * .85, Math.sin(a), .45).normalize();
    skyMat.uniforms.sunDir.value.copy(sd); skyMat.uniforms.glow.value = day * (1 - w.cloud * .85);
    sun.position.copy(sd.clone().multiplyScalar(25)); sun.target.position.set(0, 0, 0);
    const dusk = clamp(1 - Math.abs(Math.sin(a)) * 2.2, 0, 1) * day;
    sun.color.setRGB(1, lerp(1, .72, dusk), lerp(.96, .5, dusk)); sun.intensity = day * (1.25 - w.cloud * .75) * (sd.y > 0 ? 1 : 0);
    const md = new T3.Vector3(Math.cos(a) * .7, Math.max(.25, -Math.sin(a)), -.5).normalize();
    if (night > .5) { sun.position.copy(md.clone().multiplyScalar(25)); sun.color.setRGB(.55, .62, .9); sun.intensity = .35 * night * (1 - w.cloud * .7); }
    hemi.color.copy(C(mixv(sb, st, .5))); hemi.groundColor.setRGB(lerp(.12, .3, day), lerp(.14, .36, day), lerp(.2, .26, day)); hemi.intensity = lerp(.32, .62, day) + S.flash * 2.2;
    moon.position.copy(md.clone().multiplyScalar(110)); moon.material.opacity = night * (1 - w.cloud * .85);
    starMat.opacity = night * (1 - w.cloud) * (.7 + .3 * Math.sin(t * 2));
    scene.fog.color.copy(C(sb)); scene.fog.near = lerp(40, 5, w.fog); scene.fog.far = lerp(120, 17, w.fog);
    // snow covers the grass, the roof, the trees; the pond takes the sky
    grass.color.setRGB(.38, .58, .3).lerp(new T3.Color(.96, .97, 1), S.acc); tuft.material.color.setRGB(.3, .5, .25).lerp(new T3.Color(.93, .95, 1), S.acc * .8);
    snowRoof.material.opacity = S.acc; leafM.color.setRGB(.25, .54, .29).lerp(new T3.Color(.9, .93, .98), S.acc * .45); leafM2.color.setRGB(.36, .64, .33).lerp(new T3.Color(.9, .93, .98), S.acc * .45);
    pondM.color.copy(C(mixv(st, [.35, .6, .8], .4))); if (S.acc > .6) pondM.color.lerp(new T3.Color(.85, .9, .96), (S.acc - .6) * 2);
    // night: the windows warm, the lamp lit
    const lit = clamp(night * 1.4 + w.storm * .5 + w.fog * .3, 0, 1);
    winM.emissive.setRGB(1, .7, .35).multiplyScalar(lit * 1.1); homeLight.intensity = lit * 1.1; bulbM.emissive.setRGB(1, .85, .55).multiplyScalar(lit * 1.4); lampLight.intensity = lit * .9;
    // land or island
    landOnly.visible = !S.island; seaOnly.visible = S.island; for (const tr of trees) if (tr.userData.round) tr.visible = !S.island; for (const pm of palms) { pm.visible = S.island; pm.userData.crown.rotation.z = Math.sin(t * 1.4 + pm.userData.p) * (.04 + w.wind * .12) - w.wind * .1; }
    seaMat.uniforms.uT.value = t; seaMat.uniforms.uTop.value.copy(C(st)); seaMat.uniforms.uBot.value.copy(C(sb)); seaMat.uniforms.uSun.value.copy(night > .5 ? md : sd); seaMat.uniforms.uDay.value = Math.max(day, .12 * night); seaMat.uniforms.uWind.value = w.wind + w.storm; seaMat.uniforms.uFog.value = w.fog; seaMat.uniforms.uCam.value.copy(cam.position);
    // the wind, seen: trails, leaves, the grass bending
    const wk = clamp(w.wind + w.storm * .5, 0, 1.4);
    for (const l of trails) { const u = l.userData; u.x += dt * u.sp * (.4 + wk * 1.6); if (u.x > 11) { u.x = -11; u.y = .6 + rnd() * 2.4; u.z = -2.5 + rnd() * 5; } const a = l.geometry.attributes.position;
      for (let k = 0; k < 28; k++) { const x = u.x - k * .12, c = Math.sin(x * .9 + u.ph + t * .5) * .35, loop = k > 10 && k < 20 ? Math.sin((k - 10) / 10 * Math.PI) * .25 : 0; a.setXYZ(k, x, u.y + c + loop, u.z + Math.cos(x * .7 + u.ph) * .3); }
      a.needsUpdate = true; l.material.opacity = clamp((wk - .3) * .7, 0, .5) * clamp(1 - Math.abs(u.x) / 11, 0, 1) * (day > .3 ? 1 : .5); }
    leaves.visible = wk > .25;
    if (leaves.visible) { leafS.forEach((L, i) => { L.x += dt * (1.5 + wk * 4) * L.s; L.y += Math.sin(t * 3 + i) * dt * .8 - dt * .15; L.r += dt * 6 * L.s; if (L.x > 9 || L.y < -.5) { L.x = -9; L.y = .5 + rnd() * 2.6; L.z = -3 + rnd() * 6; } dm.position.set(L.x, L.y, L.z); dm.rotation.set(L.r, L.r * .7, L.r * .4); dm.scale.setScalar(1); dm.updateMatrix(); leaves.setMatrixAt(i, dm.matrix); }); leaves.instanceMatrix.needsUpdate = true; }
    if (wk > .05 || S.swayed) { S.swayed = wk > .05; tuftBase.forEach((b, i) => { dm.position.set(b.x, top, b.z); dm.rotation.set(0, b.ry, b.rz - (Math.sin(t * 3.2 + b.x * 1.3 + b.z) * .25 + .35) * wk); dm.scale.set(b.sx, b.sy, b.sx); dm.updateMatrix(); tuft.setMatrixAt(i, dm.matrix); }); tuft.instanceMatrix.needsUpdate = true; }
    // wind in the trees
    for (const tr of trees) { tr.rotation.z = Math.sin(t * 1.6 + tr.userData.p) * (.02 + w.wind * .09) - w.wind * .08; tr.rotation.x = Math.sin(t * 1.1 + tr.userData.p) * .015 * (1 + w.wind * 3); }
    // clouds, as many as the weather has, drifting
    const nC = Math.round(w.cloud * clouds.length + .2);
    cloudM.color.setRGB(1, 1, 1).lerp(new T3.Color(.45, .47, .55), w.rain * .5 + w.storm * .45); cloudM.emissive.setRGB(.42, .43, .46).multiplyScalar(day * (1 - w.rain * .5 - w.storm * .4) + .04);
    clouds.forEach((c, i) => { c.visible = i < nC; c.position.x += dt * c.userData.v * (1 + (w.wind + w.storm * .5) * 5); if (c.position.x > 11) c.position.x = -11; });
    // smoke
    const ch = new T3.Vector3(.45, 1.95, .25); house.localToWorld(ch);
    for (const m of smoke) { m.userData.t = (m.userData.t + dt * .22) % 1; const k = m.userData.t; const wk = w.wind + w.storm * .6; m.position.set(ch.x + Math.pow(k, 1.25) * (.25 + wk * 3.4) + Math.sin(k * 9 + t * (1 + wk * 3)) * (.05 + wk * .08), ch.y + k * (1.7 - wk * 1.05), ch.z + Math.sin(k * 5 + t) * .06 * wk); m.scale.setScalar(.6 + k * 2.2); m.material.opacity = (1 - k) * .55 * (1 - w.rain * .5); m.material.color.setRGB(lerp(.4, .92, day), lerp(.4, .92, day), lerp(.45, .95, day)); }
    // rain and snow, as much as the weather has
    const nr = Math.round(NR * w.rain), sl = .2 + w.wind * .6;
    for (let i = 0; i < nr; i++) { const d = rainDrops[i]; d.y -= d.v * dt; d.x += d.v * sl * .3 * dt; if (d.y < -.1 || d.x > 6) { d.y = 8 + rnd() * 3; d.x = (rnd() - .5) * 11 - 1; } const o = i * 6; rPos[o] = d.x; rPos[o + 1] = d.y; rPos[o + 2] = d.z; rPos[o + 3] = d.x - sl * .12; rPos[o + 4] = d.y + .35; rPos[o + 5] = d.z; }
    rGeo.setDrawRange(0, nr * 2); rGeo.attributes.position.needsUpdate = true; rain.material.color.setRGB(lerp(.55, .8, day), lerp(.6, .85, day), lerp(.75, .95, day));
    const ns = Math.round(NS * w.snow);
    for (let i = 0; i < ns; i++) { const d = flakes[i]; d.p += dt; d.y -= d.v * dt; d.x += (Math.sin(d.p) * .3 + w.wind * 1.2) * dt; if (d.y < -.05) { d.y = 8 + rnd() * 2; d.x = (rnd() - .5) * 12; } if (d.x > 7) d.x = -7; sPos[i * 3] = d.x; sPos[i * 3 + 1] = d.y; sPos[i * 3 + 2] = d.z; }
    sGeo.setDrawRange(0, ns); sGeo.attributes.position.needsUpdate = true; snow.material.color.setRGB(lerp(.6, 1, day), lerp(.62, 1, day), lerp(.75, 1, day));
    // the camera: it turns slowly (and with her finger in the big view), a gentle bob
    if (!S.drag) { S.yaw += S.yawV * dt; S.yawV *= Math.exp(-dt * 2); if (!opts.free) S.yaw = lerp(S.yaw, Math.sin(t * .06) * .5, dt * .5); else S.yaw += dt * .04; }
    const fovh = 2 * Math.atan(Math.tan(cam.fov * Math.PI / 360) * cam.aspect), dist = Math.max(opts.near || 11, 4.1 / Math.tan(fovh / 2));
    cam.position.set(Math.sin(S.yaw) * dist, dist * .38 + Math.sin(t * .4) * .1, Math.cos(S.yaw) * dist); cam.lookAt(0, (opts.look || .2) - (S.island ? .45 : 0), 0);
    // render, then the glass
    post.uniforms.uT.value = t; post.uniforms.uRain.value = w.rain; post.uniforms.uFog.value = w.fog; post.uniforms.uCold.value = Math.max(w.snow * .9, S.acc * .6); post.uniforms.uDay.value = day; post.uniforms.uPixel.value = S.pixel ? 1 : 0;
    renderer.setRenderTarget(rt); renderer.render(scene, cam); renderer.setRenderTarget(null); renderer.render(postScene, postCam);
  }
  return { S, frame, set(hr, kind) { S.h = hr; S.want = KIND[kind]; } };
}


// What WuOS can read back (a window that stays empty says why): loading, ok, or the error.
window.meteoStatus = 'loading';
window.addEventListener('error', e => { window.meteoStatus = 'error: ' + (e.message || 'script'); });
const BIG = new URLSearchParams(location.search).get('big') === '1';
const view = document.getElementById('c');
let world = null;
try { world = makeWorld(view, BIG ? { glass: false, free: true, near: 12, look: -.4, yaw: .3 } : { glass: true, near: 12.5, look: -.35 }); } catch (e) { document.body.style.background = '#1b2140'; window.meteoStatus = 'nowebgl: ' + (e && e.message || e); }
// What WuOS tells: { hour (the place's, 14.5 = 14:30), kind ('rain'…), island, pixel }
window.meteoSet = function (o) {
  if (!world || !o) return;
  if (typeof o.hour === 'number') world.S.h = Math.max(0, Math.min(23.99, o.hour));
  if (KIND[o.kind]) world.S.want = KIND[o.kind];
  world.S.island = !!o.island; world.S.pixel = !!o.pixel;
  slow = !!o.slow;
};
// Power saving: still drawn, but once a second (never a blank window)
let slow = false, drawn = 0;
// In the big view: turned with a finger, with a little momentum
if (BIG && world) {
  let lx = 0;
  view.addEventListener('pointerdown', e => { world.S.drag = true; lx = e.clientX; view.setPointerCapture(e.pointerId); });
  view.addEventListener('pointermove', e => { if (!world.S.drag) return; const d = (e.clientX - lx) / view.clientWidth * 4; lx = e.clientX; world.S.yaw -= d; world.S.yawV = -d * 30; });
  const up = () => { world.S.drag = false; }; view.addEventListener('pointerup', up); view.addEventListener('pointercancel', up);
}
let last = performance.now();
function loop(now) {
  requestAnimationFrame(loop);
  if (!world || (slow && now - drawn < 1000)) return;
  const dt = Math.min(slow ? 1 : .05, (now - last) / 1000); last = now; drawn = now;
  try { world.frame(still ? 0 : dt); if (window.meteoStatus === 'loading') window.meteoStatus = 'ok'; } catch (e) { window.meteoStatus = 'error: ' + (e && e.message || e); }
}
requestAnimationFrame(loop);
})();
