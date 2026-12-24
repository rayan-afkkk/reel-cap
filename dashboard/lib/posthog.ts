import "server-only";

export function posthogConfigured(): boolean {
  return Boolean(process.env.POSTHOG_PROJECT_ID && process.env.POSTHOG_PERSONAL_API_KEY);
}

/**
 * Runs one HogQL query through PostHog's query API. Results are kept for [seconds], 10 minutes unless told
 * otherwise; 0 counts afresh, also on PostHog's side. Gives up after [timeout] ms when one is given.
 */
export async function hogql(query: string, seconds = 600, timeout?: number): Promise<unknown[][]> {
  const host = (process.env.POSTHOG_HOST || "https://us.posthog.com").replace(/\/+$/, "");
  const res = await fetch(`${host}/api/projects/${process.env.POSTHOG_PROJECT_ID}/query/`, {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      Authorization: `Bearer ${process.env.POSTHOG_PERSONAL_API_KEY}`,
    },
    body: JSON.stringify({ query: { kind: "HogQLQuery", query }, name: "edio-dashboard", ...(seconds === 0 ? { refresh: "force_blocking" } : {}) }),
    ...(seconds === 0 ? { cache: "no-store" as const } : { next: { revalidate: seconds } }),
    ...(timeout ? { signal: AbortSignal.timeout(timeout) } : {}),
  });
  if (!res.ok) {
    let detail = "";
    try {
      const j = await res.json();
      detail = j.detail || j.error || "";
    } catch {}
    if (res.status === 401 || res.status === 403) throw new Error("PostHog refused the key. Check POSTHOG_PERSONAL_API_KEY and its Query: Read scope.");
    if (res.status === 429) throw new Error("PostHog says too many requests. Try again in a few minutes.");
    throw new Error(`PostHog error ${res.status}${detail ? `: ${String(detail).slice(0, 200)}` : ""}`);
  }
  const j = (await res.json()) as { results?: unknown[][] };
  return j.results ?? [];
}
