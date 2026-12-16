// SpaceWise 3D viewer: point cloud + measured box with W/D/H labels.
// Shared by index.html (web app) and viewer.html (embedded in the Android app's WebView).
// createViewer(el, {dark}) -> { show(result, fileBase), setObjOnly(on), fit(), setDark(on) }
// Throws if three.js cannot be loaded (callers show a fallback message).

const fmt0 = (x) => (x == null || isNaN(x)) ? '—' : Number(x).toFixed(0);

async function loadThree() {
  try {
    const THREE = await import('three');
    const { OrbitControls } = await import('three/addons/OrbitControls.js');
    const { PLYLoader } = await import('three/addons/PLYLoader.js');
    return { THREE, OrbitControls, PLYLoader };
  } catch (e) {
    console.warn('local three.js failed, trying CDN', e);
    const cdn = 'https://cdn.jsdelivr.net/npm/three@0.170.0/';
    const THREE = await import(cdn + 'build/three.module.js');
    const { OrbitControls } = await import(cdn + 'examples/jsm/controls/OrbitControls.js');
    const { PLYLoader } = await import(cdn + 'examples/jsm/loaders/PLYLoader.js');
    return { THREE, OrbitControls, PLYLoader };
  }
}

const colors = (dark) => dark
  ? { clear: 0x1c1c1e, grid1: 0x48484a, grid2: 0x2c2c2e }
  : { clear: 0xffffff, grid1: 0xc7c7cc, grid2: 0xe5e5ea };

function makeLabel(THREE, text, scale) {
  const c = document.createElement('canvas'); c.width = 256; c.height = 96; const g = c.getContext('2d');
  g.shadowColor = 'rgba(0,0,0,0.18)'; g.shadowBlur = 8; g.shadowOffsetY = 2;
  g.fillStyle = 'rgba(255,255,255,0.96)'; g.beginPath(); if (g.roundRect) g.roundRect(8, 14, 240, 68, 34); else g.rect(8, 14, 240, 68); g.fill();
  g.shadowColor = 'transparent';
  g.fillStyle = '#1c1c1e'; g.font = '600 40px Onest, -apple-system, system-ui, sans-serif'; g.textAlign = 'center'; g.textBaseline = 'middle'; g.fillText(text, 128, 49);
  const tex = new THREE.CanvasTexture(c); tex.minFilter = THREE.LinearFilter;
  const sp = new THREE.Sprite(new THREE.SpriteMaterial({ map: tex, depthTest: false, transparent: true }));
  sp.scale.set(0.8 * scale, 0.3 * scale, 1); sp.renderOrder = 10; return sp;
}

