import type { Metadata } from "next";
import { LegalPage } from "../legal/LegalPage";

export const metadata: Metadata = { title: "Edio · Privacy Policy", robots: { index: true, follow: true } };

export default function Privacy() {
  return <LegalPage kind="privacy" />;
}
