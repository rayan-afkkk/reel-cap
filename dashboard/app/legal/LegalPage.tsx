import legal from "./legal.json";

/** A public legal page with the same words as the app (a unit test in the app keeps them equal). */
export function LegalPage({ kind }: { kind: "privacy" | "terms" }) {
  const sections = legal[kind] as [string, string][];
  const title = kind === "privacy" ? "Privacy Policy" : "Terms of Use";
  return (
    <main className="legal">
      <a className="legal-brand" href="/privacy">Edio</a>
      <h1>{title}</h1>
      <p className="legal-date">Last updated {legal.updated}</p>
      {sections.map(([heading, text]) => (
        <section key={heading}>
          <h2>{heading}</h2>
          <p>{text}</p>
        </section>
      ))}
      <nav className="legal-nav">
        <a href="/privacy">Privacy Policy</a>
        <span>·</span>
        <a href="/terms">Terms of Use</a>
      </nav>
    </main>
  );
}
