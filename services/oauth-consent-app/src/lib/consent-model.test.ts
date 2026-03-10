import { describe, expect, it } from "vitest";
import {
  buildConsentScreen,
  classifyAuthorizationResponse,
  parseAuthorizationId,
} from "./consent-model";

describe("parseAuthorizationId", () => {
  it("returns the authorization id when present", () => {
    expect(parseAuthorizationId("?authorization_id=auth_123")).toEqual({
      ok: true,
      authorizationId: "auth_123",
    });
  });

  it("fails when the authorization id is missing", () => {
    expect(parseAuthorizationId("?state=abc")).toEqual({
      ok: false,
      error: "missing_authorization_id",
      message: "Missing authorization_id in OAuth consent request.",
    });
  });
});

describe("classifyAuthorizationResponse", () => {
  it("returns redirect state when Supabase already approved the request", () => {
    expect(
      classifyAuthorizationResponse({
        redirect_url: "https://client.example/callback?code=123",
      }),
    ).toEqual({
      kind: "redirect",
      redirectUrl: "https://client.example/callback?code=123",
    });
  });

  it("normalizes consent details into a UI model", () => {
    expect(
      classifyAuthorizationResponse({
        authorization_id: "auth_123",
        redirect_uri: "https://client.example/callback",
        client: {
          id: "client_1",
          name: "Codex Desktop",
          redirect_uris: ["https://client.example/callback"],
        },
        user: {
          id: "user_1",
          email: "user@example.com",
        },
        scope: "openid profile email sensact.devices.read sensact.devices.invoke",
      }),
    ).toEqual({
      kind: "consent",
      authorizationId: "auth_123",
      clientName: "Codex Desktop",
      redirectHost: "client.example",
      userEmail: "user@example.com",
      scopes: [
        "openid",
        "profile",
        "email",
        "sensact.devices.read",
        "sensact.devices.invoke",
      ],
    });
  });
});

describe("buildConsentScreen", () => {
  it("builds a sign-in screen when the user has no session", () => {
    expect(
      buildConsentScreen({
        authorizationId: "auth_123",
        sessionStatus: "signed_out",
      }),
    ).toEqual({
      kind: "sign_in",
      title: "Sign in to continue",
      description:
        "Use the same Sensact account that owns the devices you want this MCP client to access.",
      authorizationId: "auth_123",
    });
  });

  it("builds the consent summary for an authenticated user", () => {
    expect(
      buildConsentScreen({
        authorizationId: "auth_123",
        sessionStatus: "signed_in",
        authorization: {
          kind: "consent",
          authorizationId: "auth_123",
          clientName: "Claude",
          redirectHost: "claude.ai",
          userEmail: "user@example.com",
          scopes: ["sensact.devices.read", "sensact.artifacts.read"],
        },
      }),
    ).toEqual({
      kind: "consent",
      eyebrow: "Remote MCP authorization",
      title: "Allow Claude to use your Sensact devices?",
      subtitle: "Signed in as user@example.com",
      redirectHost: "claude.ai",
      scopes: ["sensact.devices.read", "sensact.artifacts.read"],
      authorizationId: "auth_123",
    });
  });
});
