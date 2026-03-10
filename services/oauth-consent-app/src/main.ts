import { createClient, type Session } from "@supabase/supabase-js";
import "./styles.css";
import {
  buildConsentScreen,
  classifyAuthorizationResponse,
  parseAuthorizationId,
  type OAuthAuthorizationDetailsLike,
  type OAuthRedirectLike,
} from "./lib/consent-model";

const setupErrorMessage =
  "Missing VITE_SUPABASE_URL or VITE_SUPABASE_ANON_KEY. Configure the consent app before using OAuth authorization.";

const defaultSupabaseUrl = "https://helavgrvwipmdvyejfom.supabase.co";
const defaultSupabaseAnonKey = "sb_publishable_KbEcBIXJV2oJerpcSdL8Xg_ec10R9p-";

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
  const parsed = parseAuthorizationId(window.location.search);
  if (!parsed.ok) {
    renderShell("Invalid consent request", `<p class="state-copy">${parsed.message}</p>`);
    return;
  }

  renderLoading();

  const {
    data: { session },
    error: sessionError,
  } = await supabase.auth.getSession();

  if (sessionError) {
    renderError("Failed to read current session.", sessionError.message, parsed.authorizationId);
    return;
  }

  if (!session?.access_token) {
    renderSignIn(supabase, parsed.authorizationId);
    return;
  }

  await loadAuthorization(supabase, parsed.authorizationId, session);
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

function renderSignIn(
  supabase: ReturnType<typeof createClient>,
  authorizationId: string,
) {
  const screen = buildConsentScreen({
    authorizationId,
    sessionStatus: "signed_out",
  });

  renderShell(
    screen.title,
    `
      <p class="state-copy">${screen.description}</p>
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
        <button class="primary-button" type="submit">Send magic link</button>
        <p id="sign-in-feedback" class="feedback"></p>
      </form>
    `,
  );

  const form = document.querySelector<HTMLFormElement>("#sign-in-form");
  const feedback = document.querySelector<HTMLElement>("#sign-in-feedback");
  if (!form || !feedback) {
    return;
  }

  form.addEventListener("submit", async (event) => {
    event.preventDefault();
    const formData = new FormData(form);
    const email = String(formData.get("email") ?? "").trim();
    if (!email) {
      feedback.textContent = "Enter the email address for your Sensact account.";
      return;
    }

    feedback.textContent = "Sending magic link...";

    const redirectUrl = new URL(window.location.href);
    redirectUrl.searchParams.set("authorization_id", authorizationId);

    const { error } = await supabase.auth.signInWithOtp({
      email,
      options: {
        emailRedirectTo: redirectUrl.toString(),
      },
    });

    if (error) {
      feedback.textContent = error.message;
      return;
    }

    feedback.textContent =
      "Magic link sent. Open it in this browser to continue the MCP authorization.";
    form.reset();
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
    : "";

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
            <p class="brand-caption">OAuth 2.1 consent for remote MCP clients</p>
          </div>
        </div>
        <h1>${escapeHtml(title)}</h1>
        ${body}
      </div>
    </section>
  `;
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
