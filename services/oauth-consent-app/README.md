# Sensact Web Auth App

This package hosts the browser auth and consent UI for the Supabase OAuth server used by `Sensact`.

## Routes

- `/`
- `/oauth/consent`
- production target: `https://www.sensactagent.com/oauth/consent`

## Local development

1. Copy `.env.example` to `.env`
2. Set `VITE_SUPABASE_URL`
3. Set `VITE_SUPABASE_ANON_KEY`
4. Run:

```bash
npm install
npm run dev
```

The dev server runs at `http://127.0.0.1:3000` for local iteration. The production `site_url` should point to `https://www.sensactagent.com`.

## Behavior

- `/` acts as the primary Sensact web auth entry point.
- The app supports Google sign-in via `supabase.auth.signInWithOAuth({ provider: "google" })`.
- Passwordless email magic-link sign-in remains available as a fallback.
- If the browser has no Supabase session on `/oauth/consent`, the page prompts for sign-in before resuming the pending MCP authorization request.
- Once signed in, the page calls:
  - `supabase.auth.oauth.getAuthorizationDetails`
  - `supabase.auth.oauth.approveAuthorization`
  - `supabase.auth.oauth.denyAuthorization`
- If Supabase returns `redirect_url`, the app redirects the browser back to the requesting OAuth client.
