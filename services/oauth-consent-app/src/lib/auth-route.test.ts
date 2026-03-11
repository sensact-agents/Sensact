import { describe, expect, it } from "vitest";
import { buildRedirectTo, parseAppRoute } from "./auth-route";

describe("parseAppRoute", () => {
  it("treats the site root as the auth home", () => {
    expect(parseAppRoute("/", "")).toEqual({
      ok: true,
      route: {
        kind: "home",
      },
    });
  });

  it("parses consent routes with an authorization id", () => {
    expect(parseAppRoute("/oauth/consent", "?authorization_id=auth_123")).toEqual({
      ok: true,
      route: {
        kind: "consent",
        authorizationId: "auth_123",
      },
    });
  });

  it("fails when the consent route is missing the authorization id", () => {
    expect(parseAppRoute("/oauth/consent", "")).toEqual({
      ok: false,
      error: "missing_authorization_id",
      message: "Missing authorization_id in OAuth consent request.",
    });
  });
});

describe("buildRedirectTo", () => {
  it("keeps home redirects on the site root", () => {
    expect(buildRedirectTo("https://www.sensactagent.com/")).toBe(
      "https://www.sensactagent.com/",
    );
  });

  it("preserves the current consent request for auth callbacks", () => {
    expect(
      buildRedirectTo(
        "https://www.sensactagent.com/oauth/consent?authorization_id=auth_123",
        "auth_123",
      ),
    ).toBe("https://www.sensactagent.com/oauth/consent?authorization_id=auth_123");
  });
});
