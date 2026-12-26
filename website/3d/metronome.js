// 3D hero. Reads `phase` and `bpm` from the script in the page, which also owns the tempo controls.
import {
  CapsuleGeometry, CylinderGeometry, DirectionalLight, ExtrudeGeometry, Group, Mesh,
  MeshBasicMaterial, MeshPhysicalMaterial, PCFShadowMap, PMREMGenerator, PerspectiveCamera, PlaneGeometry,
  SRGBColorSpace, Scene, ShadowMaterial, Shape, ShapeGeometry, TextureLoader, Vector2, WebGLRenderer,
} from "three";
import { RoomEnvironment } from "three/examples/jsm/environments/RoomEnvironment.js";
import screenshot from "../public/img/player.webp";

const canvas = document.querySelector("#scene");
const hero = canvas.parentElement;
const still = matchMedia("(prefers-reduced-motion: reduce)").matches;

// Logo units (512 px square) to scene units, with the base of the M on the floor.
const at = (x, y) => new Vector2((x - 256) / 100, (438 - y) / 100);

/** The M of the logo with its rounded outline, traced as a single shape. */
function letterShape() {
  const p = [[146, 184], [256, 350], [366, 184], [424, 420], [312, 420], [256, 366], [200, 420], [88, 420]].map(([x, y]) => at(x, y)).reverse();
  const r = 0.18, points = [];
  p.forEach((v, i) => {
    const a = v.clone().sub(p.at(i - 1)).normalize(), b = p[(i + 1) % p.length].clone().sub(v).normalize();
    const na = new Vector2(a.y, -a.x), nb = new Vector2(b.y, -b.x);
    const turn = a.cross(b);
    if (turn > 0) {
      const from = Math.atan2(na.y, na.x), sweep = Math.atan2(turn, a.dot(b));
      for (let k = 0; k <= 10; k++) {
        const t = from + (sweep * k) / 10;
        points.push(new Vector2(v.x + r * Math.cos(t), v.y + r * Math.sin(t)));
      }
    } else {
      points.push(v.clone().addScaledVector(na.add(nb).normalize(), r / Math.sqrt((1 + a.dot(b)) / 2)));
    }
  });
  return new Shape(points);
}

function roundedRect(w, h, r) {
  const s = new Shape(), x = -w / 2, y = -h / 2;
  s.moveTo(x + r, y).lineTo(x + w - r, y).absarc(x + w - r, y + r, r, -Math.PI / 2, 0);
  s.lineTo(x + w, y + h - r).absarc(x + w - r, y + h - r, r, 0, Math.PI / 2);
  s.lineTo(x + r, y + h).absarc(x + r, y + h - r, r, Math.PI / 2, Math.PI);
  s.lineTo(x, y + r).absarc(x + r, y + r, r, Math.PI, Math.PI * 1.5);
  return s;
}

