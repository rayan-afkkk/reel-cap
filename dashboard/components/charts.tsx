"use client";

import { useRef, useState } from "react";
import type { Day, Item } from "@/lib/types";
import { fmt, shortDay } from "@/lib/format";

/* ---------------------------------------------------------------- Line chart: active users + new users */

export function UsersChart({ days }: { days: Day[] }) {
  const [hover, setHover] = useState<number | null>(null);
  const ref = useRef<SVGSVGElement>(null);
  const W = 720, H = 240, L = 40, R = 92, T = 14, B = 28;
  const pw = W - L - R, ph = H - T - B;
  const max = niceMax(Math.max(1, ...days.map((d) => d.users)));
  const x = (i: number) => L + (days.length <= 1 ? pw / 2 : (i * pw) / (days.length - 1));
  const y = (v: number) => T + ph - (v / max) * ph;
  const path = (k: "users" | "newUsers") => days.map((d, i) => `${i ? "L" : "M"}${x(i).toFixed(1)},${y(d[k]).toFixed(1)}`).join("");
  const ticks = [0, max / 2, max];
  const xTicks = pickTicks(days.length, 5);
  const last = days[days.length - 1];

  const onMove = (e: React.PointerEvent) => {
    const r = ref.current!.getBoundingClientRect();
    const px = ((e.clientX - r.left) / r.width) * W;
    const i = Math.round(((px - L) / pw) * (days.length - 1));
    setHover(Math.max(0, Math.min(days.length - 1, i)));
  };
  const h = hover !== null ? days[hover] : null;

  return (
    <div className="chart-wrap">
      <div className="legend">
        <span><i className="key line s1" />Active users</span>
        <span><i className="key line s2" />New users</span>
      </div>
      <div className="plot">
        <svg ref={ref} viewBox={`0 0 ${W} ${H}`} role="img" aria-label="Active and new users per day"
          onPointerMove={onMove} onPointerLeave={() => setHover(null)}>
          {ticks.map((t) => (
            <g key={t}>
              <line x1={L} x2={L + pw} y1={y(t)} y2={y(t)} className={t === 0 ? "axis" : "grid"} />
              <text x={L - 8} y={y(t) + 4} textAnchor="end" className="tick">{fmt(t)}</text>
            </g>
          ))}
          {xTicks.map((i) => (
            <text key={i} x={x(i)} y={H - 8} textAnchor="middle" className="tick">{shortDay(days[i].day)}</text>
          ))}
          <path d={path("newUsers")} className="series s2" />
          <path d={path("users")} className="series s1" />
          {last && (
            <>
              <text x={x(days.length - 1) + 8} y={y(last.users) + 4} className="end-label">Active {fmt(last.users)}</text>
              <text x={x(days.length - 1) + 8} y={Math.max(y(last.newUsers) + 4, y(last.users) + 20)} className="end-label">New {fmt(last.newUsers)}</text>
            </>
          )}
          {h && hover !== null && (
            <g pointerEvents="none">
              <line x1={x(hover)} x2={x(hover)} y1={T} y2={T + ph} className="crosshair" />
              <circle cx={x(hover)} cy={y(h.users)} r={4.5} className="dot s1" />
              <circle cx={x(hover)} cy={y(h.newUsers)} r={4.5} className="dot s2" />
            </g>
          )}
          <rect x={L} y={T} width={pw} height={ph} fill="transparent" />
        </svg>
        {h && hover !== null && (
          <div className="tooltip" style={{ left: `${(x(hover) / W) * 100}%` }}>
            <div className="tt-title">{shortDay(h.day)}</div>
            <div className="tt-row"><i className="key line s1" /><b>{fmt(h.users)}</b><span>active</span></div>
            <div className="tt-row"><i className="key line s2" /><b>{fmt(h.newUsers)}</b><span>new</span></div>
          </div>
        )}
      </div>
      <details className="table-view">
        <summary>Show as table</summary>
        <table>
          <thead><tr><th>Day</th><th>Active users</th><th>New users</th></tr></thead>
          <tbody>{[...days].reverse().map((d) => <tr key={d.day}><td>{shortDay(d.day)}</td><td>{d.users}</td><td>{d.newUsers}</td></tr>)}</tbody>
        </table>
      </details>
    </div>
  );
}

function niceMax(v: number) {
  const p = Math.pow(10, Math.floor(Math.log10(v)));
  for (const m of [1, 2, 2.5, 5, 10]) if (m * p >= v) return m * p;
  return 10 * p;
}
function pickTicks(n: number, want: number) {
  if (n <= want) return Array.from({ length: n }, (_, i) => i);
  const step = (n - 1) / (want - 1);
  return Array.from({ length: want }, (_, i) => Math.round(i * step));
}

/* ---------------------------------------------------------------- Horizontal bar list */

export function BarList({ items, max }: { items: Item[]; max?: number }) {
  const [hover, setHover] = useState<number | null>(null);
  if (!items.length) return <Empty />;
  const top = max ?? Math.max(...items.map((i) => i.value), 1);
  return (
    <ul className="bars">
      {items.map((it, i) => {
        return (
          <li key={it.label + i} tabIndex={0} onPointerEnter={() => setHover(i)} onPointerLeave={() => setHover(null)} onFocus={() => setHover(i)} onBlur={() => setHover(null)} className={hover === i ? "on" : ""}>
            <div className="bar-head">
              <span className="bar-label">{it.label}</span>
              <span className="bar-value">{it.display ?? fmt(it.value)}{it.note && <em> {it.note}</em>}</span>
            </div>
            <div className="bar-track"><div className="bar-fill" style={{ width: `${Math.max(1.5, (it.value / top) * 100)}%` }} /></div>
            {hover === i && it.sub && <div className="bar-tip">{it.sub}</div>}
          </li>
        );
      })}
    </ul>
  );
}

export function Empty({ text = "No data yet for this period." }: { text?: string }) {
  return <p className="empty">{text}</p>;
}
