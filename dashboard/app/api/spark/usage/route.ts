import { NextResponse } from "next/server";
import { purchaseId, usedBy, zoneOf, type Purchase } from "@/lib/usage";

/** What a subscription has used of the AI plan this month, on all its phones, for the app's Usage page. */
export const runtime = "nodejs";

export async function POST(req: Request) {
  if (req.headers.get("x-edio-app") !== "com.reelcap.app") return NextResponse.json({ error: "Not allowed." }, { status: 403 });
  let who: string | null = null;
  try {
    who = purchaseId(((await req.json()) as { purchase?: Purchase }).purchase);
  } catch {}
  if (!who) return NextResponse.json({ error: "Bad request." }, { status: 400 });
  const u = await usedBy(who, zoneOf(req), true);
  if (!u) return NextResponse.json({ error: "Not available right now." }, { status: 503 });
  return NextResponse.json({ used: { month: u.month, requests: u.requests, scenes: u.scenes, videos: u.videos } }, { headers: { "Cache-Control": "private, no-store" } });
}
