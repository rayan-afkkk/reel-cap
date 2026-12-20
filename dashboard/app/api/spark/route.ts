import { NextResponse } from "next/server";

/**
 * Edio Spark: the app's AI chat goes through here so the Gemini key never ships in the app.
 * The key lives only in Vercel (GEMINI_API_KEY). Requests are size-checked and, when a Redis store
 * is connected (Upstash, free), capped per install and per day so a leaked URL can't run up a bill.
 */
export const runtime = "nodejs";
export const maxDuration = 60;

type Msg = { user: boolean; text: string };
type Body = { model?: string; system?: string; messages?: Msg[]; maxTokens?: number; install?: string };

const MODELS = (process.env.GEMINI_MODELS || "gemini-2.5-flash-lite,gemini-3.5-flash-lite,gemini-3.1-flash-lite")
  .split(",").map((m) => m.trim()).filter(Boolean);
const PER_INSTALL_PER_DAY = Number(process.env.SPARK_PER_INSTALL_PER_DAY || 40);
const ALL_PER_DAY = Number(process.env.SPARK_DAILY_LIMIT || 3000);

const fail = (status: number, error: string) => NextResponse.json({ error }, { status });

/** Upstash Redis over REST, if connected (Vercel → Storage → Upstash adds these variables). */
async function count(keys: string[]): Promise<number[] | null> {
  const url = process.env.UPSTASH_REDIS_REST_URL || process.env.KV_REST_API_URL;
  const token = process.env.UPSTASH_REDIS_REST_TOKEN || process.env.KV_REST_API_TOKEN;
  if (!url || !token) return null;
  const commands = keys.flatMap((k) => [["INCR", k], ["EXPIRE", k, "90000"]]);
  const res = await fetch(`${url.replace(/\/+$/, "")}/pipeline`, {
    method: "POST",
    headers: { Authorization: `Bearer ${token}`, "Content-Type": "application/json" },
    body: JSON.stringify(commands),
    cache: "no-store",
  });
  if (!res.ok) return null;
  const out = (await res.json()) as { result: number }[];
  return keys.map((_, i) => Number(out[i * 2]?.result ?? 0));
}

export async function POST(req: Request) {
  const key = process.env.GEMINI_API_KEY;
  if (!key) return fail(503, "Spark isn't set up yet.");
  if (req.headers.get("x-edio-app") !== "com.reelcap.app") return fail(403, "Not allowed.");

  let body: Body;
  try {
    body = (await req.json()) as Body;
  } catch {
    return fail(400, "Bad request.");
  }
  const model = body.model && MODELS.includes(body.model) ? body.model : MODELS[0];
  const system = String(body.system ?? "");
  const messages = Array.isArray(body.messages) ? body.messages : [];
  const install = String(body.install ?? "").replace(/[^a-zA-Z0-9-]/g, "").slice(0, 64);
  const size = system.length + messages.reduce((n, m) => n + String(m?.text ?? "").length, 0);
  // Only Edio's own chat: its instructions, a short conversation, short answers.
  if (!system.startsWith("You are Edio") || system.length > 9000) return fail(400, "Bad request.");
  if (!install || messages.length === 0 || messages.length > 40 || size > 40000) return fail(400, "Bad request.");
  const maxTokens = Math.min(Math.max(Number(body.maxTokens) || 400, 16), 500);

  const day = new Date().toISOString().slice(0, 10);
  const counts = await count([`spark:${day}:all`, `spark:${day}:${install}`]);
  if (counts) {
    if (counts[0] > ALL_PER_DAY) return fail(429, "Spark is very busy today. Try again tomorrow.");
    if (counts[1] > PER_INSTALL_PER_DAY) return fail(429, "That's a lot of requests today. Try again tomorrow.");
  }

  const res = await fetch(`https://generativelanguage.googleapis.com/v1beta/models/${model}:generateContent`, {
    method: "POST",
    headers: { "Content-Type": "application/json", "x-goog-api-key": key },
    body: JSON.stringify({
      systemInstruction: { parts: [{ text: system }] },
      contents: messages.map((m) => ({ role: m.user ? "user" : "model", parts: [{ text: String(m.text).slice(0, 20000) }] })),
      generationConfig: { temperature: 0.3, maxOutputTokens: maxTokens },
    }),
    cache: "no-store",
  });
  if (res.status === 429) return fail(429, "Spark is busy right now. Try again in a minute.");
  if (!res.ok) {
    // Google's error code only (e.g. NOT_FOUND, PERMISSION_DENIED), never the key: helps tell a bad key from a retired model.
    let detail = `gemini ${res.status}`;
    try {
      const e = (await res.json()) as { error?: { status?: string; message?: string } };
      detail += ` ${e.error?.status ?? ""}: ${(e.error?.message ?? "").replace(/key=[^&\s]+/g, "key=…").slice(0, 160)}`;
    } catch {}
    console.error("spark:", detail);
    return NextResponse.json({ error: "Spark couldn't answer right now. Try again in a minute.", detail }, { status: 502 });
  }
  const data = (await res.json()) as { candidates?: { content?: { parts?: { text?: string }[] } }[] };
  const text = (data.candidates?.[0]?.content?.parts ?? []).map((p) => p.text ?? "").join("").trim();
  if (!text) return fail(502, "Spark had no answer for that. Try saying it another way.");
  return NextResponse.json({ text });
}
