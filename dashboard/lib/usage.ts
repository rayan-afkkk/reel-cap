import "server-only";
import { createHash } from "node:crypto";
import { hogql, posthogConfigured } from "./posthog";
import { SPEND_EVENT } from "./spend";

/**
 * How much of the AI plan a subscription has used this month, on every phone it is on. Counted from the
 * notes the server already keeps of its AI calls ([Meter]), so there is no other database. A subscription
 * is only known by a hash of Google's purchase token: no name, no email, nothing that leads back.
 */
export type Used = { month: string; requests: number; scenes: number; videos: number };

/** The month's limits, the same ones the app reads from live.json (see next.config.mjs). */
export const LIMITS = {
  requests: (Number(process.env.AI_VIDEOS) || 30) * (Number(process.env.AI_PROMPTS) || 10),
  scenes: Number(process.env.AI_SCENES) || 60,
};
/**
 * The phone gives back a request that changed nothing, and the server can't see that. So it only says no
 * a little later than the app would, and nobody loses a request they still have.
 */
const SLACK = 1.05;
export const over = (used: number, limit: number) => used >= Math.ceil(limit * SLACK);

export type Purchase = { receipt?: string; signature?: string };

const hash = (s: string) => createHash("sha256").update(s).digest("hex").slice(0, 32);

/** The purchase behind a receipt for the AI plan, or null when it isn't one. Doesn't check the signature. */
export function purchaseId(p: Purchase | undefined): string | null {
  try {
    const receipt = String(p?.receipt ?? "");
    if (!receipt || receipt.length > 4000) return null;
    const r = JSON.parse(receipt) as { packageName?: string; productId?: string; productIds?: string[]; purchaseToken?: string };
    const ids = r.productIds ?? (r.productId ? [r.productId] : []);
    if (r.packageName !== "com.reelcap.app" || !ids.includes("edio_ai") || !r.purchaseToken) return null;
    return hash(String(r.purchaseToken));
  } catch {
    return null;
  }
}

/** Who a phone without a receipt counts as: itself. */
export const phoneId = (install: string) => hash(`phone:${install}`);

/** The time zone the request comes from, so the month turns over at midnight there as it does in the app. */
export function zoneOf(req: Request): string {
  const zone = req.headers.get("x-vercel-ip-timezone") ?? "";
  try {
    if (!/^[A-Za-z_]+(\/[A-Za-z0-9_+-]+){0,2}$/.test(zone)) return "UTC";
    new Intl.DateTimeFormat("en", { timeZone: zone });
    return zone;
  } catch {
    return "UTC";
  }
}

export const monthIn = (zone: string, now = new Date()) =>
  new Intl.DateTimeFormat("en-CA", { timeZone: zone, year: "numeric", month: "2-digit" }).format(now).slice(0, 7);

/** What this server last knew, so not every request asks again and a request counts before PostHog has it. */
const known = new Map<string, Used & { at: number }>();

function keep(who: string, u: Used, at: number) {
  if (known.size > 5000) known.clear();
  known.set(who, { ...u, at });
}

/** This month's use of [who], or null when it can't be told right now (then only the app's own limit holds). */
export async function usedBy(who: string, zone: string, fresh = false): Promise<Used | null> {
  const month = monthIn(zone);
  const last = known.get(who);
  const have = last?.month === month ? last : undefined;
  // Far from the limit a slightly old number does no harm.
  const near = have && (have.requests > LIMITS.requests * 0.7 || have.scenes > LIMITS.scenes * 0.7);
  if (have && !fresh && Date.now() - have.at < (near ? 30_000 : 300_000)) return have;
  if (!posthogConfigured() || !/^[0-9a-f]{32}$/.test(who)) return have ?? null;
  try {
    const [row] = await hogql(`
      select countIf(toString(properties.counts) = 'request'), countIf(toString(properties.counts) = 'scene'),
             uniqIf(toString(properties.video), toString(properties.counts) = 'request' and toString(properties.video) != '')
      from events where event = '${SPEND_EVENT}' and toString(properties.who) = '${who}'
        and timestamp >= toDateTime('${month}-01 00:00:00', '${zone}')`, 0, 3000);
    const n = (i: number) => Number(row?.[i] ?? 0) || 0;
    // Never lower than what was counted here: the newest ones take a moment to arrive.
    const u = { month, requests: Math.max(n(0), have?.requests ?? 0), scenes: Math.max(n(1), have?.scenes ?? 0), videos: Math.max(n(2), have?.videos ?? 0) };
    keep(who, u, Date.now());
    return u;
  } catch (e) {
    console.error("usage:", e instanceof Error ? e.message : "failed");
    return have ?? null;
  }
}

/** One more request or scene for [who]; returns the new count. */
export function counted(who: string, what: "request" | "scene", before: Used | null): Used | null {
  const now = known.get(who);
  const u = now && now.month === before?.month ? now : before;
  if (!u) return null;
  const next = { ...u, requests: u.requests + (what === "request" ? 1 : 0), scenes: u.scenes + (what === "scene" ? 1 : 0) };
  keep(who, next, now?.at ?? 0);
  return { month: next.month, requests: next.requests, scenes: next.scenes, videos: next.videos };
}
