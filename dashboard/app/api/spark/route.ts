import { createHash, createPublicKey, verify } from "node:crypto";
import { after, NextResponse } from "next/server";
import { Meter, type Usage } from "@/lib/spend";
import { counted, LIMITS, over, phoneId, purchaseId, usedBy, zoneOf } from "@/lib/usage";
import { DRAW_CHECK, DRAW_SYSTEM, drawMessages, drawing, type DrawRequest } from "./scene";

/**
 * Edio Spark: the app's AI chat goes through here so the Gemini key never ships in the app.
 * The key lives only in Vercel (GEMINI_API_KEY). Requests are size-checked and, when a Redis store
 * is connected (Upstash, free), capped per install and per day so a leaked URL can't run up a bill.
 */
export const runtime = "nodejs";
export const maxDuration = 60;

type Msg = { user: boolean; text: string };
type Body = { model?: string; system?: string; messages?: Msg[]; maxTokens?: number; install?: string; thinking?: string; review?: string; draw?: DrawRequest; purchase?: { receipt?: string; signature?: string }; video?: string };

/**
 * The AI plan's receipt, checked against Google Play's signature. Only when PLAY_LICENSE_KEY is set in
 * Vercel (Play Console → Monetise with Play → Monetisation setup; it is a public key). Returns an id for
 * the purchase, null when it isn't genuine, or undefined when the check is off and there is no receipt.
 */
function buyer(p: Body["purchase"]): string | null | undefined {
  const key = process.env.PLAY_LICENSE_KEY?.trim();
  if (!key) return purchaseId(p) ?? undefined;
  try {
    const receipt = String(p?.receipt ?? "");
    const signature = String(p?.signature ?? "");
    if (!receipt || !signature || receipt.length > 4000) return null;
    const pub = createPublicKey({ key: Buffer.from(key, "base64"), format: "der", type: "spki" });
    if (!verify("RSA-SHA1", Buffer.from(receipt), pub, Buffer.from(signature, "base64"))) return null;
    return purchaseId(p);
  } catch {
    return null;
  }
}

/** Google Play's reviewers have no receipt; they type a code, of which only the hash is public. */
function reviewer(code: unknown): boolean {
  const want = process.env.REVIEW_CODE_HASH ?? "";
  if (typeof code !== "string" || code.length > 64 || want.length !== 64) return false;
  return createHash("sha256").update(code).digest("hex") === want;
}

const MODELS = (process.env.GEMINI_MODELS || "gemini-3.1-flash-lite,gemini-3.5-flash-lite")
  .split(",").map((m) => m.trim()).filter(Boolean);
