export type AuthorizationIdParseResult =
  | {
      ok: true;
      authorizationId: string;
    }
  | {
      ok: false;
      error: "missing_authorization_id";
      message: string;
    };

export interface OAuthAuthorizationDetailsLike {
  authorization_id: string;
  redirect_uri: string;
  client: {
    id: string;
    name: string;
    redirect_uris?: string[];
  };
  user: {
    id: string;
    email: string;
  };
  scope: string;
}

export interface OAuthRedirectLike {
  redirect_url: string;
}

export type ClassifiedAuthorization =
  | {
      kind: "redirect";
      redirectUrl: string;
    }
  | {
      kind: "consent";
      authorizationId: string;
      clientName: string;
      redirectHost: string;
      userEmail: string;
      scopes: string[];
    };

export type ConsentScreen =
  | {
      kind: "sign_in";
      title: string;
      description: string;
      authorizationId: string;
    }
  | {
      kind: "consent";
      eyebrow: string;
      title: string;
      subtitle: string;
      redirectHost: string;
      scopes: string[];
      authorizationId: string;
    };

export function parseAuthorizationId(search: string): AuthorizationIdParseResult {
  const params = new URLSearchParams(search);
  const authorizationId = params.get("authorization_id")?.trim();
  if (!authorizationId) {
    return {
      ok: false,
      error: "missing_authorization_id",
      message: "Missing authorization_id in OAuth consent request.",
    };
  }

  return {
    ok: true,
    authorizationId,
  };
}

export function classifyAuthorizationResponse(
  data: OAuthAuthorizationDetailsLike | OAuthRedirectLike,
): ClassifiedAuthorization {
  if ("redirect_url" in data) {
    return {
      kind: "redirect",
      redirectUrl: data.redirect_url,
    };
  }

  return {
    kind: "consent",
    authorizationId: data.authorization_id,
    clientName: data.client.name,
    redirectHost: new URL(data.redirect_uri).host,
    userEmail: data.user.email,
    scopes: data.scope.split(/\s+/).filter(Boolean),
  };
}

export function buildConsentScreen(input: {
  authorizationId: string;
  sessionStatus: "signed_out" | "signed_in";
  authorization?: Extract<ClassifiedAuthorization, { kind: "consent" }>;
}): ConsentScreen {
  if (input.sessionStatus === "signed_out") {
    return {
      kind: "sign_in",
      title: "Sign in to continue",
      description:
        "Use the same Sensact account that owns the devices you want this MCP client to access.",
      authorizationId: input.authorizationId,
    };
  }

  if (!input.authorization) {
    throw new Error("Authorization details are required for signed-in consent screens.");
  }

  return {
    kind: "consent",
    eyebrow: "Remote MCP authorization",
    title: `Allow ${input.authorization.clientName} to use your Sensact devices?`,
    subtitle: `Signed in as ${input.authorization.userEmail}`,
    redirectHost: input.authorization.redirectHost,
    scopes: input.authorization.scopes,
    authorizationId: input.authorization.authorizationId,
  };
}
