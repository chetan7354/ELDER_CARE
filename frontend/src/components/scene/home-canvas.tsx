"use client";

import { RefObject, useEffect, useRef, useState } from "react";
import type { HomeScene, HomeState } from "./home-scene";

/** Live 3D only where it will be smooth and welcome. Everyone else gets the same scene as a still picture. */
function canRunLive() {
  if (window.matchMedia("(prefers-reduced-motion: reduce)").matches) return false;
  const n = navigator as Navigator & { deviceMemory?: number; connection?: { saveData?: boolean } };
  if (n.connection?.saveData || (n.deviceMemory ?? 8) < 3 || (n.hardwareConcurrency ?? 8) < 4) return false;
  return !!document.createElement("canvas").getContext("webgl2");
}

/**
 * The home scene. `state` is read on every frame, so scrolling never re-renders React.
 * three.js is downloaded only after the page is idle; the still picture holds its place until then.
 */
export function HomeCanvas({ state, frameClass }: { state: RefObject<HomeState>; frameClass: string }) {
  const canvas = useRef<HTMLCanvasElement>(null), frame = useRef<HTMLDivElement>(null), night = useRef<HTMLImageElement>(null);
  const [live, setLive] = useState(false);

  useEffect(() => {
    const c = canvas.current!, f = frame.current!;
    let scene: HomeScene | null = null, raf = 0, last = 0, gone = false, visible = true, slow = 0, frames = 0, scale = 1.5;

    const size = () => {
      const a = c.getBoundingClientRect(), b = f.getBoundingClientRect();
      if (!a.width || !b.width) return;
      scene?.resize(a.width, a.height, Math.min(window.devicePixelRatio, scale), { x: b.left - a.left + b.width / 2, y: b.top - a.top + b.height / 2, size: b.width });
      scene?.draw(0.0001);
    };
    const tick = (t: number) => {
      raf = 0;
      if (gone || !visible || document.hidden) return;
      const dt = Math.min(0.05, (t - last) / 1000 || 0.016), real = t - last;
      last = t;
      if (scene) {
        scene.set(state.current); scene.draw(dt);
        // A device that can't keep up gets fewer pixels, not a jerky page.
        frames++; if (frames > 20 && real > 30 && real < 400) slow++;
        if (slow > 25 && scale > 0.75) { slow = 0; scale -= 0.375; size(); }
      } else if (night.current) night.current.style.opacity = state.current.time > 0.8 ? "1" : "0";
      raf = requestAnimationFrame(tick);
    };
    const wake = () => { if (!raf && visible && !document.hidden) { last = performance.now(); raf = requestAnimationFrame(tick); } };
    const io = new IntersectionObserver(([e]) => { visible = e.isIntersecting; wake(); });
    const ro = new ResizeObserver(size);
    io.observe(c); ro.observe(c); ro.observe(f);
    document.addEventListener("visibilitychange", wake);
    wake();

    let idle = 0;
    if (canRunLive()) {
      const load = () => void import("./home-scene").then(({ createHomeScene }) => {
        if (gone) return;
        scene = createHomeScene(c);
        scene.set(state.current); size(); scene.draw(0);
        setLive(true);
      }).catch(() => undefined); // no 3D: the picture stays
      idle = window.requestIdleCallback ? window.requestIdleCallback(load, { timeout: 2500 }) : window.setTimeout(load, 600);
    }

    // Look around: a mouse leans the view, a drag turns the courtyard.
    let held: number | null = null, speed = 0, when = 0;
    const move = (e: PointerEvent) => {
      if (held !== null) {
        const dx = (e.clientX - held) * 0.006, dt = Math.max(8, e.timeStamp - when) / 1000;
        speed = dx / dt; when = e.timeStamp; held = e.clientX; scene?.drag(dx);
      } else if (e.pointerType === "mouse") scene?.point((e.clientX / window.innerWidth) * 2 - 1, (e.clientY / window.innerHeight) * 2 - 1);
    };
    const down = (e: PointerEvent) => { if (e.button === 0) { held = e.clientX; when = e.timeStamp; speed = 0; f.setPointerCapture(e.pointerId); } };
    const up = () => { if (held !== null) { held = null; scene?.fling(speed); } };
    window.addEventListener("pointermove", move, { passive: true });
    f.addEventListener("pointerdown", down); f.addEventListener("pointerup", up); f.addEventListener("pointercancel", up);

    return () => {
      gone = true; cancelAnimationFrame(raf); io.disconnect(); ro.disconnect();
      if (window.cancelIdleCallback) window.cancelIdleCallback(idle); else clearTimeout(idle);
      document.removeEventListener("visibilitychange", wake);
      window.removeEventListener("pointermove", move);
      f.removeEventListener("pointerdown", down); f.removeEventListener("pointerup", up); f.removeEventListener("pointercancel", up);
      scene?.dispose();
    };
  }, [state]);

  const still = `pointer-events-none absolute inset-0 size-full select-none transition-opacity duration-500`;
  return (
    <>
      <canvas ref={canvas} aria-hidden="true" className={`absolute inset-0 size-full transition-opacity duration-700 lg:[mask-image:linear-gradient(to_right,transparent_36%,#000_53%)] ${live ? "opacity-100" : "opacity-0"}`} />
      <div ref={frame} role="img" aria-label="A small home with a parent on the verandah, and circles of family, care team and nearby helpers around it"
        className={`absolute cursor-grab touch-pan-y active:cursor-grabbing ${frameClass}`}>
        <div className={`transition-opacity duration-500 ${live ? "opacity-0" : ""}`}>
          {/* eslint-disable-next-line @next/next/no-img-element -- already sized and compressed */}
          <img src="/scene/morning.webp" alt="" width={900} height={900} draggable={false} fetchPriority="high" className={still} />
          {/* eslint-disable-next-line @next/next/no-img-element -- as above */}
          <img ref={night} src="/scene/night.webp" alt="" width={900} height={900} draggable={false} loading="lazy" style={{ opacity: 0 }} className={still} />
        </div>
      </div>
    </>
  );
}