/** Draws the new full-screen scenes. Its instructions are on the server, see scene.ts. */
const DRAW_MODEL = process.env.SPARK_DRAW_MODEL || "gemini-3.5-flash-lite";
const PER_INSTALL_PER_DAY = Number(process.env.SPARK_PER_INSTALL_PER_DAY || 150);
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
  const draw = body.draw && typeof body.draw === "object" ? body.draw : null;
  const model = draw ? DRAW_MODEL : body.model && MODELS.includes(body.model) ? body.model : MODELS[0];
  const system = draw ? DRAW_SYSTEM : String(body.system ?? "");
  const messages = draw ? drawMessages(draw) : Array.isArray(body.messages) ? body.messages : [];
  const install = String(body.install ?? "").replace(/[^a-zA-Z0-9-]/g, "").slice(0, 64);
  const size = system.length + messages.reduce((n, m) => n + String(m?.text ?? "").length, 0);
  // Only Edio's own chat: its instructions, a short conversation, short answers.
  if (!system.startsWith("You are Edio") || (!draw && system.length > 14000)) return fail(400, "Bad request.");
  if (!install || messages.length === 0 || messages.length > 40 || size > 40000) return fail(400, "Bad request.");
  const maxTokens = draw ? 5000 : Math.min(Math.max(Number(body.maxTokens) || 400, 16), 900);
  // How hard the model thinks before answering. Thinking tokens count toward the output limit, so
  // the limit grows with it; older apps send nothing and get the model's default.
  const LEVELS = ["minimal", "low", "medium", "high"];
  const thinking = draw ? "medium" : typeof body.thinking === "string" && LEVELS.includes(body.thinking) ? body.thinking : null;
  const budget = thinking ? { minimal: 512, low: 2048, medium: 6144, high: 12288 }[thinking]! : 0;

  const google = reviewer(body.review);
  const bought = google ? undefined : buyer(body.purchase);
  if (bought === null) return fail(402, "Spark comes with the AI plan. If you have it, open Settings and tap Restore purchases.");

  const day = new Date().toISOString().slice(0, 10);
  const counts = await count([`spark:${day}:all`, `spark:${day}:${bought ?? install}`]);
  if (counts) {
    if (counts[0] > ALL_PER_DAY) return fail(429, "Spark is very busy today. Try again tomorrow.");
    if (counts[1] > PER_INSTALL_PER_DAY) return fail(429, "That's a lot of requests today. Try again tomorrow.");
  }

  // The month's limit belongs to the subscription, not the phone: a second phone carries on where the first
  // one stopped. Google's reviewers aren't counted. Reading a video for the first time isn't a request.
  const who = bought ?? phoneId(install);
  const what = draw ? "scene" : maxTokens <= 200 ? null : "request";
  const used = google ? null : await usedBy(who, zoneOf(req));
  if (used) {
    if (!draw && over(used.requests, LIMITS.requests)) return fail(429, `You've used all ${LIMITS.requests} AI requests on this subscription this month. They come back on the 1st.`);
    if (draw && over(used.scenes, LIMITS.scenes)) return fail(429, `You've used all ${LIMITS.scenes} drawn scenes on this subscription this month. They come back on the 1st.`);
  }

  type Part = { text?: string; thought?: boolean };
  type Reply = { candidates?: { content?: { parts?: Part[] } }[]; usageMetadata?: Usage };
  type Content = { role: string; parts: { text: string }[] };
  const history: Content[] = messages.map((m) => ({ role: m.user ? "user" : "model", parts: [{ text: String(m.text).slice(0, 20000) }] }));

  // Saved once the answer is on its way, also when a later step fails: Google charges for it all the same.
  const meter = new Meter(model, draw ? "scene" : "chat", who, String(body.video ?? "").replace(/[^a-zA-Z0-9-]/g, "").slice(0, 64));
  /** The answer is good: it counts, and the app hears what the subscription has used on all its phones. */
  const take = () => {
    if (!what || google) return used;
    meter.counts = what;
    return counted(who, what, used);
  };
  after(() => meter.save());

  const ask = (contents: Content[], think: boolean) => fetch(`https://generativelanguage.googleapis.com/v1beta/models/${model}:generateContent`, {
    method: "POST",
    headers: { "Content-Type": "application/json", "x-goog-api-key": key },
    body: JSON.stringify({
      systemInstruction: { parts: [{ text: system }] },
      contents,
      generationConfig: think && thinking
        ? { maxOutputTokens: maxTokens + budget, thinkingConfig: { thinkingLevel: thinking, includeThoughts: true } }
        : { temperature: 0.3, maxOutputTokens: maxTokens },
    }),
    cache: "no-store",
  });

  /** One answer from the model: its text, a short summary of what it thought, and how much it thought. */
  async function answer(contents: Content[]): Promise<{ text: string; thought: string; tokens: number } | NextResponse> {
    let res = await ask(contents, true);
    // A model that doesn't take a thinking level answers without one rather than failing.
    if (res.status === 400 && thinking) res = await ask(contents, false);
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
    const data = (await res.json()) as Reply;
    meter.add(data.usageMetadata);
    const parts = data.candidates?.[0]?.content?.parts ?? [];
    return {
      // Only the answer goes to the person; the thoughts come back as a short summary.
      text: parts.filter((p) => !p.thought).map((p) => p.text ?? "").join("").trim(),
      thought: parts.filter((p) => p.thought).map((p) => p.text ?? "").join("\n").trim(),
      tokens: data.usageMetadata?.thoughtsTokenCount ?? 0,
    };
  }

  const first = await answer(history);
  if (first instanceof NextResponse) return first;

  if (draw) {
    const one = drawing(first.text);
    // Looked over once and drawn again; the first one stands when that doesn't come back whole.
    const again = await answer([
      ...history,
      { role: "model", parts: [{ text: one ?? first.text.slice(0, 9000) }] },
      { role: "user", parts: [{ text: one ? DRAW_CHECK : "That isn't one whole <svg>. Answer with only the complete <svg> drawing." }] },
    ]);
    const two = again instanceof NextResponse ? null : drawing(again.text);
    const svg = two ?? one;
    if (!svg) return fail(502, "Spark couldn't draw that. Try saying it another way.");
    return NextResponse.json({ svg, used: take(), first: one, thoughts: first.tokens + (again instanceof NextResponse ? 0 : again.tokens) });
  }
  if (!first.text) return fail(502, "Spark had no answer for that. Try saying it another way.");
  let final = first;
  let thought = first.thought;
  let tokens = first.tokens;

  // A second look: for real edit requests (medium or high thinking), the model checks its own draft
  // against the request and the video's words and times, and fixes what is off before it is sent.
  const review = process.env.SPARK_REVIEW !== "0" && (thinking === "high" || thinking === "medium");
  if (review) {
    const check = await answer([
      ...history,
      { role: "model", parts: [{ text: first.text }] },
      {
        role: "user",
        parts: [{
          text:
            "[Edio check, not from the person] Before this answer goes to them, check it. Re-read their last message and the video's words and times. " +
            "Is every change they asked for there, and nothing they didn't ask for? Is each time on the exact words they meant? " +
            "Are the colours and texts exactly what they said, with no made-up titles or words? Is every command in the right format? " +
            "Fix any mistake. Reply with only the final answer, in the same format: a short reply to them, then the commands. " +
            "Write it as your one and only answer: never mention a draft, a check, a fix or corrections.",
        }],
      },
    ]);
    if (!(check instanceof NextResponse) && check.text) {
      final = check;
      thought = [first.thought, check.thought].filter(Boolean).join("\n\n");
      tokens += check.tokens;
    }
  }
  // How much the model thought (tokens), and a short summary of it the app can show.
  return NextResponse.json({ text: final.text, thoughts: tokens, thought: thought.slice(0, 2000), checked: review, used: take() });
}
