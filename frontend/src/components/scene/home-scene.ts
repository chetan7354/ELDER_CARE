import {
  ACESFilmicToneMapping, BoxGeometry, CircleGeometry, Color, CylinderGeometry, DirectionalLight, ExtrudeGeometry, Group,
  HemisphereLight, IcosahedronGeometry, LatheGeometry, MathUtils, Mesh, MeshBasicMaterial, MeshStandardMaterial, PCFSoftShadowMap,
  PerspectiveCamera, PointLight, RingGeometry, Scene, ShadowMaterial, Shape, SphereGeometry, Vector2, Vector3, WebGLRenderer,
  type BufferGeometry, type Material,
} from "three";
import { RoundedBoxGeometry } from "three/addons/geometries/RoundedBoxGeometry.js";

/**
 * The parent's home in the middle of three circles of people: family, care team, nearest helpers.
 * Built from simple shapes in code, so there is no model file to download.
 */
export type HomeState = {
  /** 0 = nine in the morning, 0.5 = two in the afternoon, 0.75 = sunset, 1 = eight in the evening. */
  time: number;
  /** How many circles have been asked: 0 none, 1 family, 2 care team, 3 helpers. Fractions draw the circle part of the way. */
  reach: number;
  /** 0 = the nearest helper is on their circle, 1 = at the door. */
  arrive: number;
  /** 0..1: is the phone ringing. */
  ring: number;
  /** 0 = close to the house, 1 = far enough to see all three circles. */
  wide: number;
};

const RADII = [4, 5.15, 6.35];
const lerp = MathUtils.lerp;
const clamp01 = (v: number) => MathUtils.clamp(v, 0, 1);

type Key = { t: number; pos: [number, number, number]; sun: string; power: number; sky: string; ground: string; fill: number; night: number };
const LIGHT: Key[] = [
  { t: 0, pos: [8, 6.5, 5], sun: "#ffdcae", power: 3.3, sky: "#dcefff", ground: "#d9c9a8", fill: 1.25, night: 0 },
  { t: 0.5, pos: [2, 11, 5], sun: "#fff4e0", power: 3.5, sky: "#eaf6ff", ground: "#d8d2bd", fill: 1.45, night: 0 },
  { t: 0.75, pos: [-8, 3.6, 5], sun: "#ff9348", power: 3, sky: "#ffd9b5", ground: "#a37b62", fill: 0.95, night: 0.35 },
  { t: 1, pos: [-6, 9, 6], sun: "#9cc3e6", power: 1.25, sky: "#6c9fb0", ground: "#2a4a4c", fill: 1.15, night: 1 },
];

