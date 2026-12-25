/** Today's check-ins as a ring: one arc for each call, filled once the call is done. The same numbers are written beside it. */
export function DayRing({ done, left, className = "size-32" }: { done: number; left: number; className?: string }) {
  const n = done + left, r = 52, gap = n > 1 ? 0.045 : 0;
  return (
    <svg aria-hidden="true" viewBox="0 0 128 128" className={`flex-none ${className}`}>
      <g fill="none" strokeWidth="11" strokeLinecap="round" transform="rotate(-90 64 64)">
        {n === 0 && <circle cx="64" cy="64" r={r} className="stroke-sunk" />}
        {Array.from({ length: n }, (_, i) => {
          const len = 1 / n - gap * 2;
          return (
            <g key={i} transform={`rotate(${(i / n + gap) * 360} 64 64)`}>
              <circle cx="64" cy="64" r={r} pathLength={1} strokeDasharray={`${len} 2`} className="stroke-sunk" />
              {i < done && (
                <circle cx="64" cy="64" r={r} pathLength={1} strokeDasharray={`${len} 2`} className="stroke-peacock"
                  style={{ animation: `fade 500ms ${i * 140}ms ease-out both` }} />
              )}
            </g>
          );
        })}
      </g>
      <text x="64" y="66" textAnchor="middle" dominantBaseline="middle" className="title fill-ink text-[34px]">{n === 0 ? "–" : `${done}/${n}`}</text>
    </svg>
  );
}
