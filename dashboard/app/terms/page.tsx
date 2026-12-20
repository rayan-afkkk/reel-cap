import type { Metadata } from "next";
import { LegalPage } from "../legal/LegalPage";

export const metadata: Metadata = { title: "Edio · Terms of Use", robots: { index: true, follow: true } };

export default function Terms() {
  return <LegalPage kind="terms" />;
}
