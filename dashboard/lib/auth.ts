/** Cookie value for a signed-in browser: a hash of the password, so the password itself is never stored. */
export async function tokenFor(password: string): Promise<string> {
  const data = new TextEncoder().encode(`edio-dashboard:${password}`);
  const hash = await crypto.subtle.digest("SHA-256", data);
  return Array.from(new Uint8Array(hash), (b) => b.toString(16).padStart(2, "0")).join("");
}
export const COOKIE = "edio_dash";
