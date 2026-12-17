import { NextResponse } from "next/server";
import { COOKIE, tokenFor } from "@/lib/auth";

export async function POST(req: Request) {
  const form = await req.formData();
  const given = String(form.get("password") ?? "");
  const password = process.env.DASHBOARD_PASSWORD;
  const base = new URL(req.url);
  if (!password || given !== password) {
    return NextResponse.redirect(new URL("/login?wrong=1", base), 303);
  }
  const res = NextResponse.redirect(new URL("/", base), 303);
  res.cookies.set(COOKIE, await tokenFor(password), { httpOnly: true, secure: base.protocol === "https:", sameSite: "lax", path: "/", maxAge: 60 * 60 * 24 * 90 });
  return res;
}
