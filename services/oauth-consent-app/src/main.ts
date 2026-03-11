import { createClient, type Session } from "@supabase/supabase-js";
import "./styles.css";
import { buildRedirectTo, parseAppRoute } from "./lib/auth-route";
import {
  buildConsentScreen,
  classifyAuthorizationResponse,
  type OAuthAuthorizationDetailsLike,
  type OAuthRedirectLike,
} from "./lib/consent-model";

const setupErrorMessage =
  "Missing VITE_SUPABASE_URL or VITE_SUPABASE_ANON_KEY. Configure the consent app before using OAuth authorization.";

const defaultSupabaseUrl = "https://helavgrvwipmdvyejfom.supabase.co";
const defaultSupabaseAnonKey = "sb_publishable_KbEcBIXJV2oJerpcSdL8Xg_ec10R9p-";
const googleWordmark = `
  <svg aria-hidden="true" viewBox="0 0 20 20" class="provider-icon">
    <path fill="#EA4335" d="M10.23 8.182v3.907h5.43c-.24 1.257-.96 2.322-2.04 3.036l3.298 2.56c1.92-1.77 3.029-4.374 3.029-7.467 0-.714-.065-1.4-.185-2.036h-9.532Z"/>
    <path fill="#34A853" d="M4.56 11.903 3.815 12.47l-2.638 2.055A9.968 9.968 0 0 0 10 20c2.73 0 5.018-.9 6.691-2.435l-3.298-2.56c-.908.611-2.073.98-3.393.98-2.625 0-4.85-1.77-5.646-4.156l-.794.074Z"/>
    <path fill="#4A90E2" d="M1.177 5.475A10 10 0 0 0 0 10c0 1.62.388 3.152 1.177 4.525 0 0 3.383-2.622 3.383-2.622A5.983 5.983 0 0 1 4.236 10c0-.662.114-1.304.324-1.903L1.177 5.475Z"/>
    <path fill="#FBBC05" d="M10 3.977c1.44 0 2.732.496 3.75 1.469l2.815-2.815C14.998 1.177 12.71 0 10 0A9.968 9.968 0 0 0 1.177 5.475l3.383 2.622C5.355 5.711 7.38 3.977 10 3.977Z"/>
  </svg>
`;

const app = document.querySelector<HTMLElement>("#app");

if (!app) {
  throw new Error("Missing #app container.");
}

const supabaseUrl =
  (import.meta.env.VITE_SUPABASE_URL as string | undefined) ?? defaultSupabaseUrl;
const supabaseAnonKey =
  (import.meta.env.VITE_SUPABASE_ANON_KEY as string | undefined) ?? defaultSupabaseAnonKey;

if (!supabaseUrl || !supabaseAnonKey) {
  renderShell(
    "Environment setup required",
    `<p class="state-copy">${setupErrorMessage}</p>`,
  );
} else {
  const supabase = createClient(supabaseUrl, supabaseAnonKey, {
    auth: {
      autoRefreshToken: true,
      persistSession: true,
      detectSessionInUrl: true,
    },
  });

  void bootstrap(supabase);
}

async function bootstrap(supabase: ReturnType<typeof createClient>) {
  const parsedRoute = parseAppRoute(window.location.pathname, window.location.search);
  if (!parsedRoute.ok) {
    renderShell("Invalid consent request", `<p class="state-copy">${parsedRoute.message}</p>`);
    return;
  }

  renderLoading();

  const {
    data: { session },
    error: sessionError,
  } = await supabase.auth.getSession();

  if (sessionError) {
    renderError(
      "Failed to read current session.",
      sessionError.message,
      parsedRoute.route.kind === "consent" ? parsedRoute.route.authorizationId : undefined,
    );
    return;
  }

  if (parsedRoute.route.kind === "home") {
    if (session?.access_token) {
      renderSignedInHome(supabase, session);
      return;
    }

    renderAuthEntry(supabase, {
      title: "Sign in to Sensact",
      description:
        "Authenticate once to manage your device inventory, approve MCP clients, and keep capability access tied to a single Sensact account.",
      authorizationId: null,
      mode: "home",
    });
    return;
  }

  if (!session?.access_token) {
    renderAuthEntry(supabase, {
      title: "Sign in to continue",
      description:
        "Use the same Sensact account that owns the devices you want this MCP client to access.",
      authorizationId: parsedRoute.route.authorizationId,
      mode: "consent",
    });
    return;
  }

  await loadAuthorization(supabase, parsedRoute.route.authorizationId, session);
}

