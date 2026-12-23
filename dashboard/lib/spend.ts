import "server-only";
import { posthogConfigured, hogql } from "./posthog";

/**
 * What the AI costs. Every call to Gemini is noted in PostHog with its tokens and an estimate of its
 * price; nothing about the person or their video. Google's own bill is the final word.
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
  constructor(private readonly model: string, private readonly kind: "chat" | "scene") {}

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
            usd: Number(this.usd.toFixed(6)), $process_person_profile: false, $geoip_disable: true,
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

/** The last 62 days in [zone], oldest first, so this month and the one before are always whole. */
export async function loadSpend(zone: string): Promise<Spend> {
  if (!posthogConfigured()) throw new Error("PostHog isn't connected.");
  const rows = await hogql(`
    select toString(toDate(toTimeZone(timestamp, '${zone}'))) as d, sum(toFloat(properties.usd)),
           countIf(toString(properties.kind) = 'chat'), countIf(toString(properties.kind) = 'scene'),
           sumIf(toFloat(properties.usd), toString(properties.kind) = 'scene')
    from events where event = '${SPEND_EVENT}' and timestamp >= now() - interval 64 day
    group by d order by d`, 60);
  const found = new Map(rows.map((r) => [String(r[0]), r]));
  const today = new Intl.DateTimeFormat("en-CA", { timeZone: zone, year: "numeric", month: "2-digit", day: "2-digit" }).format(new Date());
  const last = Date.parse(`${today}T00:00:00Z`);
  const days: SpendDay[] = [];
  for (let i = 61; i >= 0; i--) {
    const day = new Date(last - i * 86400000).toISOString().slice(0, 10);
    const r = found.get(day);
    const money = (v: unknown) => Number((Number(v ?? 0) || 0).toFixed(5));
    days.push({ day, usd: money(r?.[1]), sceneUsd: money(r?.[4]), chats: Number(r?.[2] ?? 0) || 0, scenes: Number(r?.[3] ?? 0) || 0 });
  }
  return { today, days };
}