function start() {
  const renderer = new WebGLRenderer({ canvas, antialias: true, alpha: true });
  renderer.setPixelRatio(Math.min(devicePixelRatio, 2));
  renderer.shadowMap.enabled = true;
  renderer.shadowMap.type = PCFShadowMap;

  const scene = new Scene();
  scene.environment = new PMREMGenerator(renderer).fromScene(new RoomEnvironment(), 0.04).texture;
  scene.environmentIntensity = 0.42;
  const camera = new PerspectiveCamera(24, 1, 0.1, 60);

  const sun = new DirectionalLight(0xfff0dc, 2.1);
  sun.position.set(-5, 8, 7);
  sun.castShadow = true;
  sun.shadow.mapSize.set(2048, 2048);
  sun.shadow.radius = 7;
  sun.shadow.normalBias = 0.03;
  Object.assign(sun.shadow.camera, { left: -7, right: 7, top: 7, bottom: -5, near: 1, far: 26 });
  scene.add(sun);

  const solid = (geometry, color, extra) => {
    const m = new Mesh(geometry, new MeshPhysicalMaterial({ color, roughness: 0.38, clearcoat: 0.5, clearcoatRoughness: 0.3, ...extra }));
    m.castShadow = m.receiveShadow = true;
    return m;
  };

  const rig = new Group();
  scene.add(rig);

  const depth = 0.9, bevel = 0.07;
  const letter = solid(new ExtrudeGeometry(letterShape(), { depth: depth - bevel * 2, bevelSize: bevel, bevelOffset: -bevel, bevelThickness: bevel, bevelSegments: 6 }), 0xff5a26);
  letter.geometry.translate(0, 0, -depth / 2 + bevel);

  // The metronome stands in front and to the left of the phone, so the needle never crosses the screen.
  const metronome = new Group();
  metronome.scale.setScalar(0.66);
  metronome.position.set(-1.85, 0, 0.9);
  metronome.add(letter);
  rig.add(metronome);

  // The needle turns on the bottom of the V. Its weight slides up for slow tempos, as on a real metronome.
  const needle = new Group(), length = 3.5;
  needle.position.set(0, 0.86, 0);
  const rod = solid(new CapsuleGeometry(0.085, length, 8, 24), 0xfff4df);
  rod.position.y = length / 2;
  const weight = solid(new CylinderGeometry(0.33, 0.33, 0.34, 64), 0xfff4df);
  weight.rotation.x = Math.PI / 2;
  needle.add(rod, weight);
  metronome.add(needle);

  const phone = new Group(), w = 2.5, h = 5.27;
  const body = solid(new ExtrudeGeometry(roundedRect(w + 0.16, h + 0.16, 0.36), { depth: 0.16, bevelSize: 0.04, bevelThickness: 0.04, bevelSegments: 4, curveSegments: 24 }), 0x1a1410, { roughness: 0.3 });
  const glass = new ShapeGeometry(roundedRect(w, h, 0.28), 24);
  const pos = glass.attributes.position, uv = glass.attributes.uv;
  for (let i = 0; i < pos.count; i++) uv.setXY(i, pos.getX(i) / w + 0.5, pos.getY(i) / h + 0.5);
  const screen = new Mesh(glass, new MeshBasicMaterial({ color: 0x000000, toneMapped: false }));
  screen.position.z = 0.205;
  const shade = new Mesh(glass, new ShadowMaterial({ opacity: 0.35 }));
  shade.position.z = 0.21;
  shade.receiveShadow = true;
  phone.add(body, screen, shade);
  phone.position.set(1.15, h / 2 + 0.1, -0.5);
  phone.rotation.set(-0.06, -0.42, 0);
  rig.add(phone);

  const floor = new Mesh(new PlaneGeometry(60, 60), new ShadowMaterial({ color: 0x7a1d00, opacity: 0.42 }));
  floor.rotation.x = -Math.PI / 2;
  floor.receiveShadow = true;
  scene.add(floor);

  function resize() {
    const W = hero.clientWidth, H = hero.clientHeight, stage = document.querySelector(".metronome");
    const box = stage.getBoundingClientRect(), top = hero.getBoundingClientRect();
    renderer.setSize(W, H, false);
    // Aim at the middle of the stage, which sits beside the text or below it on phones.
    const cx = box.left - top.left + box.width / 2, cy = box.top - top.top + box.height / 2;
    camera.aspect = W / H;
    const visible = Math.min(box.height / 6.3, box.width / 5.4); // pixels per scene unit
    const distance = H / visible / (2 * Math.tan((camera.fov * Math.PI) / 360));
    camera.position.set(0, 2.55 + distance * 0.16, distance);
    camera.lookAt(-0.12, 2.55, 0);
    camera.setViewOffset(W, H, W / 2 - cx, H / 2 - cy, W, H);
  }

  const aim = { x: 0, y: 0 };
  if (!still) addEventListener("pointermove", (e) => {
    if (e.pointerType !== "touch") { aim.x = e.clientX / innerWidth - 0.5; aim.y = e.clientY / innerHeight - 0.5; }
  });

  let weightAt = 0, inView = true, id = 0;
  function draw() {
    id = inView ? requestAnimationFrame(draw) : 0;
    needle.rotation.z = -0.3 * Math.sin(phase);
    const target = 3.1 - ((bpm.value - 40) / 160) * 1.25;
    weightAt += (target - weightAt) * (weightAt ? 0.12 : 1);
    weight.position.y = weightAt;
    rig.rotation.y += (0.32 + aim.x * 0.45 - rig.rotation.y) * 0.06;
    rig.rotation.x += (aim.y * 0.08 - rig.rotation.x) * 0.06;
    renderer.render(scene, camera);
  }
  rig.rotation.y = 0.32;

  new TextureLoader().load(screenshot, (map) => {
    map.colorSpace = SRGBColorSpace;
    map.anisotropy = renderer.capabilities.getMaxAnisotropy();
    screen.material.map = map;
    screen.material.color.set(0xffffff);
    screen.material.needsUpdate = true;
    document.documentElement.classList.add("has-3d");
    resize();
    new ResizeObserver(resize).observe(hero);
    new IntersectionObserver(([e]) => { inView = e.isIntersecting; if (inView && !id) draw(); }).observe(hero);
  });
}

// Without WebGL, or with data saving on, show the flat version.
const showFlat = () => document.documentElement.classList.add("no-3d");
if (navigator.connection?.saveData) showFlat();
else try { start(); } catch (error) { console.warn("3D hero is off", error); showFlat(); }
