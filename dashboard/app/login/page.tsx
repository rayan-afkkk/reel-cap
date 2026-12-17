export default async function Login({ searchParams }: { searchParams: Promise<{ wrong?: string }> }) {
  const { wrong } = await searchParams;
  const noPassword = !process.env.DASHBOARD_PASSWORD;
  return (
    <main className="login">
      <form method="post" action="/api/login" className="login-card">
        {/* eslint-disable-next-line @next/next/no-img-element */}
        <img src="/logo.svg" alt="" width={56} height={56} />
        <h1>Edio analytics</h1>
        {noPassword ? (
          <p className="muted">Add a <code>DASHBOARD_PASSWORD</code> environment variable in Vercel, then redeploy.</p>
        ) : (
          <>
            <input type="password" name="password" placeholder="Password" autoFocus required aria-label="Password" />
            {wrong && <p className="error">That password didn&apos;t match.</p>}
            <button type="submit">Open dashboard</button>
          </>
        )}
      </form>
    </main>
  );
}
