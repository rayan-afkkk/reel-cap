import { createHash, timingSafeEqual } from "node:crypto";
import { NextResponse } from "next/server";
import { loadSpend } from "@/lib/spend";

/**
 * What the AI cost, day by day, for the owner's phone widget. Totals only, and only with the private
 * link: this is the SHA-256 of its last part. To make a new link, change the hash.
 */
const LINK_HASH = "5aded85712a020345921d36f5f7bae2974b9c2bc98951a940c95dd78fb5f2845";

export const runtime = "nodejs";

export async function GET(req: Request) {
  const q = new URL(req.url).searchParams;
  const given = createHash("sha256").update((q.get("k") ?? "").slice(0, 100)).digest();
  if (!timingSafeEqual(given, Buffer.from(LINK_HASH, "hex"))) return NextResponse.json({ error: "Not found." }, { status: 404 });
  let zone = q.get("tz") ?? "UTC";
  try {
    if (!/^[A-Za-z0-9_+\-/]{1,40}$/.test(zone)) throw new Error();
    new Intl.DateTimeFormat("en", { timeZone: zone });
  } catch {
    zone = "UTC";
  }
  try {
    return NextResponse.json(await loadSpend(zone), { headers: { "Cache-Control": "private, no-store" } });
  } catch (e) {
    console.error("spend:", e instanceof Error ? e.message : e);
    return NextResponse.json({ error: "The numbers aren't available right now." }, { status: 502 });
  }
}
