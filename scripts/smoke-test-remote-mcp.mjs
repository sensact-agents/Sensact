#!/usr/bin/env node

const defaultServerUrl = "https://helavgrvwipmdvyejfom.supabase.co/functions/v1/mcp";
const defaultAuthMetadataUrl =
  "https://helavgrvwipmdvyejfom.supabase.co/auth/v1/.well-known/oauth-authorization-server";

export function getExpectedUrls(serverUrl = defaultServerUrl) {
  const normalizedServerUrl = serverUrl.replace(/\/+$/, "");
  return {
    serverUrl: normalizedServerUrl,
    protectedResourceMetadataUrl: `${normalizedServerUrl}/.well-known/oauth-protected-resource`,
    authorizationServerMetadataUrl: process.env.OAUTH_AUTHORIZATION_SERVER_METADATA_URL ??
      defaultAuthMetadataUrl,
  };
}

export function parseBearerChallenge(headerValue) {
  if (!headerValue || !headerValue.toLowerCase().startsWith("bearer ")) {
    throw new Error("Missing Bearer challenge in WWW-Authenticate header");
  }

  const attributes = {};
  const remainder = headerValue.slice("Bearer ".length);
  const pattern = /([a-z_]+)="([^"]*)"/gi;

  for (const match of remainder.matchAll(pattern)) {
    attributes[match[1]] = match[2];
  }

  return attributes;
}

export async function smokeTestRemoteMcp(serverUrl = process.env.MCP_SERVER_URL ?? defaultServerUrl) {
  const expected = getExpectedUrls(serverUrl);

  const unauthenticated = await fetch(expected.serverUrl);
  if (unauthenticated.status !== 401) {
    throw new Error(`Expected ${expected.serverUrl} to return 401, received ${unauthenticated.status}`);
  }

  const authHeader = unauthenticated.headers.get("www-authenticate");
  if (!authHeader) {
    throw new Error("Missing WWW-Authenticate header on unauthenticated MCP response");
  }

  const challenge = parseBearerChallenge(authHeader);
  if (challenge.resource_metadata !== expected.protectedResourceMetadataUrl) {
    throw new Error(
      `Unexpected resource_metadata URL: ${challenge.resource_metadata ?? "<missing>"} (expected ${expected.protectedResourceMetadataUrl})`,
    );
  }

  const protectedResourceResponse = await fetch(expected.protectedResourceMetadataUrl);
  if (protectedResourceResponse.status !== 200) {
    throw new Error(
      `Expected protected resource metadata to return 200, received ${protectedResourceResponse.status}`,
    );
  }

  const protectedResourceMetadata = await protectedResourceResponse.json();
  if (protectedResourceMetadata.resource !== expected.serverUrl) {
    throw new Error(
      `Unexpected protected resource "resource": ${protectedResourceMetadata.resource} (expected ${expected.serverUrl})`,
    );
  }

  const authorizationServer = protectedResourceMetadata.authorization_servers?.[0];
  if (authorizationServer !== expected.authorizationServerMetadataUrl.replace("/.well-known/oauth-authorization-server", "")) {
    throw new Error(
      `Unexpected authorization server: ${authorizationServer ?? "<missing>"} (expected ${
        expected.authorizationServerMetadataUrl.replace("/.well-known/oauth-authorization-server", "")
      })`,
    );
  }

  const authorizationServerResponse = await fetch(expected.authorizationServerMetadataUrl);
  if (authorizationServerResponse.status !== 200) {
    throw new Error(
      `Expected authorization server metadata to return 200, received ${authorizationServerResponse.status}`,
    );
  }
}

if (import.meta.url === `file://${process.argv[1]}`) {
  smokeTestRemoteMcp().catch((error) => {
    console.error(error instanceof Error ? error.message : String(error));
    process.exitCode = 1;
  });
}
