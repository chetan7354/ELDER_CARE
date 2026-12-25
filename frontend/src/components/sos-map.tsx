"use client";

import "leaflet/dist/leaflet.css";
import type { Map as LeafletMap, Marker } from "leaflet";
import { useEffect, useRef } from "react";

type P = { lat: number; lng: number };

/**
 * The person (red) and the helper on the way (green). Positions are only what the two phones reported.
 * If map pictures can't load, the pins, the distance and the time below still work.
 */
export function SosMap({ person, helper }: { person: P; helper: P | null }) {
  const box = useRef<HTMLDivElement>(null);
  const state = useRef<{ map: LeafletMap; person: Marker; helper: Marker | null; pin: (name: string, c: string) => import("leaflet").DivIcon; L: typeof import("leaflet") } | null>(null);
  const latest = useRef({ person, helper });

  const draw = () => {
    const s = state.current;
    if (!s) return;
    const { person: a, helper: b } = latest.current;
    s.person.setLatLng(a);
    if (b) {
      if (s.helper) s.helper.setLatLng(b);
      else s.helper = s.L.marker(b, { icon: s.pin("helper", "#0b5f58"), keyboard: false }).addTo(s.map);
      s.map.fitBounds(s.L.latLngBounds([a, b]), { padding: [40, 40], maxZoom: 16 });
    } else {
      s.helper?.remove();
      s.helper = null;
      s.map.setView(a, 15);
    }
  };

  useEffect(() => {
    let gone = false;
    void import("leaflet").then((m) => {
      if (gone || !box.current || state.current) return;
      const L = m.default ?? m;
      const pin = (name: string, c: string) => L.divIcon({
        className: "", iconSize: [24, 24], iconAnchor: [12, 12],
        html: `<span data-testid="pin-${name}" style="display:block;width:24px;height:24px;border-radius:50%;background:${c};border:4px solid #fff;box-shadow:0 1px 5px rgba(0,0,0,.5)"></span>`,
      });
      const map = L.map(box.current, { zoomControl: false, scrollWheelZoom: false }).setView(latest.current.person, 15);
      L.tileLayer("https://tile.openstreetmap.org/{z}/{x}/{y}.png", { maxZoom: 19, attribution: "&copy; OpenStreetMap contributors" }).addTo(map);
      state.current = { map, L, pin, helper: null, person: L.marker(latest.current.person, { icon: pin("person", "#c4161c"), keyboard: false }).addTo(map) };
      draw();
    });
    return () => { gone = true; state.current?.map.remove(); state.current = null; };
  }, []);

  useEffect(() => {
    latest.current = { person, helper };
    draw();
  }, [person, helper]);

  return <div ref={box} data-testid="sos-map" role="img" aria-label="Map of the person and the helper" className="isolate h-72 w-full overflow-hidden rounded-[1.75rem] border border-line-strong bg-sunk" />;
}
