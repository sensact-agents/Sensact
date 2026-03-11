export type AppRoute =
  | {
      kind: "home";
    }
  | {
      kind: "consent";
      authorizationId: string;
    };

export type AppRouteParseResult =
  | {
      ok: true;
      route: AppRoute;
    }
  | {
      ok: false;
      error: "missing_authorization_id";
      message: string;
    };

export function parseAppRoute(pathname: string, search: string): AppRouteParseResult {
  const normalizedPath = pathname.endsWith("/") && pathname !== "/" ? pathname.slice(0, -1) : pathname;

  if (normalizedPath === "/oauth/consent") {
    const authorizationId = new URLSearchParams(search).get("authorization_id")?.trim();
    if (!authorizationId) {
      return {
        ok: false,
        error: "missing_authorization_id",
        message: "Missing authorization_id in OAuth consent request.",
      };
    }

    return {
      ok: true,
      route: {
        kind: "consent",
        authorizationId,
      },
    };
  }

  return {
    ok: true,
    route: {
      kind: "home",
    },
  };
}

export function buildRedirectTo(currentUrl: string, authorizationId?: string): string {
  const url = new URL(currentUrl);
  if (authorizationId) {
    url.searchParams.set("authorization_id", authorizationId);
  } else {
    url.searchParams.delete("authorization_id");
  }
  return url.toString();
}
