import "server-only";
import { hogql } from "./posthog";
import { SPEND_EVENT } from "./spend";
import type { BuildFilter, CrashRow, DashboardData, Day, FreeStats, Item, Kpis, LagRow, Panel, Range, Retention, SparkStats, TaskRow } from "./types";

/** Events the app sends for bookkeeping; everything else counts as "a feature was used". */
const SYSTEM = [
  "app_open", "app_close", "screen_view", "screen_time", "frames", "task_time", "app_crash", "app_error",
  "onboarding_step", "onboarding_done", "paywall_view", "purchase_start", "purchase_done",
  "purchase_cancel", "purchase_failed", "purchase_pending", "restore_tapped",
  "free_video", "free_limit", "chat_failed",
];

/** How the app names each plan in purchase events. */
const PLANS: Record<string, string> = { yearly: "Pro yearly", monthly: "Pro monthly", ai: "Pro + AI" };

const NAMES: Record<string, string> = {
  tool_open: "Opened tool",
  export_done: "Exported reel",
  export_failed: "Export failed",
  smart_edit: "Smart edit",
  project_created: "New project",
  captions_made: "Captions made",
  captions_off_face: "Captions moved off face",
  follow: "Camera follow",
  simple_editor: "Simple editor",
  music_blocked: "Music blocked",
  music_remove_tapped: "Remove music tapped",
  music_removed: "Music removed",
  music_remove_failed: "Music removal failed",
  brief_remove: "Edit brief: removed",
  brief_add_back: "Edit brief: added back",
  clip_split: "Split a clip",
  clip_speed: "Clip speed",
  clip_delete: "Deleted a clip",
  chat_send: "Spark request",
  chat_edit: "Spark answered",
  edit_style: "Edit style",
  look: "Look",
};
const pretty = (e: string) => NAMES[e] ?? e.replace(/_/g, " ").replace(/^./, (c) => c.toUpperCase());

const num = (v: unknown) => (typeof v === "number" ? v : Number(v ?? 0)) || 0;
const str = (v: unknown) => (v === null || v === undefined ? "" : String(v));

async function panel<T>(fn: () => Promise<T>): Promise<Panel<T>> {
  try {
    return { ok: true, data: await fn() };
  } catch (e) {
    return { ok: false, error: e instanceof Error ? e.message : String(e) };
  }
}