export function createHomeScene(canvas: HTMLCanvasElement) {
  const renderer = new WebGLRenderer({ canvas, alpha: true, antialias: true, powerPreference: "low-power" });
  renderer.toneMapping = ACESFilmicToneMapping;
  renderer.toneMappingExposure = 1.3;
  renderer.shadowMap.enabled = true;
  renderer.shadowMap.type = PCFSoftShadowMap;

  const scene = new Scene();
  const camera = new PerspectiveCamera(24, 1, 1, 80);
  const world = new Group();
  scene.add(world);

  const used: (BufferGeometry | Material)[] = [];
  const mat = (color: string, roughness = 0.86) => { const m = new MeshStandardMaterial({ color, roughness }); used.push(m); return m; };
  const add = (g: BufferGeometry, m: Material, x: number, y: number, z: number, parent: Group = world, shadow = true) => {
    const mesh = new Mesh(g, m);
    mesh.position.set(x, y, z);
    mesh.castShadow = shadow; mesh.receiveShadow = shadow;
    parent.add(mesh); used.push(g);
    return mesh;
  };
  const box = (w: number, h: number, d: number, r = 0.03) => (r ? new RoundedBoxGeometry(w, h, d, 2, r) : new BoxGeometry(w, h, d));

  const lime = mat("#f3ecdd"), peacock = mat("#17766d"), stone = mat("#d3dcd4"), tile = mat("#b9583a"), wood = mat("#6f3d22"),
    dark = mat("#243230", 0.6), leaf = mat("#4f8a56"), leafDeep = mat("#33704a"), marigold = mat("#f2a11d"), orange = mat("#e4701e"), white = mat("#f8f6ef"), red = mat("#c4161c");
  const pane = new MeshStandardMaterial({ color: "#9cc3c4", roughness: 0.25, emissive: new Color("#ffb648"), emissiveIntensity: 0 });
  used.push(pane);

  // --- Ground: a round courtyard, and a surface that only shows shadows so the page colour is the sky and the earth. ---
  const catcher = new ShadowMaterial({ opacity: 0.2 });
  add(new CircleGeometry(16, 48), catcher, 0, -0.001, 0).rotation.x = -Math.PI / 2;
  add(new CylinderGeometry(3.05, 3.15, 0.18, 72), stone, 0, 0.09, 0);

  // --- The house. ---
  const house = new Group();
  house.position.set(0, 0.18, -0.15);
  world.add(house);
  const b = (w: number, h: number, d: number, m: Material, x: number, y: number, z: number, r = 0.03) => add(box(w, h, d, r), m, x, y, z, house);
  b(3.1, 0.16, 3.3, white, -0.2, 0.08, 0.2, 0.04);
  b(2.5, 1.5, 2, lime, -0.3, 0.9, -0.4);
  b(2.53, 0.42, 2.03, peacock, -0.3, 0.37, -0.4);
  b(2.66, 0.1, 2.16, white, -0.3, 1.7, -0.4);
  b(2.66, 0.2, 0.08, lime, -0.3, 1.84, 0.64); b(2.66, 0.2, 0.08, lime, -0.3, 1.84, -1.44);
  b(0.08, 0.2, 2.16, lime, 0.99, 1.84, -0.4); b(0.08, 0.2, 2.16, lime, -1.59, 1.84, -0.4);
  b(1.15, 0.85, 1.1, lime, -0.95, 2.16, -0.85); b(1.15 + 0.12, 0.08, 1.22, white, -0.95, 2.62, -0.85);
  b(0.34, 0.6, 0.04, peacock, -0.75, 2.05, -0.28, 0.01);
  // Water tank on the roof.
  add(new CylinderGeometry(0.28, 0.3, 0.46, 24), dark, 0.5, 2.12, -0.95, house);
  add(new CylinderGeometry(0.1, 0.2, 0.09, 20), dark, 0.5, 2.39, -0.95, house);
  // Verandah.
  const roof = b(2.75, 0.07, 0.86, tile, -0.3, 1.53, 0.98, 0.02);
  roof.rotation.x = 0.17;
  for (let i = 0; i < 9; i++) { const rib = b(0.05, 0.05, 0.86, tile, -1.52 + i * 0.305, 1.58, 0.98, 0.02); rib.rotation.x = 0.17; }
  for (const x of [-1.5, 0.9]) { add(new CylinderGeometry(0.055, 0.07, 1.3, 16), white, x, 0.8, 1.3, house); b(0.2, 0.08, 0.2, white, x, 0.2, 1.3); }
  // Arched door with a marigold garland.
  const arch = new Shape();
  arch.moveTo(-0.27, 0); arch.lineTo(-0.27, 0.75); arch.absarc(0, 0.75, 0.27, Math.PI, 0, true); arch.lineTo(0.27, 0); arch.closePath();
  const extrude = { depth: 0.05, bevelEnabled: false, curveSegments: 16 };
  const frame = add(new ExtrudeGeometry(arch, extrude), white, 0.15, 0.15, 0.585, house); frame.scale.set(1.2, 1.1, 1);
  const door = add(new ExtrudeGeometry(arch, extrude), wood, 0.15, 0.15, 0.61, house);
  door.receiveShadow = true;
  const bead = new SphereGeometry(0.042, 10, 8);
  for (let i = 0; i <= 14; i++) {
    const u = i / 14, sag = Math.sin(u * Math.PI * 3);
    add(bead, i % 2 ? marigold : orange, -0.25 + u * 0.8, 1.27 - Math.abs(sag) * 0.09, 0.7, house);
  }
  // Windows.
  const window_ = (x: number, y: number, z: number, turn: number) => {
    const g = new Group(); g.position.set(x, y, z); g.rotation.y = turn; house.add(g);
    add(box(0.62, 0.62, 0.05, 0.02), white, 0, 0, 0, g); add(box(0.5, 0.5, 0.06, 0), pane, 0, 0, 0.006, g, false);
    for (const k of [-0.125, 0, 0.125]) add(box(0.018, 0.5, 0.02, 0), dark, k, 0, 0.045, g, false);
  };
  window_(-0.95, 0.98, 0.61, 0); window_(0.96, 0.98, -0.1, Math.PI / 2); window_(0.96, 0.98, -0.95, Math.PI / 2);

  // Tulsi planter, tree and steps.
  add(box(0.44, 0.2, 0.44), white, 1.75, 0.28, 1.35); add(box(0.32, 0.3, 0.32), peacock, 1.75, 0.52, 1.35);
  add(new IcosahedronGeometry(0.2, 1), leaf, 1.75, 0.82, 1.35); add(new IcosahedronGeometry(0.13, 1), leafDeep, 1.85, 0.98, 1.3);
  add(new CylinderGeometry(0.07, 0.12, 1.5, 10), wood, -2.35, 0.9, -0.9);
  const crown = new IcosahedronGeometry(0.62, 2);
  add(crown, leafDeep, -2.35, 1.95, -0.9); add(crown, leaf, -2.0, 2.25, -1.15).scale.setScalar(0.75); add(crown, leaf, -2.65, 2.3, -0.6).scale.setScalar(0.62);
  add(box(0.8, 0.1, 0.35), white, 0.15, 0.23, 1.95);

  // --- People: turned wooden figures. ---
  const profile = [[0, 0], [0.2, 0], [0.215, 0.05], [0.19, 0.25], [0.13, 0.46], [0.075, 0.55], [0, 0.56]].map(([x, y]) => new Vector2(x, y));
  const body = new LatheGeometry(profile, 28), head = new SphereGeometry(0.135, 24, 18), hair = new SphereGeometry(0.145, 24, 12, 0, Math.PI * 2, 0, Math.PI * 0.46);
  used.push(body, head, hair);
  const skins = [mat("#a8704a"), mat("#8a5637"), mat("#bd8459")], black = mat("#1d1a19"), grey = mat("#e6e4df");
  const person = (color: string, skin: number, h: Material = black) => {
    const g = new Group(), m = mat(color, 0.7);
    add(body, m, 0, 0, 0, g); add(head, skins[skin], 0, 0.67, 0, g);
    const cap = add(hair, h, 0, 0.685, -0.012, g); cap.rotation.x = -0.35;
    return g;
  };
  // The parent, sitting on the verandah.
  const parent = person("#e9a13a", 0, grey);
  add(new SphereGeometry(0.065, 14, 10), grey, 0, 0.74, -0.14, parent);
  parent.position.set(-0.8, 0.36, 1.5); parent.rotation.y = 0.45; parent.scale.setScalar(0.92); house.add(parent);
  b(0.5, 0.2, 0.42, wood, -0.8, 0.27, 1.48, 0.04);

  type Circle = { group: Group; lit: Mesh; base: MeshBasicMaterial; spin: number; figures: Group[] };
  const circles: Circle[] = RADII.map((r, i) => {
    const group = new Group(); group.position.y = 0.012; world.add(group);
    const base = new MeshBasicMaterial({ color: "#8aa39a", transparent: true, opacity: 0.5 }), glow = new MeshBasicMaterial({ color: "#f2a11d" });
    used.push(base, glow);
    const track = add(new RingGeometry(r - 0.012, r + 0.012, 160), base, 0, 0, 0, world, false); track.rotation.x = -Math.PI / 2; track.position.y = 0.01;
    const lit = add(new RingGeometry(r - 0.045, r + 0.045, 160, 1, -Math.PI / 2, Math.PI * 2), glow, 0, 0, 0, world, false); lit.rotation.x = -Math.PI / 2; lit.position.y = 0.014;
    return { group, lit, base, spin: [0.24, -0.17, 0.11][i], figures: [] };
  });
  const place = (i: number, angle: number, g: Group) => {
    g.position.set(Math.sin(angle) * RADII[i], 0, Math.cos(angle) * RADII[i]); g.rotation.y = angle + Math.PI;
    circles[i].group.add(g); circles[i].figures.push(g);
  };
  place(0, 0.95, person("#17766d", 2)); place(0, 5.3, person("#c2553b", 0)); place(0, 3.1, person("#35536e", 1));
  place(1, 0.2, person("#2f6f86", 1)); place(1, 2.5, person("#2f6f86", 2)); place(1, 4.4, person("#2f6f86", 0));
  place(2, 1.55, person("#6a4c7c", 0)); place(2, 3.6, person("#4f6b3a", 2)); place(2, 5.6, person("#a4632c", 1));
  // The hospital's van, on the helpers' circle.
  const van = new Group();
  add(box(1.0, 0.46, 0.5, 0.08), white, 0, 0.36, 0, van); add(box(0.34, 0.3, 0.46, 0.06), white, 0.58, 0.27, 0, van);
  add(box(1.01, 0.07, 0.51, 0), red, 0, 0.28, 0, van, false); add(box(0.07, 0.2, 0.52, 0), red, -0.1, 0.44, 0, van, false); add(box(0.2, 0.07, 0.52, 0), red, -0.1, 0.44, 0, van, false);
  const wheel = new CylinderGeometry(0.11, 0.11, 0.54, 18); wheel.rotateX(Math.PI / 2);
  add(wheel, dark, -0.3, 0.11, 0, van); add(wheel, dark, 0.45, 0.11, 0, van);
  van.position.set(Math.sin(0.3) * RADII[2], 0, Math.cos(0.3) * RADII[2]); van.rotation.y = 0.3; world.add(van);
  // The nearest helper, who walks to the door.
  const helper = person("#f2a11d", 1); world.add(helper);
  const helperHome = 0.62, from = new Vector3(), to = new Vector3(0.72, 0.2, 2.15);

  // Ringing phone: circles spreading over the courtyard.
  const waves = [0, 1, 2].map(() => {
    const m = new MeshBasicMaterial({ color: "#f2a11d", transparent: true, opacity: 0, depthWrite: false }); used.push(m);
    const w = add(new RingGeometry(0.965, 1, 96), m, 0, 0.2, 0.3, world, false); w.rotation.x = -Math.PI / 2;
    return w;
  });

  // --- Light. ---
  const sky = new HemisphereLight("#ffffff", "#cccccc", 1), sun = new DirectionalLight("#ffffff", 3), porch = new PointLight("#ffab45", 0, 7, 1.6);
  sun.castShadow = true;
  sun.shadow.mapSize.set(1024, 1024); sun.shadow.radius = 5; sun.shadow.bias = -0.0006; sun.shadow.normalBias = 0.03;
  Object.assign(sun.shadow.camera, { left: -7.5, right: 7.5, top: 7.5, bottom: -7.5, near: 1, far: 30 });
  porch.position.set(0.15, 1.35, 1.35); house.add(porch);
  scene.add(sky, sun);
  const cA = new Color(), cB = new Color();
  const mix = (target: Color, a: string, z: string, u: number) => target.copy(cA.set(a)).lerp(cB.set(z), u);
  const light = (t: number) => {
    let i = 0; while (i < LIGHT.length - 2 && t > LIGHT[i + 1].t) i++;
    const a = LIGHT[i], z = LIGHT[i + 1], u = clamp01((t - a.t) / (z.t - a.t));
    sun.position.set(lerp(a.pos[0], z.pos[0], u), lerp(a.pos[1], z.pos[1], u), lerp(a.pos[2], z.pos[2], u));
    sun.intensity = lerp(a.power, z.power, u); sky.intensity = lerp(a.fill, z.fill, u);
    mix(sun.color, a.sun, z.sun, u); mix(sky.color, a.sky, z.sky, u); mix(sky.groundColor, a.ground, z.ground, u);
    const night = lerp(a.night, z.night, u);
    pane.emissiveIntensity = night * 2.6; porch.intensity = night * 9; catcher.opacity = lerp(0.2, 0.42, night);
    circles.forEach((c) => c.base.color.set("#8aa39a").lerp(cA.set("#4f8583"), night));
  };

  // --- Frame. ---
  const now: HomeState = { time: 0, reach: 0, arrive: 0, ring: 0, wide: 0 };
  const want: HomeState = { ...now };
  const look = { x: 0, y: 0, drag: 0, speed: 0 }, eye = { x: 0, y: 0 };
  let clock = 0, fit = 1;

  const draw = (dt: number) => {
    clock += dt;
    const ease = dt === 0 ? 1 : 1 - Math.exp(-dt * 4.5);
    (Object.keys(now) as (keyof HomeState)[]).forEach((k) => { now[k] = lerp(now[k], want[k], ease); });
    eye.x = lerp(eye.x, look.x, ease); eye.y = lerp(eye.y, look.y, ease);
    look.drag += look.speed * dt; look.speed *= Math.exp(-dt * 2.4);

    light(now.time);
    circles.forEach((c, i) => {
      const p = clamp01(now.reach - i);
      c.lit.geometry.setDrawRange(0, Math.round(160 * p) * 6); c.lit.visible = p > 0.005;
      c.group.rotation.y = Math.sin(clock * 0.22 + i) * c.spin; // a slow sway, so nobody walks through the van
      // Each person gives a small hop as their circle is asked.
      c.figures.forEach((f, k) => { f.position.y = Math.max(0, Math.sin(clamp01(p * 1.6 - k * 0.2) * Math.PI)) * 0.32; });
    });
    from.set(Math.sin(helperHome) * RADII[2], 0, Math.cos(helperHome) * RADII[2]);
    const a = MathUtils.smootherstep(now.arrive, 0, 1);
    helper.position.lerpVectors(from, to, a);
    helper.position.y += a > 0.01 && a < 0.985 ? Math.abs(Math.sin(a * Math.PI * 9)) * 0.07 : 0;
    helper.rotation.y = Math.atan2(to.x - from.x, to.z - from.z);
    waves.forEach((w, i) => {
      const u = (clock * 0.42 + i / 3) % 1, s = lerp(0.6, 3.6, u);
      w.scale.set(s, s, 1); (w.material as MeshBasicMaterial).opacity = now.ring * (1 - u) * 0.85; w.visible = now.ring > 0.02;
    });
    world.rotation.y = -0.62 + look.drag + eye.x * 0.12;
    const dist = lerp(23.5, 34, now.wide) * fit;
    camera.position.set(0, dist * (0.46 - eye.y * 0.035), dist * 0.89);
    camera.lookAt(0, 0.75, 0);
    renderer.render(scene, camera);
  };

  return {
    set: (s: HomeState) => { Object.assign(want, s); },
    point: (x: number, y: number) => { look.x = x; look.y = y; },
    drag: (dx: number) => { look.drag += dx; look.speed = 0; },
    fling: (v: number) => { look.speed = MathUtils.clamp(v, -3, 3); },
    /** The scene is composed inside a square frame (centre and size in canvas pixels) but painted across the whole canvas. */
    resize: (w: number, h: number, dpr: number, frame: { x: number; y: number; size: number }) => {
      renderer.setPixelRatio(dpr); renderer.setSize(w, h, false);
      fit = h / frame.size; camera.aspect = w / h;
      // On a tall phone the camera stands far back; the view must still reach past the house.
      camera.far = 34 * fit + 30;
      camera.setViewOffset(w, h, w / 2 - frame.x, h / 2 - frame.y, w, h);
    },
    draw,
    dispose: () => { used.forEach((u) => u.dispose()); renderer.dispose(); },
  };
}
export type HomeScene = ReturnType<typeof createHomeScene>;