export async function createViewer(el, opts = {}) {
  const { THREE, OrbitControls, PLYLoader } = await loadThree();
  let dark = !!opts.dark;
  const onError = opts.onError || (() => {});
  const renderer = new THREE.WebGLRenderer({ antialias: true, alpha: false, powerPreference: 'high-performance' });
  renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 2));
  renderer.setSize(el.clientWidth, el.clientHeight);
  renderer.setClearColor(colors(dark).clear);
  el.appendChild(renderer.domElement);
  const scene = new THREE.Scene();
  const camera = new THREE.PerspectiveCamera(50, el.clientWidth / el.clientHeight, 0.01, 100);
  const controls = new OrbitControls(camera, renderer.domElement);
  controls.enableDamping = true; controls.dampingFactor = 0.08; controls.screenSpacePanning = true;
  const group = new THREE.Group(); scene.add(group);
  const makeGrid = () => { const c = colors(dark); return new THREE.GridHelper(6, 30, c.grid1, c.grid2); };
  let grid = makeGrid(); scene.add(grid);
  scene.add(new THREE.AmbientLight(0xffffff, 1));
  const resize = () => { const w = el.clientWidth, h = el.clientHeight; if (!w || !h) return; renderer.setSize(w, h); camera.aspect = w / h; camera.updateProjectionMatrix(); };
  window.addEventListener('resize', resize);
  const tick = () => { controls.update(); renderer.render(scene, camera); requestAnimationFrame(tick); }; tick();

  let points = null, objPoints = null, objOnly = false, fitCam = null;
  const applyVisibility = () => { if (points) points.visible = !objOnly || !objPoints; if (objPoints) objPoints.visible = objOnly; };

  function show(r, base) {
    while (group.children.length) { const o = group.children.pop(); o.geometry?.dispose?.(); o.material?.dispose?.(); }
    points = objPoints = null;
    // gravity alignment: rotate world so the floor normal becomes +Y, box centre at the origin (floor at y=0)
    const n = new THREE.Vector3(...r.floor.normal).normalize();
    const q = new THREE.Quaternion().setFromUnitVectors(n, new THREE.Vector3(0, 1, 0));
    const c = new THREE.Vector3(...r.box.center).applyQuaternion(q);
    const [bw, bd, bh] = r.box.size_m;
    group.quaternion.copy(q);
    group.position.set(-c.x, bh / 2 - c.y, -c.z);
    // box wireframe
    const E = [[0,1],[1,3],[3,2],[2,0],[4,5],[5,7],[7,6],[6,4],[0,4],[1,5],[2,6],[3,7]];
    const pos = []; E.forEach(([a, b]) => { pos.push(...r.box.corners[a], ...r.box.corners[b]); });
    const bg = new THREE.BufferGeometry(); bg.setAttribute('position', new THREE.Float32BufferAttribute(pos, 3));
    group.add(new THREE.LineSegments(bg, new THREE.LineBasicMaterial({ color: 0x007aff, linewidth: 2 })));
    // labels at edge midpoints
    const C = r.box.corners.map(p => new THREE.Vector3(...p));
    const mid = (a, b) => C[a].clone().add(C[b]).multiplyScalar(0.5);
    const labScale = Math.max(bw, bd, bh) * 0.5;
    const lw = makeLabel(THREE, `W ${fmt0(r.dims_cm.w)} cm`, labScale); lw.position.copy(mid(0, 1)); group.add(lw);
    const ld = makeLabel(THREE, `D ${fmt0(r.dims_cm.d)} cm`, labScale); ld.position.copy(mid(1, 3)); group.add(ld);
    const lh = makeLabel(THREE, `H ${fmt0(r.dims_cm.h)} cm`, labScale); lh.position.copy(mid(0, 4)); group.add(lh);
    // camera fit
    const R = Math.max(bw, bd, bh);
    fitCam = () => { camera.position.set(R * 1.6, bh / 2 + R * 1.1, R * 2.0); controls.target.set(0, bh / 2, 0); camera.near = R / 100; camera.far = R * 60; camera.updateProjectionMatrix(); controls.update(); };
    fitCam(); grid.position.y = 0; resize();
    // point clouds
    const loader = new PLYLoader();
    const psize = Math.max(0.004, R * 0.006);
    const addPts = (geom, isObj) => {
      geom.computeBoundingSphere();
      const mat = new THREE.PointsMaterial({ size: psize, vertexColors: geom.hasAttribute('color'), sizeAttenuation: true });
      const pts = new THREE.Points(geom, mat); group.add(pts);
      if (isObj) objPoints = pts; else points = pts;
      applyVisibility();
    };
    loader.load(base + 'points.ply', (g) => addPts(g, false), undefined, (e) => { console.error('ply', e); onError(e); });
    loader.load(base + 'object.ply', (g) => addPts(g, true), undefined, () => {});
  }

  return {
    show,
    resize,
    setObjOnly(on) { objOnly = !!on; applyVisibility(); },
    fit() { fitCam && fitCam(); },
    setDark(on) {
      dark = !!on;
      renderer.setClearColor(colors(dark).clear);
      scene.remove(grid); grid.geometry.dispose(); grid.material.dispose();
      grid = makeGrid(); scene.add(grid);
    },
  };
}
