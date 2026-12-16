// Headless DOM smoke test of web/index.html against the live server (no WebGL: the viewer must fall back).
// usage: node uitest.mjs [http://127.0.0.1:8787]
// jsdom is resolved from the working directory (run from tmp/uitest, where it is installed), not from scripts/
import { createRequire } from "node:module";
const { JSDOM, VirtualConsole } = createRequire(process.cwd() + "/")("jsdom");
import vm from "node:vm";
import fs from "node:fs";

const BASE = process.argv[2] || "http://127.0.0.1:8787";
const html = await (await fetch(BASE + "/")).text();
const m = html.match(/<script type="module">([\s\S]*?)<\/script>/);
if (!m) throw new Error("module script not found");
const script = m[1];

const vc = new VirtualConsole();
const logs = [];
vc.on("error", (e) => logs.push("console.error: " + String(e && e.message || e)));
vc.on("warn", (e) => logs.push("console.warn: " + String(e)));
vc.on("log", (e) => logs.push("console.log: " + String(e)));
vc.on("jsdomError", (e) => logs.push("jsdomError: " + (e && e.message)));

const dom = new JSDOM(html.replace(/<script type="module">[\s\S]*?<\/script>/, "").replace(/<script type="importmap">[\s\S]*?<\/script>/, ""),
  { url: BASE + "/", runScripts: "outside-only", pretendToBeVisual: true, virtualConsole: vc, resources: "usable" });
const w = dom.window;
// polyfills: real fetch with relative URL resolution, rAF, canvas stubs
w.fetch = (u, o) => fetch(new URL(u, BASE).toString(), o);
w.requestAnimationFrame = (cb) => setTimeout(() => cb(Date.now()), 16);
w.HTMLCanvasElement.prototype.getContext = () => null;
w.scrollTo = () => {};
w.Element.prototype.scrollIntoView = function () {};
w.URLSearchParams = URLSearchParams;
// run the page module as a classic script in the window context (dynamic import() will throw -> viewer fallback path)
const ctx = dom.getInternalVMContext();
try {
  vm.runInContext(script, ctx, { filename: "index.module.js" });
} catch (e) {
  console.log("SCRIPT THREW:", e.stack);
  process.exit(1);
}
const $ = (s) => w.document.querySelector(s);
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const waitFor = async (fn, what, ms = 120000) => { const t0 = Date.now(); while (Date.now() - t0 < ms) { try { const v = fn(); if (v) return v; } catch {} await sleep(250); } throw new Error("timeout waiting for " + what); };
const results = [];
const check = (name, ok, extra = "") => { results.push([name, ok]); console.log((ok ? "PASS " : "FAIL ") + name + (extra ? "  " + extra : "")); };

// 1. health + samples + gallery render
await waitFor(() => /^(Ready|Starting…|Problem|Offline)$/.test($("#health").textContent), "health text");
check("health badge", /^Ready$/.test($("#health").textContent) && /GPU ready/.test($("#health").title), $("#health").textContent + " | " + $("#health").title);
const sampleButtons = await waitFor(() => { const b = w.document.querySelectorAll("#samplelist button"); return b.length ? b : null; }, "sample buttons");
check("samples listed", sampleButtons.length === 3, `${sampleButtons.length} buttons; first card: ${$("#samplelist .sample .t")?.textContent}`);
await waitFor(() => w.document.querySelectorAll("#gallerylist .gitem").length > 0, "gallery items");
check("gallery rendered", w.document.querySelectorAll("#gallerylist .gitem").length > 0, `${w.document.querySelectorAll("#gallerylist .gitem").length} items`);

// 2. run demo sample chair-3 and wait for the result card
const btn = Array.from(sampleButtons).find((b) => b.dataset.id === "chair-3");
btn.click();
await waitFor(() => !$("#progress").classList.contains("hidden"), "progress card");
check("progress card shown", /queu|wait|extract|reconstruct|starting|…/i.test($("#stagetext").textContent), $("#stagetext").textContent);
await waitFor(() => !$("#result").classList.contains("hidden") && /×/.test($("#dims").textContent), "result card", 180000);
const dims = $("#dims").textContent;
check("dims rendered", /\d+ × \d+ × \d+/.test(dims), dims);
check("actual size hidden without developer mode", !/Actual/.test($("#dimrow").textContent + $("#samplelist").textContent), $("#dimrow").textContent.replace(/\s+/g, " ").slice(0, 160));
$("#devtoggle").checked = true;
$("#devtoggle").dispatchEvent(new w.Event("change"));
check("GT row rendered", /Actual 49 cm/.test($("#dimrow").textContent), $("#dimrow").textContent.replace(/\s+/g, " ").slice(0, 160));
await waitFor(() => /Actual 49 × 47 × 71 cm/.test($("#samplelist").textContent), "example sizes", 10000).catch(() => {});   // loadSamples() re-renders
check("developer mode shows example sizes", /Actual 49 × 47 × 71 cm/.test($("#samplelist").textContent), "");
check("meta line", /frames · [\d,.\s]+ points/.test($("#rmeta").textContent), $("#rmeta").textContent);
check("download links", w.document.querySelectorAll("#links a").length >= 4, Array.from(w.document.querySelectorAll("#links a")).map((a) => a.getAttribute("href")).join(" "));
check("frames strip src", /files\/frames\.jpg/.test($("#strip").getAttribute("src")), $("#strip").getAttribute("src"));
await sleep(1500);
const viewerText = $("#viewer").textContent;
check("viewer fallback message (no WebGL here)", /3D viewer unavailable/.test(viewerText), viewerText.trim().slice(0, 100));
// files reachable
for (const a of w.document.querySelectorAll("#links a")) {
  const r = await fetch(new URL(a.getAttribute("href"), BASE));
  check("link " + a.textContent, r.ok, `${r.status} ${r.headers.get("content-length")}B`);
}

// 3. upload path via XHR + FormData with a real video file (jsdom XHR does real HTTP)
const vidBytes = fs.readFileSync(new URL("../samples/chair-3/video.mp4", import.meta.url));
const file = new w.File([vidBytes], "phone.mp4", { type: "video/mp4" });
$("#known").value = "71";
$("#label").value = "jsdom-upload";
const input = $("#pickfile");
Object.defineProperty(input, "files", { value: [file], configurable: true });
input.dispatchEvent(new w.Event("change"));
// pickfile + single video -> auto upload
await waitFor(() => /uploading|queue|wait|preparing|building|extract|reconstruct/i.test($("#stagetext").textContent) || !$("#result").classList.contains("hidden") && /scaled to the given height/.test($("#rmeta").textContent), "upload started", 60000);
await waitFor(() => /scaled to the given height/.test($("#rmeta").textContent), "upload result", 180000);
check("upload result uses known height", /× 71 cm/.test($("#dims").textContent), $("#dims").textContent + " | " + $("#rmeta").textContent);
check("label shown", /jsdom-upload/.test($("#rmeta").textContent));

// 4. QR modal
$("#qrlink").click();
check("qr modal", !$("#qrmodal").classList.contains("hidden") && /qr\.png/.test($("#qrimg").getAttribute("src")));

console.log("\nconsole output from the page:"); console.log(logs.filter((l) => !/Could not parse CSS|not implemented: HTMLCanvasElement|Not implemented: navigation|canvas/.test(l)).slice(0, 20).join("\n") || "(none)");
const failed = results.filter(([, ok]) => !ok);
console.log(`\n${results.length - failed.length}/${results.length} checks passed`);
process.exit(failed.length ? 1 : 0);
