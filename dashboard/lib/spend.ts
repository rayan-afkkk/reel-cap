import "server-only";
import { posthogConfigured, hogql } from "./posthog";

/**
 * What the AI costs. Every call to Gemini is noted in PostHog with its tokens and an estimate of its
 * price, and a hash of the subscription it counts for (see usage.ts); nothing of what was asked or of the
 * video. Google's own bill is the final word.
 */
export const SPEND_EVENT = "spark_cost";

/** US dollars for a million tokens: read, read from Google's cache, and written (thinking included). */
const PRICES: Record<string, [number, number, number]> = {
  "gemini-3.1-flash-lite": [0.25, 0.025, 1.5],
  "gemini-3.5-flash-lite": [0.3, 0.03, 2.5],
};
/** A model that isn't listed counts as the dearest one, so the total is never too low. */
const DEAREST: [number, number, number] = [0.3, 0.03, 2.5];

export type Usage = { promptTokenCount?: number; cachedContentTokenCount?: number; candidatesTokenCount?: number; thoughtsTokenCount?: number };

export class Meter {
  calls = 0;
  input = 0;
  output = 0;
  usd = 0;
  /** What this takes from the month's limit, set once there is an answer. */
  counts: "request" | "scene" | null = null;
  constructor(private readonly model: string, private readonly kind: "chat" | "scene", private readonly who: string, private readonly video: string) {}

  add(u: Usage | undefined) {
    const read = u?.promptTokenCount ?? 0;
    const cached = Math.min(u?.cachedContentTokenCount ?? 0, read);
    const wrote = (u?.candidatesTokenCount ?? 0) + (u?.thoughtsTokenCount ?? 0);
    const [a, b, c] = PRICES[this.model] ?? DEAREST;
    this.calls++;
    this.input += read;
    this.output += wrote;
    this.usd += ((read - cached) * a + cached * b + wrote * c) / 1e6;
  }

  /** Notes the request. Never throws: an answer must not fail because of its own bookkeeping. */
  async save() {
    const key = process.env.POSTHOG_PROJECT_KEY;
    if (!key || this.calls === 0) return;
    try {
      const res = await fetch(`${(process.env.POSTHOG_INGEST_HOST || "https://us.i.posthog.com").replace(/\/+$/, "")}/capture/`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          api_key: key,
          event: SPEND_EVENT,
          distinct_id: "spark-server",
          properties: {
            kind: this.kind, model: this.model, calls: this.calls, tokens_in: this.input, tokens_out: this.output,
            usd: Number(this.usd.toFixed(6)), who: this.who,
            ...(this.counts ? { counts: this.counts } : {}), ...(this.video ? { video: this.video } : {}), $process_person_profile: false, $geoip_disable: true,
          },
        }),
        cache: "no-store",
        signal: AbortSignal.timeout(5000),
      });
      if (!res.ok) console.error("spend:", res.status);
    } catch (e) {
      console.error("spend:", e instanceof Error ? e.name : "failed");
    }
  }
}

/** [sceneUsd] is the part of [usd] that went on drawn scenes. */
export type SpendDay = { day: string; usd: number; sceneUsd: number; chats: number; scenes: number };
export type Spend = { today: string; days: SpendDay[] };

/**
 * Before the server noted its costs, only the app's own events tell what was used. Those days are filled in
 * from them at the usual price of one request and one scene. The chat moved to Gemini on December 20.
 */
const NOTED_FROM = "2026-12-23 16:52:19";
const GEMINI_FROM = "2026-12-20 00:00:00";
const USUAL = { chat: 0.006, scene: 0.02 };

async function before(zone: string): Promise<Map<string, { chats: number; scenes: number }>> {
  const rows = await hogql(`
    select toString(toDate(toTimeZone(timestamp, '${zone}'))) as d, countIf(event = 'chat_send'),
           sumIf(toFloat(splitByString(' ', toString(properties.detail))[1]), event = 'scene_drawn')
    from events where event in ('chat_send', 'scene_drawn')
      and timestamp >= toDateTime('${GEMINI_FROM}', 'UTC') and timestamp < toDateTime('${NOTED_FROM}', 'UTC')
    group by d`, 3600);
  return new Map(rows.map((r) => [String(r[0]), { chats: Number(r[1]) || 0, scenes: Number(r[2]) || 0 }]));
}

/** The last 62 days in [zone], oldest first, so this month and the one before are always whole. */
export async function loadSpend(zone: string): Promise<Spend> {
  if (!posthogConfigured()) throw new Error("PostHog isn't connected.");
  const [rows, old] = await Promise.all([hogql(`
    select toString(toDate(toTimeZone(timestamp, '${zone}'))) as d, sum(toFloat(properties.usd)),
           countIf(toString(properties.kind) = 'chat'), countIf(toString(properties.kind) = 'scene'),
           sumIf(toFloat(properties.usd), toString(properties.kind) = 'scene')
    from events where event = '${SPEND_EVENT}' and timestamp >= now() - interval 64 day
    group by d order by d`, 60), before(zone)]);
  const found = new Map(rows.map((r) => [String(r[0]), r]));
  const today = new Intl.DateTimeFormat("en-CA", { timeZone: zone, year: "numeric", month: "2-digit", day: "2-digit" }).format(new Date());
  const last = Date.parse(`${today}T00:00:00Z`);
  const days: SpendDay[] = [];
  for (let i = 61; i >= 0; i--) {
    const day = new Date(last - i * 86400000).toISOString().slice(0, 10);
    const r = found.get(day);
    const o = old.get(day) ?? { chats: 0, scenes: 0 };
    const n = (v: unknown) => Number(v ?? 0) || 0;
    const money = (v: number) => Number(v.toFixed(5));
    const sceneUsd = n(r?.[4]) + o.scenes * USUAL.scene;
    days.push({
      day,
      usd: money(n(r?.[1]) + o.chats * USUAL.chat + o.scenes * USUAL.scene),
      sceneUsd: money(sceneUsd),
      chats: n(r?.[2]) + o.chats,
      scenes: n(r?.[3]) + o.scenes,
    });
  }
  return { today, days };
}
