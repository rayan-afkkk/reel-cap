import Link from "next/link";
import { BarList, Empty, UsersChart } from "@/components/charts";
import { ago, dur, fmt, minutes, pct } from "@/lib/format";
import { posthogConfigured } from "@/lib/posthog";
import { loadDashboard } from "@/lib/queries";
import { sampleDashboard } from "@/lib/sample";
import type { BuildFilter, LagRow, Panel, Range } from "@/lib/types";

export const dynamic = "force-dynamic";

type Search = Promise<{ range?: string; build?: string }>;

export default async function Page({ searchParams }: { searchParams: Search }) {
  const sp = await searchParams;
  const range: Range = sp.range === "7" ? 7 : sp.range === "90" ? 90 : 30;
  const build: BuildFilter = sp.build === "store" ? "store" : "all";
  const live = posthogConfigured();
  const d = live ? await loadDashboard(range, build) : sampleDashboard(range);
  const link = (p: { range?: Range; build?: BuildFilter }) => `/?range=${p.range ?? range}&build=${p.build ?? build}`;

  return (
    <main className="page">
      <header className="top">
        <div className="brand">
          {/* eslint-disable-next-line @next/next/no-img-element */}
          <img src="/logo.svg" alt="" width={36} height={36} />
          <h1>Edio analytics</h1>
          {d.sample && <span className="sample">Sample data</span>}
        </div>
        <div className="filters">
          <nav className="seg" aria-label="Time range">
            {([7, 30, 90] as Range[]).map((r) => (
              <Link key={r} href={link({ range: r })} className={r === range ? "on" : ""} aria-current={r === range ? "true" : undefined}>Last {r} days</Link>
            ))}
          </nav>
          <nav className="seg" aria-label="Builds">
            <Link href={link({ build: "all" })} className={build === "all" ? "on" : ""}>All builds</Link>
            <Link href={link({ build: "store" })} className={build === "store" ? "on" : ""}>Play Store only</Link>
          </nav>
          {live && (
            <form method="post" action="/api/logout"><button className="ghost" type="submit">Log out</button></form>
          )}
        </div>
      </header>

      {d.sample && (
        <div className="notice">
          These numbers are made up so you can see the layout. Add your PostHog keys in Vercel (see the README) and real numbers show up here.
        </div>
      )}

      <Card panel={d.kpis} className="span-4 plain">
        {(k) => (
          <div className="stats">
            <Stat label="Active today" value={fmt(k.today)} hero />
            <Stat label="Active, 7 days" value={fmt(k.week)} />
            <Stat label="Active, 30 days" value={fmt(k.month)} />
            <Stat label={`New installs, ${range} days`} value={fmt(k.installs)} />
            <Stat label="Time per person a day" value={minutes(k.minutesPerUserDay)} />
            <Stat label="Reels exported" value={fmt(k.exports)} />
            <Stat label="Plans bought" value={fmt(k.purchases)} />
            <Stat label="Crashes" value={fmt(k.crashes)} sub={k.sessions ? `${(100 - Math.min(100, (k.crashes / k.sessions) * 100)).toFixed(k.crashes ? 2 : 0)}% of visits crash-free` : undefined} />
          </div>
        )}
      </Card>

      <div className="grid">
        <Card title="People using Edio" sub="Unique installs active each day" panel={d.daily} className="span-3">
          {(days) => (days.some((x) => x.users) ? <UsersChart days={days} /> : <Empty />)}
        </Card>
        <Card title="Coming back" sub="Share who opened Edio again after their first day" panel={d.retention}>
          {(r) => (
            <div className="retention">
              {([["After 1 day", r.d1], ["After 7 days", r.d7], ["After 30 days", r.d30]] as const).map(([l, v]) => (
                <div key={l}><span className="ret-value">{v === null ? "–" : pct(v)}</span><span className="ret-label">{l}</span></div>
              ))}
            </div>
          )}
        </Card>

        <Card title="From install to Pro" sub={`People who reached each step, last ${range} days`} panel={d.funnel} className="span-2">
          {(f) => (
            <BarList items={f.map((it, i) => ({ ...it, note: i > 0 && f[0]?.value ? `· ${pct(it.value / f[0].value)}` : undefined }))} max={f[0]?.value || 1} />
          )}
        </Card>
        <Card title="What people use" sub="Times used · hover for how many people" panel={d.features} className="span-2">
          {(f) => <BarList items={f} />}
        </Card>

        <Card title="Where time goes" sub="Minutes per person on each screen" panel={d.screens} className="span-2">
          {(s) => <BarList items={s.map((it) => ({ ...it, display: minutes(it.value) }))} />}
        </Card>
        <Card title="How long the heavy jobs take" sub="Average and slowest 10% (p90)" panel={d.tasks} className="span-2">
          {(t) =>
            t.length ? (
              <table className="tbl">
                <thead><tr><th>Job</th><th className="r">Runs</th><th className="r">Average</th><th className="r">p90</th></tr></thead>
                <tbody>{t.map((r) => <tr key={r.task}><td>{r.task}</td><td className="r">{fmt(r.runs)}</td><td className="r">{dur(r.avgMs)}</td><td className="r">{dur(r.p90Ms)}</td></tr>)}</tbody>
              </table>
            ) : <Empty />
          }
        </Card>

        <Card title="Lag by screen" sub="Share of frames that stuttered" panel={d.lagScreens} className="span-2">
          {(rows) => <LagTable rows={rows} first="Screen" />}
        </Card>
        <Card title="Lag by phone" sub="Phones with the most stutter" panel={d.lagDevices} className="span-2">
          {(rows) => <LagTable rows={rows} first="Phone" />}
        </Card>

        <Card title="Crashes and errors" sub="Crashes closed the app. Errors were caught: the person saw a message and carried on." panel={d.crashes} className="span-4">
          {(c) =>
            c.length ? (
              <table className="tbl">
                <thead><tr><th>Kind</th><th>Error</th><th>Where</th><th>Screen</th><th className="r">Times</th><th className="r">People</th><th>Last seen</th><th>Version</th></tr></thead>
                <tbody>
                  {c.map((r, i) => (
                    <tr key={i}>
                      <td><span className={`status ${r.crashed ? "critical" : "warning"}`}><i aria-hidden>!</i>{r.crashed ? "Crash" : "Caught"}</span></td>
                      <td><b>{r.error}</b>{r.message && <div className="small">{r.message}</div>}</td>
                      <td><code>{r.at || "–"}</code>{r.during && <div className="small">while {r.during}</div>}</td>
                      <td>{r.screen}</td>
                      <td className="r">{r.count}</td>
                      <td className="r">{r.users}</td>
                      <td>{ago(r.last)}</td>
                      <td>{r.version}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            ) : <Empty text="No crashes or errors in this period." />
          }
        </Card>
      </div>

      <h2 className="section">Plans and Spark</h2>
      <p className="section-sub">The free plan, what people buy, and the AI chat</p>
      <div className="grid">
        <Card title="Free plan" sub="New videos on the free plan (3 a week)" panel={d.free} className="span-2">
          {(f) => (
            <div className="stats two">
              <Stat label="People on free videos" value={fmt(f.people)} />
              <Stat label="Free videos made" value={fmt(f.videos)} />
              <Stat label="Hit the weekly limit" value={fmt(f.hitLimit)} sub={f.people ? `${pct(f.hitLimit / f.people)} of free users` : undefined} />
              <Stat label="Bought after the limit" value={fmt(f.boughtAfterLimit)} sub={f.hitLimit ? `${pct(f.boughtAfterLimit / f.hitLimit)} of them` : undefined} />
            </div>
          )}
        </Card>
        <Card title="Plans bought" sub="Each purchase, by plan" panel={d.plans} className="span-2">
          {(p) => (p.length ? <BarList items={p} /> : <Empty text="No purchases in this period." />)}
        </Card>
        <Card title="Edio Spark" sub="Requests in the chat on the AI plan" panel={d.spark} className="span-4">
          {(s) => (
            <div className="stats">
              <Stat label="People using Spark" value={fmt(s.people)} />
              <Stat label="Requests" value={fmt(s.requests)} sub={s.people ? `${(s.requests / s.people).toFixed(1)} per person` : undefined} />
              <Stat label="Made an edit" value={fmt(s.edits)} sub={s.edits + s.talk ? `${pct(s.edits / (s.edits + s.talk))} of answers` : undefined} />
              <Stat label="Just talked" value={fmt(s.talk)} />
              <Stat label="Failed" value={fmt(s.failed)} sub={s.requests ? `${pct(s.failed / s.requests)} of requests` : undefined} />
              <Stat label="Average answer time" value={s.avgMs ? dur(s.avgMs) : "–"} />
              <Stat label="Pro + AI bought" value={fmt(s.trials)} />
            </div>
          )}
        </Card>
      </div>

      <h2 className="section">Who&apos;s using Edio</h2>
      <p className="section-sub">From onboarding answers and phone details</p>
      <div className="grid">
        {(
          [
            ["makes", "What they make"],
            ["speaks", "Language they speak"],
            ["script", "Caption writing (Urdu/Hindi)"],
            ["platforms", "Where they post"],
            ["goals", "What they want"],
            ["edit_time", "Editing time before Edio"],
          ] as const
        ).map(([k, title]) => (
          <Card key={k} title={title} panel={d.answers}>
            {(a) => <BarList items={a[k] ?? []} />}
          </Card>
        ))}
        <Card title="App versions" sub="People on each version" panel={d.versions}>
          {(v) => <BarList items={v} />}
        </Card>
        <Card title="Countries" panel={d.countries}>
          {(v) => <BarList items={v} />}
        </Card>
      </div>
      <footer className="foot">Numbers refresh every 10 minutes. Data from PostHog; installs are anonymous.</footer>
    </main>
  );
}

function Card<T>({ title, sub, panel, className = "", children }: { title?: string; sub?: string; panel: Panel<T>; className?: string; children: (d: T) => React.ReactNode }) {
  return (
    <section className={`card ${className}`}>
      {title && (
        <div className="card-head">
          <h3>{title}</h3>
          {sub && <p>{sub}</p>}
        </div>
      )}
      {panel.ok ? children(panel.data) : <p className="error">Couldn&apos;t load: {panel.error}</p>}
    </section>
  );
}

function Stat({ label, value, sub, hero }: { label: string; value: string; sub?: string; hero?: boolean }) {
  return (
    <div className={`stat${hero ? " hero" : ""}`}>
      <span className="stat-label">{label}</span>
      <span className="stat-value">{value}</span>
      {sub && <span className="stat-sub">{sub}</span>}
    </div>
  );
}

function LagTable({ rows, first }: { rows: LagRow[]; first: string }) {
  if (!rows.length) return <Empty />;
  return (
    <table className="tbl">
      <thead><tr><th>{first}</th><th className="r">Stutter</th><th className="r">Slowest frame</th><th className="r">Frames</th></tr></thead>
      <tbody>
        {rows.map((r) => {
          const share = r.frames ? r.janky / r.frames : 0;
          const level = share >= 0.08 ? ["critical", "Bad"] : share >= 0.03 ? ["warning", "Meh"] : ["good", "Smooth"];
          return (
            <tr key={r.name}>
              <td>{r.name}</td>
              <td className="r"><span className={`status ${level[0]}`}><i aria-hidden>{level[0] === "good" ? "✓" : "!"}</i>{pct(share)} · {level[1]}</span></td>
              <td className="r">{Math.round(r.slowestMs)} ms</td>
              <td className="r">{fmt(r.frames)}</td>
            </tr>
          );
        })}
      </tbody>
    </table>
  );
}