async function loadAuthorization(
  supabase: ReturnType<typeof createClient>,
  authorizationId: string,
  session: Session,
) {
  renderLoading("Checking authorization request...");

  const { data, error } = await supabase.auth.oauth.getAuthorizationDetails(authorizationId);
  if (error || !data) {
    renderError(
      "Unable to load authorization details.",
      error?.message ?? "Supabase returned an empty response.",
      authorizationId,
      session.user.email ?? null,
    );
    return;
  }

  const classified = classifyAuthorizationResponse(
    data as OAuthAuthorizationDetailsLike | OAuthRedirectLike,
  );

  if (classified.kind === "redirect") {
    window.location.assign(classified.redirectUrl);
    return;
  }

  renderConsent(supabase, buildConsentScreen({
    authorizationId,
    sessionStatus: "signed_in",
    authorization: classified,
  }));
}

function renderLoading(label = "Preparing authorization...") {
  renderShell(
    "Preparing authorization",
    `
      <div class="loading-stack">
        <div class="loading-ring" aria-hidden="true"></div>
        <p class="state-copy">${label}</p>
      </div>
    `,
  );
}

function renderAuthEntry(
  supabase: ReturnType<typeof createClient>,
  input: {
    title: string;
    description: string;
    authorizationId: string | null;
    mode: "home" | "consent";
  },
) {
  const storyCards =
    input.mode === "home"
      ? `
        <div class="feature-card">
          <p class="feature-kicker">One account</p>
          <h2>Keep web auth, MCP consent, and device ownership aligned.</h2>
          <p>Use the same Sensact identity across Android device registration, browser auth, and remote MCP approvals.</p>
        </div>
        <div class="feature-card">
          <p class="feature-kicker">Google ready</p>
          <h2>Use Google for the fast path.</h2>
          <p>Google sign-in drops you straight back into Sensact with your existing Supabase session intact.</p>
        </div>
        <div class="feature-card">
          <p class="feature-kicker">Fallback</p>
          <h2>Magic link stays available.</h2>
          <p>If Google is blocked for the current environment, you can still authenticate with a passwordless email link.</p>
        </div>
      `
      : `
        <div class="feature-card feature-card-compact">
          <p class="feature-kicker">Pending request</p>
          <h2>This browser is about to approve an MCP client.</h2>
          <p>After sign-in, Sensact will resume the current authorization request and show the exact device scopes being granted.</p>
        </div>
      `;

  renderShell(
    input.title,
    `
      <p class="subtitle">${escapeHtml(input.description)}</p>
      <section class="auth-layout">
        <div class="story-stack">
          ${storyCards}
        </div>
        <div class="auth-panel">
          <p class="panel-label">Authentication</p>
          <p class="panel-footnote">Use Google for the fastest sign-in or request a passwordless magic link.</p>
          <button id="google-sign-in" class="provider-button" type="button">
            ${googleWordmark}
            <span>Continue with Google</span>
          </button>
          <div class="auth-divider"><span>or use email</span></div>
          <form id="sign-in-form" class="auth-form">
            <label class="field">
              <span>Email address</span>
              <input
                id="email"
                name="email"
                type="email"
                autocomplete="email"
                placeholder="name@example.com"
                required
              />
            </label>
            <button class="primary-button auth-submit" type="submit">Send magic link</button>
          </form>
          <p class="feedback" id="auth-feedback"></p>
        </div>
      </section>
    `,
  );

  const form = document.querySelector<HTMLFormElement>("#sign-in-form");
  const googleButton = document.querySelector<HTMLButtonElement>("#google-sign-in");
  const feedback = document.querySelector<HTMLElement>("#auth-feedback");

  if (!form || !googleButton || !feedback) {
    return;
  }

  googleButton.addEventListener("click", async () => {
    googleButton.disabled = true;
    form.querySelectorAll("button, input").forEach((element) => {
      (element as HTMLButtonElement | HTMLInputElement).disabled = true;
    });
    feedback.textContent = "Redirecting to Google…";

    const { error } = await supabase.auth.signInWithOAuth({
      provider: "google",
      options: {
        redirectTo: buildRedirectTo(window.location.href, input.authorizationId ?? undefined),
        queryParams: {
          prompt: "select_account",
        },
      },
    });

    if (error) {
      googleButton.disabled = false;
      form.querySelectorAll("button, input").forEach((element) => {
        (element as HTMLButtonElement | HTMLInputElement).disabled = false;
      });
      feedback.textContent = error.message;
    }
  });

  form.addEventListener("submit", async (event) => {
    event.preventDefault();

    const formData = new FormData(form);
    const email = String(formData.get("email") ?? "").trim();
    if (!email) {
      feedback.textContent = "Enter the email address for your Sensact account.";
      return;
    }

    feedback.textContent = "Sending magic link…";
    googleButton.disabled = true;
    form.querySelectorAll("button, input").forEach((element) => {
      (element as HTMLButtonElement | HTMLInputElement).disabled = true;
    });

    const { error } = await supabase.auth.signInWithOtp({
      email,
      options: {
        emailRedirectTo: buildRedirectTo(window.location.href, input.authorizationId ?? undefined),
      },
    });

    if (error) {
      googleButton.disabled = false;
      form.querySelectorAll("button, input").forEach((element) => {
        (element as HTMLButtonElement | HTMLInputElement).disabled = false;
      });
      feedback.textContent = error.message;
      return;
    }

    feedback.textContent =
      "Magic link sent. Open it in this browser to finish signing in to Sensact.";
    form.reset();
  });
}

