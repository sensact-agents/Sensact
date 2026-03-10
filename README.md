# Sensact

Sensact is a `Supabase`-hosted `remote MCP` device platform.

The goal is to let `LLM` clients such as `Codex` or `Claude` discover and invoke capabilities on user-owned devices through a standard MCP server, while `Supabase Auth` provides the OAuth 2.1 authorization flow and `Postgres + Realtime + Storage` provide the control plane.

## Current Scope

`v1` is focused on one-shot device capability invocation:

- list devices visible to the authenticated user
- inspect device capabilities
- invoke simple device capabilities through jobs
- return structured results or artifact references

Reference `v1` capabilities:

- `vision.camera_capture`
- `contacts.find_contact`
- `vision.screen_capture`

Planned later phases:

- `v2`: `WebRTC` media sessions for realtime audio/video
- `v3`: advanced actions and realtime inference orchestration

## Repository Layout

- [docs](/Users/luolingfeng/Sensact/docs)
  - Product, architecture, data model, MCP API, Supabase schema, consent, runtime design
- [schemas/mcp](/Users/luolingfeng/Sensact/schemas/mcp)
  - JSON Schema contracts and MCP tool registration metadata
- [services/mcp-service](/Users/luolingfeng/Sensact/services/mcp-service)
  - Shared TypeScript package for MCP tool definitions and server-side structure
- [services/oauth-consent-app](/Users/luolingfeng/Sensact/services/oauth-consent-app)
  - Browser consent UI for the Supabase OAuth server at `/oauth/consent`
- [supabase](/Users/luolingfeng/Sensact/supabase)
  - Edge Function MCP gateway, migrations, config, seed

Not part of this repository snapshot:

- [mediapipe](/Users/luolingfeng/Sensact/mediapipe)
  - ignored as a nested upstream repository

## Key Documents

- [sensact-app-product-design.md](/Users/luolingfeng/Sensact/docs/sensact-app-product-design.md)
- [sensact-system-architecture.md](/Users/luolingfeng/Sensact/docs/sensact-system-architecture.md)
- [sensact-mcp-api.md](/Users/luolingfeng/Sensact/docs/sensact-mcp-api.md)
- [sensact-supabase-schema.md](/Users/luolingfeng/Sensact/docs/sensact-supabase-schema.md)
- [sensact-oauth-consent.md](/Users/luolingfeng/Sensact/docs/sensact-oauth-consent.md)

## Current Implementation Status

Implemented in this repository:

- `Supabase Edge Function` MCP gateway at [supabase/functions/mcp](/Users/luolingfeng/Sensact/supabase/functions/mcp)
- protected resource metadata and `WWW-Authenticate` challenge for remote MCP OAuth
- `list_devices`, `list_device_capabilities`, `invoke_device_capability`, `get_artifact`
- Supabase SQL migrations for core registry, capability, execution, artifact, and RLS setup
- local OAuth consent app for `Supabase Auth` authorization UI

Known limitations:

- No real device runtime is wired yet, so device discovery depends on external device registration
- `invoke_device_capability` requires an actual device runtime to consume jobs and write results
- The consent app is local-only until deployed to a stable web host

## Prerequisites

- `Node.js 20+`
- `npm`
- `Supabase CLI`
- a `Supabase` project with:
  - OAuth server enabled
  - dynamic OAuth app registration enabled
  - this repository linked or configured against that project

## Local Development

### 1. MCP shared package

```bash
cd /Users/luolingfeng/Sensact/services/mcp-service
npm install
npm run typecheck
```

### 2. OAuth consent app

```bash
cd /Users/luolingfeng/Sensact/services/oauth-consent-app
cp .env.example .env
```

Set:

- `VITE_SUPABASE_URL`
- `VITE_SUPABASE_ANON_KEY`

Then run:

```bash
npm install
npm run dev
```

By default the consent app runs at:

```text
http://127.0.0.1:3000/oauth/consent
```

### 3. Supabase schema and function deployment

Push migrations:

```bash
cd /Users/luolingfeng/Sensact
supabase db push --linked --yes
```

Deploy the MCP function:

```bash
cd /Users/luolingfeng/Sensact
supabase functions deploy mcp --project-ref <project-ref> --use-api --no-verify-jwt
```

`--no-verify-jwt` is intentional. The gateway must return its own `401 + WWW-Authenticate` challenge for remote MCP discovery.

## MCP Endpoints

Server URL:

```text
https://<project-ref>.supabase.co/functions/v1/mcp
```

Protected resource metadata:

```text
https://<project-ref>.supabase.co/functions/v1/mcp/.well-known/oauth-protected-resource
```

Authorization server metadata:

```text
https://<project-ref>.supabase.co/auth/v1/.well-known/oauth-authorization-server
```

## Using With Codex

Add the remote MCP server:

```bash
codex mcp add sensact --url https://<project-ref>.supabase.co/functions/v1/mcp
```

Log in through Supabase OAuth:

```bash
codex mcp login sensact
```

Check status:

```bash
codex mcp list
codex mcp get sensact
```

## Verification Commands

Consent app:

```bash
cd /Users/luolingfeng/Sensact/services/oauth-consent-app
npm test
npm run build
```

MCP shared package:

```bash
cd /Users/luolingfeng/Sensact/services/mcp-service
npm run typecheck
```

Remote MCP discovery:

```bash
curl -i https://<project-ref>.supabase.co/functions/v1/mcp
curl -i https://<project-ref>.supabase.co/functions/v1/mcp/.well-known/oauth-protected-resource
curl -i https://<project-ref>.supabase.co/auth/v1/.well-known/oauth-authorization-server
```

## Git

Current repository bootstrap:

- commit: `d394e5b`
- tag: `v0.1.0`
