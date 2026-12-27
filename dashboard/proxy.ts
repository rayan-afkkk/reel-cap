import { NextResponse, type NextRequest } from "next/server";
import { COOKIE, tokenFor } from "./lib/auth";

/** Everything needs the password, except the login page, the app's Spark endpoint, its live config and pictures, and the public legal pages. */
export async function proxy(req: NextRequest) {
  const password = process.env.DASHBOARD_PASSWORD;
  const connected = Boolean(process.env.POSTHOG_PROJECT_ID && process.env.POSTHOG_PERSONAL_API_KEY);
  // Sample data only and no password set yet: open, so the look can be checked right after deploying.
  if (!password && !connected) return NextResponse.next();
  if (password && req.cookies.get(COOKIE)?.value === (await tokenFor(password))) return NextResponse.next();
  const url = req.nextUrl.clone();
  url.pathname = "/login";
  url.search = "";
  return NextResponse.redirect(url);
}

export const config = { matcher: ["/((?!login|api/login|api/spark|privacy|terms|live.json|live-art|_next|favicon.ico|icon.svg|logo.svg).*)"] };