function renderSignedInHome(
  supabase: ReturnType<typeof createClient>,
  session: Session,
) {
  const accountEmail = session.user.email ?? "Unknown account";
  const accountProvider = normalizeProviderName(
    session.user.app_metadata.provider ?? session.user.identities?.[0]?.provider ?? null,
  );
  const initials = accountEmail.slice(0, 1).toUpperCase();

  renderShell(
    "You're signed in",
    `
      <p class="subtitle">This browser already holds a Sensact session. Open an MCP authorization link to approve a client with this account.</p>
      <section class="auth-layout">
        <div class="story-stack">
          <div class="feature-card">
            <p class="feature-kicker">Active session</p>
            <div class="session-summary">
              <div class="session-avatar">${escapeHtml(initials)}</div>
              <div>
                <p class="session-email">${escapeHtml(accountEmail)}</p>
                <div class="session-pills">
                  <span class="session-pill">${escapeHtml(accountProvider)}</span>
                  <span class="session-pill">Supabase Auth</span>
                </div>
              </div>
            </div>
          </div>
          <div class="feature-card feature-card-compact">
            <p class="feature-kicker">What happens next</p>
            <h2>Consent links will resume automatically.</h2>
            <p>When Codex, Claude, or another MCP client opens a Sensact authorization link in this browser, the session is reused and the consent screen loads immediately.</p>
          </div>
        </div>
        <div class="auth-panel">
          <p class="panel-label">Session actions</p>
          <p class="panel-footnote">Stay signed in for future consent requests, or switch accounts before approving a new client.</p>
          <div class="callout">
            <p>Current site URL: ${escapeHtml(window.location.origin)}</p>
            <p>Production consent endpoint: <code>/oauth/consent</code></p>
          </div>
          <div class="button-row button-row-start">
            <button id="refresh-home" class="ghost-button" type="button">Refresh session</button>
            <button id="sign-out-home" class="primary-button" type="button">Sign out</button>
          </div>
          <p class="feedback" id="account-feedback"></p>
        </div>
      </section>
    `,
  );

  const refreshButton = document.querySelector<HTMLButtonElement>("#refresh-home");
  const signOutButton = document.querySelector<HTMLButtonElement>("#sign-out-home");
  const feedback = document.querySelector<HTMLElement>("#account-feedback");

  if (!refreshButton || !signOutButton || !feedback) {
    return;
  }

  refreshButton.addEventListener("click", () => {
    feedback.textContent = "Refreshing session…";
    window.location.reload();
  });

  signOutButton.addEventListener("click", async () => {
    refreshButton.disabled = true;
    signOutButton.disabled = true;
    feedback.textContent = "Signing out…";

    const { error } = await supabase.auth.signOut();
    if (error) {
      refreshButton.disabled = false;
      signOutButton.disabled = false;
      feedback.textContent = error.message;
      return;
    }

    window.location.assign("/");
  });
}