export async function loadDashboard(range: Range, build: BuildFilter): Promise<DashboardData> {
  // The server's own notes on what the AI costs aren't a person using the app.
  const b = `and event != '${SPEND_EVENT}'${build === "store" ? " and properties.build = 'release'" : ""}`;
  const since = `timestamp >= now() - interval ${range} day`;
  const firstOpen = "toString(properties.first_open) in ('true', '1')";

  const [kpis, daily, retention, funnel, features, screens, lagScreens, lagDevices, tasks, crashes, answers, versions, countries, plans, free, spark] =
    await Promise.all([
      panel<Kpis>(async () => {
        const [r] = await hogql(`
          select
            uniqIf(distinct_id, timestamp >= toStartOfDay(now())),
            uniqIf(distinct_id, timestamp >= now() - interval 7 day),
            uniqIf(distinct_id, timestamp >= now() - interval 30 day),
            uniqIf(distinct_id, event = 'app_open' and ${firstOpen} and ${since}),
            countIf(event = 'app_open' and ${since}),
            sumIf(toFloat(properties.ms), event = 'screen_time' and ${since}) / 60000
              / greatest(uniqIf(tuple(distinct_id, toDate(timestamp)), event = 'screen_time' and ${since}), 1),
            countIf(event = 'export_done' and ${since}),
            countIf(event = 'purchase_done' and ${since}),
            countIf(event = 'app_crash' and ${since})
          from events
          where timestamp >= now() - interval ${Math.max(range, 30)} day ${b}`);
        const v = (r ?? []).map(num);
        return { today: v[0], week: v[1], month: v[2], installs: v[3], sessions: v[4], minutesPerUserDay: v[5], exports: v[6], purchases: v[7], crashes: v[8] };
      }),
      panel<Day[]>(async () => {
        const rows = await hogql(`
          select toString(toDate(timestamp)) as d, uniq(distinct_id), uniqIf(distinct_id, event = 'app_open' and ${firstOpen})
          from events where ${since} ${b}
          group by d order by d`);
        const map = new Map(rows.map((r) => [str(r[0]), r]));
        const out: Day[] = [];
        for (let i = range - 1; i >= 0; i--) {
          const d = new Date(Date.now() - i * 86400000).toISOString().slice(0, 10);
          const r = map.get(d);
          out.push({ day: d, users: num(r?.[1]), newUsers: num(r?.[2]) });
        }
        return out;
      }),
      panel<Retention>(async () => {
        const [r] = await hogql(`
          select
            countIf(span >= 1 and first <= today() - 1) / nullIf(countIf(first <= today() - 1), 0),
            countIf(span >= 7 and first <= today() - 7) / nullIf(countIf(first <= today() - 7), 0),
            countIf(span >= 30 and first <= today() - 30) / nullIf(countIf(first <= today() - 30), 0)
          from (
            select distinct_id, min(toDate(timestamp)) as first, dateDiff('day', min(toDate(timestamp)), max(toDate(timestamp))) as span
            from events where event = 'app_open' and timestamp >= now() - interval 120 day ${b}
            group by distinct_id
          )`);
        const f = (v: unknown) => (v === null || v === undefined ? null : num(v));
        return { d1: f(r?.[0]), d7: f(r?.[1]), d30: f(r?.[2]) };
      }),
      panel<Item[]>(async () => {
        const [r] = await hogql(`
          select
            uniqIf(distinct_id, event = 'app_open' and ${firstOpen}),
            uniqIf(distinct_id, event = 'onboarding_done'),
            uniqIf(distinct_id, event = 'paywall_view'),
            uniqIf(distinct_id, event = 'purchase_start'),
            uniqIf(distinct_id, event = 'purchase_done')
          from events where ${since} ${b}`);
        const labels = ["Installed", "Finished onboarding", "Saw paywall", "Tapped buy", "Bought a plan"];
        return labels.map((label, i) => ({ label, value: num(r?.[i]) }));
      }),
      panel<Item[]>(async () => {
        const rows = await hogql(`
          select event, coalesce(toString(properties.detail), '') as detail, count() as c, uniq(distinct_id)
          from events
          where ${since} ${b} and not startsWith(event, '$') and event not in (${SYSTEM.map((e) => `'${e}'`).join(", ")})
          group by event, detail order by c desc limit 20`);
        return rows.map((r) => ({ label: pretty(str(r[0])) + (str(r[1]) ? ` · ${str(r[1])}` : ""), value: num(r[2]), sub: `${num(r[3])} people` }));
      }),
      panel<Item[]>(async () => {
        const rows = await hogql(`
          select toString(properties.screen) as s, sum(toFloat(properties.ms)) / 60000 as minutes, uniq(distinct_id)
          from events where event = 'screen_time' and ${since} ${b}
          group by s order by minutes desc limit 14`);
        return rows.map((r) => ({ label: str(r[0]) || "Unknown", value: num(r[1]) / Math.max(num(r[2]), 1), sub: `${num(r[2])} people` }));
      }),
      panel<LagRow[]>(async () => lagBy("toString(properties.screen)", 200)),
      panel<LagRow[]>(async () => lagBy("concat(toString(properties.$device_manufacturer), ' ', toString(properties.$device_model))", 600)),
      panel<TaskRow[]>(async () => {
        const rows = await hogql(`
          select toString(properties.task) as t, count() as n, avg(toFloat(properties.ms)), quantile(0.9)(toFloat(properties.ms))
          from events where event = 'task_time' and ${since} ${b}
          group by t order by n desc limit 12`);
        return rows.map((r) => ({ task: str(r[0]), runs: num(r[1]), avgMs: num(r[2]), p90Ms: num(r[3]) }));
      }),
      panel<CrashRow[]>(async () => {
        const rows = await hogql(`
          select event = 'app_crash' as crashed, toString(properties.error) as e, toString(properties.at) as at, toString(properties.screen) as s,
                 any(toString(properties.message)), count() as c, uniq(distinct_id), toString(max(timestamp)), max(toString(properties.app_version)),
                 any(toString(properties.where))
          from events where event in ('app_crash', 'app_error') and ${since} ${b}
          group by crashed, e, at, s order by crashed desc, c desc limit 20`);
        return rows.map((r) => ({
          crashed: num(r[0]) === 1, error: str(r[1]), at: str(r[2]), screen: str(r[3]), message: str(r[4]),
          count: num(r[5]), users: num(r[6]), last: str(r[7]), version: str(r[8]), during: str(r[9]),
        }));
      }),
      panel<Record<string, Item[]>>(async () => {
        const p = (k: string) => `coalesce(toString(properties.${k}), '')`;
        const rows = await hogql(`
          select tupleElement(kv, 1) as k, tupleElement(kv, 2) as v, uniq(distinct_id) as n
          from (
            select distinct_id, arrayJoin(arrayConcat(
              [tuple('makes', ${p("makes")}), tuple('speaks', ${p("speaks")}), tuple('edit_time', ${p("edit_time")}), tuple('script', ${p("script")})],
              arrayMap(x -> tuple('platforms', x), splitByString(', ', ${p("platforms")})),
              arrayMap(x -> tuple('goals', x), splitByString(', ', ${p("goals")}))
            )) as kv
            from events where event = 'onboarding_done' and ${since} ${b}
          )
          where v != '' and v != 'null'
          group by k, v order by n desc limit 200`);
        const out: Record<string, Item[]> = {};
        for (const r of rows) (out[str(r[0])] ??= []).push({ label: str(r[1]), value: num(r[2]) });
        return out;
      }),
      panel<Item[]>(async () => topBy("toString(properties.app_version)")),
      panel<Item[]>(async () => topBy("toString(properties.$geoip_country_name)")),
      panel<Item[]>(async () => {
        const rows = await hogql(`
          select coalesce(toString(properties.detail), '') as plan, count() as c, uniq(distinct_id)
          from events where event = 'purchase_done' and ${since} ${b}
          group by plan order by c desc`);
        return rows.map((r) => ({ label: PLANS[str(r[0])] ?? (str(r[0]) || "Unknown"), value: num(r[1]), sub: `${num(r[2])} people` }));
      }),
      panel<FreeStats>(async () => {
        const [r] = await hogql(`
          select
            uniqIf(distinct_id, event = 'free_video'),
            countIf(event = 'free_video'),
            uniqIf(distinct_id, event = 'free_limit'),
            uniqIf(distinct_id, event = 'paywall_view' and toString(properties.detail) = 'limit'),
            uniqIf(distinct_id, event = 'purchase_done' and distinct_id in (
              select distinct_id from events where event = 'free_limit' and ${since} ${b}))
          from events where ${since} ${b}`);
        const v = (r ?? []).map(num);
        return { people: v[0], videos: v[1], hitLimit: v[2], limitPaywall: v[3], boughtAfterLimit: v[4] };
      }),
      panel<SparkStats>(async () => {
        const [r] = await hogql(`
          select
            uniqIf(distinct_id, event = 'chat_send'),
            countIf(event = 'chat_send'),
            countIf(event = 'chat_edit' and toString(properties.detail) = 'edit'),
            countIf(event = 'chat_edit' and toString(properties.detail) = 'talk'),
            countIf(event = 'chat_failed'),
            avgIf(toFloat(properties.ms), event = 'task_time' and toString(properties.task) = 'Chat edit'),
            uniqIf(distinct_id, event = 'purchase_done' and toString(properties.detail) = 'ai')
          from events where ${since} ${b}`);
        const v = (r ?? []).map(num);
        return { people: v[0], requests: v[1], edits: v[2], talk: v[3], failed: v[4], avgMs: v[5], trials: v[6] };
      }),
    ]);

  async function lagBy(expr: string, minFrames: number): Promise<LagRow[]> {
    const rows = await hogql(`
      select ${expr} as name, sum(toInt(properties.frames)) as f, sum(toInt(properties.janky)) as j, max(toInt(properties.slowest_ms))
      from events where event = 'frames' and ${since} ${b}
      group by name having f >= ${minFrames} order by j / f desc limit 10`);
    return rows.map((r) => ({ name: str(r[0]).trim() || "Unknown", frames: num(r[1]), janky: num(r[2]), slowestMs: num(r[3]) }));
  }

  async function topBy(expr: string): Promise<Item[]> {
    const rows = await hogql(`
      select ${expr} as v, uniq(distinct_id) as n from events
      where event = 'app_open' and ${since} ${b}
      group by v order by n desc limit 8`);
    return rows.map((r) => ({ label: str(r[0]) || "Unknown", value: num(r[1]) }));
  }

  return { sample: false, kpis, daily, retention, funnel, features, screens, lagScreens, lagDevices, tasks, crashes, answers, versions, countries, plans, free, spark };
}
