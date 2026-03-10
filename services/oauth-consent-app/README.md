# Sensact OAuth Consent App

This package hosts the browser consent UI for the Supabase OAuth server used by `Sensact`.

## Routes

- `/oauth/consent`

## Local development

1. Copy `.env.example` to `.env`
2. Set `VITE_SUPABASE_URL`
3. Set `VITE_SUPABASE_ANON_KEY`
4. Run:

```bash
npm install
npm run dev
```

The dev server runs at `http://127.0.0.1:3000`, which matches the current Supabase `site_url` configuration.

## Behavior

- If the browser has no Supabase session, the page prompts for email magic-link sign-in.
- Once signed in, the page calls:
  - `supabase.auth.oauth.getAuthorizationDetails`
  - `supabase.auth.oauth.approveAuthorization`
  - `supabase.auth.oauth.denyAuthorization`
- If Supabase returns `redirect_url`, the app redirects the browser back to the requesting OAuth client.