function renderConsent(
  supabase: ReturnType<typeof createClient>,
  screen: ReturnType<typeof buildConsentScreen>,
) {
  if (screen.kind !== "consent") {
    return;
  }

  renderShell(
    screen.title,
    `
      <p class="eyebrow">${screen.eyebrow}</p>
      <p class="subtitle">${screen.subtitle}</p>
      <section class="consent-grid">
        <div class="consent-panel">
          <p class="panel-label">Client</p>
          <p class="panel-value">${escapeHtml(screen.title.replace(/^Allow /, "").replace(/ to use your Sensact devices\?$/, ""))}</p>
          <p class="panel-footnote">Redirecting back to ${escapeHtml(screen.redirectHost)}</p>
        </div>
        <div class="consent-panel">
          <p class="panel-label">What this grants</p>
          <ul class="scope-list">
            ${screen.scopes.map((scope) => `<li>${escapeHtml(scope)}</li>`).join("")}
          </ul>
        </div>
      </section>
      <div class="callout">
        <p>All devices already signed in to this Sensact account become visible to this MCP client.</p>
        <p>High-risk capabilities can still be blocked at invocation time.</p>
      </div>
      <div class="button-row">
        <button id="deny" class="ghost-button" type="button">Deny</button>
        <button id="approve" class="primary-button" type="button">Allow access</button>
      </div>
      <div class="secondary-row">
        <button id="switch-account" class="text-button" type="button">Use another account</button>
      </div>
      <p id="consent-feedback" class="feedback"></p>
    `,
  );

  const approveButton = document.querySelector<HTMLButtonElement>("#approve");
  const denyButton = document.querySelector<HTMLButtonElement>("#deny");
  const switchAccountButton = document.querySelector<HTMLButtonElement>("#switch-account");
  const feedback = document.querySelector<HTMLElement>("#consent-feedback");

  if (!approveButton || !denyButton || !switchAccountButton || !feedback) {
    return;
  }

  const setPending = (pending: boolean, label: string) => {
    approveButton.disabled = pending;
    denyButton.disabled = pending;
    switchAccountButton.disabled = pending;
    feedback.textContent = label;
  };

  approveButton.addEventListener("click", async () => {
    setPending(true, "Approving authorization...");
    const { data, error } = await supabase.auth.oauth.approveAuthorization(screen.authorizationId, {
      skipBrowserRedirect: true,
    });

    if (error || !data?.redirect_url) {
      setPending(false, error?.message ?? "Supabase did not return a redirect URL.");
      return;
    }

    window.location.assign(data.redirect_url);
  });

  denyButton.addEventListener("click", async () => {
    setPending(true, "Denying authorization...");
    const { data, error } = await supabase.auth.oauth.denyAuthorization(screen.authorizationId, {
      skipBrowserRedirect: true,
    });

    if (error || !data?.redirect_url) {
      setPending(false, error?.message ?? "Supabase did not return a redirect URL.");
      return;
    }

    window.location.assign(data.redirect_url);
  });

  switchAccountButton.addEventListener("click", async () => {
    setPending(true, "Signing out...");
    await supabase.auth.signOut();
    window.location.reload();
  });
}

function renderError(
  title: string,
  details: string,
  authorizationId?: string,
  userEmail: string | null = null,
) {
  const accountLine = userEmail ? `<p class="subtitle">Signed in as ${escapeHtml(userEmail)}</p>` : "";
  const retryLink = authorizationId
    ? `<a class="inline-link" href="${escapeAttribute(`/oauth/consent?authorization_id=${authorizationId}`)}">Reload this authorization request</a>`
    : `<a class="inline-link" href="/">Return to Sensact sign-in</a>`;

  renderShell(
    title,
    `
      ${accountLine}
      <p class="state-copy">${escapeHtml(details)}</p>
      ${retryLink}
    `,
  );
}

function renderShell(title: string, body: string) {
  app.innerHTML = `
    <section class="page-shell">
      <div class="ambient ambient-a"></div>
      <div class="ambient ambient-b"></div>
      <div class="grid-lines"></div>
      <div class="card">
        <div class="brand-row">
          <span class="brand-mark">S</span>
          <div>
            <p class="brand-kicker">Sensact</p>
            <p class="brand-caption">OAuth 2.1 auth and consent for remote MCP clients</p>
          </div>
        </div>
        <h1>${escapeHtml(title)}</h1>
        ${body}
      </div>
    </section>
  `;
}

function normalizeProviderName(provider: string | null): string {
  if (!provider) {
    return "Unknown provider";
  }

  return provider
    .split("_")
    .map((part) => part.slice(0, 1).toUpperCase() + part.slice(1))
    .join(" ");
}

function escapeHtml(value: string): string {
  return value
    .replaceAll("&", "&amp;")
    .replaceAll("<", "&lt;")
    .replaceAll(">", "&gt;")
    .replaceAll("\"", "&quot;")
    .replaceAll("'", "&#39;");
}

function escapeAttribute(value: string): string {
  return escapeHtml(value);
}
