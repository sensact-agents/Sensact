import test from "node:test";
import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";

const repoRoot = new URL("../", import.meta.url);
const serverJsonPath = new URL("../server.json", import.meta.url);
const workflowPath = new URL("../.github/workflows/publish-mcp.yml", import.meta.url);
const validateScriptPath = new URL("./validate-server-json.mjs", import.meta.url);
const smokeScriptPath = new URL("./smoke-test-remote-mcp.mjs", import.meta.url);
const readmePath = new URL("../README.md", import.meta.url);

async function readUtf8(url) {
  try {
    return await readFile(url, "utf8");
  } catch {
    return null;
  }
}

test("server.json publishes Sensact as a remote-only MCP Registry entry", async () => {
  const raw = await readUtf8(serverJsonPath);
  assert.ok(raw, `expected ${serverJsonPath.pathname} to exist`);

  const serverJson = JSON.parse(raw);
  assert.equal(serverJson.name, "io.github.sensact-agents/sensact");
  assert.equal(serverJson.title, "Sensact");
  assert.equal(serverJson.websiteUrl, "https://www.sensactagent.com");
  assert.equal(serverJson.repository?.url, "https://github.com/sensact-agents/Sensact");
  assert.equal(serverJson.repository?.source, "github");
  assert.equal(serverJson.remotes?.length, 1);
  assert.deepEqual(serverJson.remotes?.[0], {
    type: "streamable-http",
    url: "https://helavgrvwipmdvyejfom.supabase.co/functions/v1/mcp",
  });
  assert.ok(
    typeof serverJson.description === "string" &&
      serverJson.description.includes("authenticated remote MCP"),
    "expected server.json description to mention the authenticated remote MCP deployment",
  );
});

test("publish workflow validates the server, smoke tests the endpoint, and publishes via GitHub OIDC", async () => {
  const workflow = await readUtf8(workflowPath);
  assert.ok(workflow, `expected ${workflowPath.pathname} to exist`);

  const requiredSnippets = [
    'tags: ["v*"]',
    "id-token: write",
    "services/mcp-service",
    "npm run typecheck",
    "services/oauth-consent-app",
    "npm test",
    "npm run build",
    "node scripts/smoke-test-remote-mcp.mjs",
    "node scripts/validate-server-json.mjs",
    'VERSION=${GITHUB_REF#refs/tags/v}',
    "./mcp-publisher login github-oidc",
    "./mcp-publisher publish",
  ];

  for (const snippet of requiredSnippets) {
    assert.match(workflow, new RegExp(snippet.replace(/[.*+?^${}()|[\]\\]/g, "\\$&")));
  }
});

test("publication helper scripts exist and target the public preview deployment", async () => {
  const validateScript = await readUtf8(validateScriptPath);
  const smokeScript = await readUtf8(smokeScriptPath);

  assert.ok(validateScript, `expected ${validateScriptPath.pathname} to exist`);
  assert.ok(smokeScript, `expected ${smokeScriptPath.pathname} to exist`);

  assert.match(validateScript, /ajv-cli/);
  assert.match(validateScript, /\$schema/);

  assert.match(smokeScript, /helavgrvwipmdvyejfom\.supabase\.co\/functions\/v1\/mcp/);
  assert.match(smokeScript, /www-authenticate/i);
  assert.match(smokeScript, /oauth-protected-resource/);
  assert.match(smokeScript, /oauth-authorization-server/);
});

test("README documents the registry entry, tag-based publishing flow, and client fallback install commands", async () => {
  const readme = await readUtf8(readmePath);
  assert.ok(readme, `expected ${readmePath.pathname} to exist`);

  const requiredSnippets = [
    "io.github.sensact-agents/sensact",
    "remote-only public preview",
    "https://helavgrvwipmdvyejfom.supabase.co/functions/v1/mcp",
    "git tag vX.Y.Z",
    "git push origin vX.Y.Z",
    'https://registry.modelcontextprotocol.io/v0/servers?search=io.github.sensact-agents/sensact',
    "codex mcp add sensact --url https://helavgrvwipmdvyejfom.supabase.co/functions/v1/mcp",
    "claude mcp add --transport http sensact https://helavgrvwipmdvyejfom.supabase.co/functions/v1/mcp",
  ];

  for (const snippet of requiredSnippets) {
    assert.match(readme, new RegExp(snippet.replace(/[.*+?^${}()|[\]\\]/g, "\\$&")));
  }
});
