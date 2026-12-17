import { HttpClient, HttpErrorResponse, HttpHeaders, HttpParams } from '@angular/common/http';
import { computed, inject, Injectable, signal } from '@angular/core';
import { Router } from '@angular/router';
import {
  catchError,
  defer,
  finalize,
  firstValueFrom,
  from,
  map,
  Observable,
  of,
  shareReplay,
  switchMap,
  tap,
  throwError,
} from 'rxjs';

import { API_ENDPOINTS } from '@/core/config/api-endpoints';
import { AppConfigService } from '@/core/config/app-config.service';
import { AuthResponse, LoginPayload, RegisterPayload } from '@/core/models/auth.model';
import { User } from '@/core/models/user.model';

const SESSION_STORAGE_KEY = 'kobapay.session';
const SPRING_ROLE_PREFIX = 'ROLE_';
/** Public Keycloak client of the front-end (no secret): sent with every login, refresh and logout request. */
const KEYCLOAK_CLIENT_ID = 'kobapay-web';
/** The access token is renewed when it expires in less than this delay (leaves time for requests in flight). */
const TOKEN_REFRESH_MARGIN_MS = 60_000;

/**
 * Name of the cross-tab lock (Web Locks API) held while a refresh token is exchanged. Keycloak rotates the refresh
 * token (single use): two tabs exchanging the same one would get the second refused and the session revoked.
 */
const REFRESH_LOCK_NAME = 'kobapay.token-refresh';

/** Interval between two background checks of the access token validity. */
const PROACTIVE_REFRESH_INTERVAL_MS = 30_000;

/** Token response of the Keycloak token endpoint (snake_case, as defined by OAuth 2.0). */
interface KeycloakTokenResponse {
  access_token: unknown;
  refresh_token: unknown;
  token_type: unknown;
  expires_in: unknown;
}

/** Session credentials, without the user profile (Keycloak does not return it). */
type SessionTokens = Omit<AuthResponse, 'user'>;

/** Normalizes a backend role name: "ROLE_ADMIN", "admin" and "ADMIN" all become "ADMIN". */
function normalizeRoleName(rawRole: unknown): string {
  return typeof rawRole === 'string'
    ? rawRole.trim().toUpperCase().replace(SPRING_ROLE_PREFIX, '')
    : '';
}

/** Reads the admin flag from either a `role` string or a `roles` array. */
function hasAdminRole(user: (User & { roles?: unknown }) | null | undefined): boolean {
  if (!user) return false;
  const rawRoles = [user.role, ...(Array.isArray(user.roles) ? user.roles : [])];
  return rawRoles.some((rawRole) => normalizeRoleName(rawRole) === 'ADMIN');
}

/** Converts a Keycloak token response to session credentials, and rejects a malformed answer. */
function toSessionTokens(response: KeycloakTokenResponse): SessionTokens {
  if (
    response === null ||
    typeof response !== 'object' ||
    typeof response.access_token !== 'string' ||
    typeof response.refresh_token !== 'string' ||
    typeof response.token_type !== 'string' ||
    typeof response.expires_in !== 'number' ||
    !(response.expires_in > 0)
  ) {
    throw new Error('Keycloak returned an invalid token response.');
  }
  return {
    accessToken: response.access_token,
    refreshToken: response.refresh_token,
    tokenType: response.token_type,
    expiresIn: response.expires_in,
    expiresAt: Date.now() + response.expires_in * 1000,
  };
}

/** Holds the authenticated session and exposes it as signals. */
@Injectable({ providedIn: 'root' })
export class AuthService {
  private readonly http = inject(HttpClient);
  private readonly router = inject(Router);
  private readonly appConfig = inject(AppConfigService);

  private readonly session = signal<AuthResponse | null>(this.restoreSession());
  /** The refresh request in progress, shared so that parallel API calls never refresh twice. */
  private refreshInFlight$: Observable<string> | null = null;
  /** One backend check per access token; concurrent route guards share the same request. */
  private sessionValidation$: Observable<boolean> | null = null;
  private validatedAccessToken: string | null = null;
  /** ID of the interval that proactively refreshes the access token in the background. */
  private proactiveRefreshInterval: ReturnType<typeof setInterval> | null = null;
  private initialized = false;

  readonly currentUser = computed<User | null>(() => this.session()?.user ?? null);
  readonly accessToken = computed<string | null>(() => this.session()?.accessToken ?? null);
  readonly isAuthenticated = computed(() => this.session() !== null);
  readonly isAdmin = computed(() => hasAdminRole(this.session()?.user));
  /**
   * `true` when the refresh token was rejected by Keycloak (expired / revoked / already used).
   * The stale local session is cleared and the user is sent back to login.
   */
  readonly refreshFailed = computed(() => this._refreshFailed());
  private readonly _refreshFailed = signal(false);

  /**
   * Authenticates the user with Keycloak (password grant), then loads the profile.
   * @param shouldRemember keep the session after the browser is closed (localStorage) or not (sessionStorage).
   */
  login(payload: LoginPayload, shouldRemember: boolean): Observable<AuthResponse> {
    // Previous call, through User Wallet Service:
    // return this.http
    //   .post<AuthResponse>(API_ENDPOINTS.auth.login, payload)
    //   .pipe(tap((response) => this.startSession(response, shouldRemember)));
    const passwordGrant = new HttpParams()
      .set('client_id', KEYCLOAK_CLIENT_ID)
      .set('grant_type', 'password')
      .set('username', payload.identifier)
      .set('password', payload.password);

    return this.requestTokens(API_ENDPOINTS.auth.login, passwordGrant).pipe(
      // Keycloak only returns tokens: the profile (role, wallet...) comes from the API.
      switchMap((tokens) =>
        this.http
          .get<User>(API_ENDPOINTS.auth.me, {
            headers: new HttpHeaders({ Authorization: `Bearer ${tokens.accessToken}` }),
          })
          .pipe(map((user): AuthResponse => ({ ...tokens, user }))),
      ),
      tap((response) => this.startSession(response, shouldRemember)),
    );
  }

  /**
   * Called once at startup. Resumes the background renewal of a session restored from the storage (an expired
   * token is renewed right away, without blocking the first screen) and keeps the tabs in sync: a token renewed
   * or a logout done in another tab is picked up here, so a stale refresh token is never replayed.
   */
  initialize(): void {
    if (this.initialized) return;
    this.initialized = true;

    window.addEventListener('storage', (event) => this.onStorageChange(event));
    document.addEventListener('visibilitychange', () => {
      // Timers are throttled in background tabs: check again as soon as the user comes back.
      if (document.visibilityState === 'visible') this.refreshInBackgroundIfNeeded();
    });

    if (this.session()) {
      this.startProactiveRefresh();
      this.refreshInBackgroundIfNeeded();
    }
  }

  /**
   * Creates a client account, then signs the new user in through the front-end client.
   * Emits `null` when the account was created but the automatic sign-in failed.
   */
  register(payload: RegisterPayload): Observable<AuthResponse | null> {
    return this.http
      .post<unknown>(API_ENDPOINTS.auth.register, payload)
      .pipe(
        switchMap(() =>
          this.login({ identifier: payload.email, password: payload.password }, false).pipe(
            catchError(() => of(null)),
          ),
        ),
      );
  }

  /**
   * Starts a background interval that proactively renews the access token before it
   * expires, so the user is never suddenly disconnected by an expired token.
   * The call is fire-and-forget: it never blocks the UI.
   */
  private startProactiveRefresh(): void {
    this.stopProactiveRefresh();
    this.proactiveRefreshInterval = setInterval(() => {
      if (!this.session()) {
        this.stopProactiveRefresh();
        return;
      }
      this.refreshInBackgroundIfNeeded();
    }, PROACTIVE_REFRESH_INTERVAL_MS);
  }

  /** Fire-and-forget renewal when the access token is expired or about to be. Never signs the user out. */
  private refreshInBackgroundIfNeeded(): void {
    const session = this.session();
    if (!session || (session.expiresAt ?? 0) > Date.now() + TOKEN_REFRESH_MARGIN_MS) return;
    this.refreshAccessToken().subscribe({
      error: () => {
        // refreshAccessToken already flagged `refreshFailed` on 400/401: the user stays on the app.
      },
    });
  }

  private stopProactiveRefresh(): void {
    if (this.proactiveRefreshInterval !== null) {
      clearInterval(this.proactiveRefreshInterval);
      this.proactiveRefreshInterval = null;
    }
  }

  /**
   * Ends the Keycloak session (through the gateway), then the local one.
   * The user is signed out locally even if Keycloak cannot be reached: the request is best effort.
   */
  logout(): void {
    const refreshToken = this.session()?.refreshToken;
    this.clearSession();
    void this.router.navigate(['/login']);
    if (!refreshToken) return;

    const logoutRequest = new HttpParams()
      .set('client_id', KEYCLOAK_CLIENT_ID)
      .set('refresh_token', refreshToken);
    this.http
      .post(`${this.appConfig.gatewayUrl}${API_ENDPOINTS.auth.logout}`, logoutRequest)
      .pipe(catchError(() => of(null)))
      .subscribe();
  }

  /**
   * Returns an access token that is still valid for at least the refresh margin:
   * the current one, or a new one obtained with the refresh token.
   * Emits `null` when nobody is signed in.
   */
  getValidAccessToken(): Observable<string | null> {
    const session = this.session();
    if (!session) return of(null);

    const expiresAt = session.expiresAt ?? 0;
    if (expiresAt > Date.now() + TOKEN_REFRESH_MARGIN_MS) return of(session.accessToken);

    return this.refreshAccessToken(session.accessToken).pipe(
      // On transient refresh failures, let the API decide whether the existing access token still works.
      catchError(() => of(session.accessToken)),
    );
  }

  /**
   * Confirms that a restored browser session still belongs to a profile known by the backend.
   * A removed/recreated Keycloak realm invalidates the JWT (401); a deleted wallet-service database
   * removes the profile (404). In either case the local credentials are stale and must not pass guards.
   */
  validateSession(): Observable<boolean> {
    const session = this.session();
    if (!session) return of(false);
    if (this.validatedAccessToken === session.accessToken) return of(true);
    if (this.sessionValidation$) return this.sessionValidation$;

    const validation$ = this.getValidAccessToken().pipe(
      switchMap((accessToken) => {
        if (!accessToken) return of(false);
        return this.http
          .get<User>(API_ENDPOINTS.auth.me, {
            headers: new HttpHeaders({ Authorization: `Bearer ${accessToken}` }),
          })
          .pipe(
            map((user) => {
              const currentSession = this.session();
              if (!currentSession || (currentSession.user && currentSession.user.id !== user.id)) {
                return false;
              }
              this.session.set({ ...currentSession, user });
              this.validatedAccessToken = currentSession.accessToken;
              return true;
            }),
          );
      }),
      catchError((error: unknown) => {
        if (
          error instanceof HttpErrorResponse &&
          (error.status === 401 || error.status === 403 || error.status === 404)
        ) {
          this.clearSession();
          return of(false);
        }
        return throwError(() => error);
      }),
      finalize(() => {
        this.sessionValidation$ = null;
      }),
      shareReplay({ bufferSize: 1, refCount: false }),
    );
    this.sessionValidation$ = validation$;
    return validation$;
  }

  /**
   * Exchanges the refresh token for a new access token and a new refresh token (Keycloak rotates it),
   * and stores both. A refresh token rejected by Keycloak invalidates the local session.
   *
   * @param staleAccessToken the access token the caller found invalid or refused. If another tab already
   *   replaced it, the tokens of that tab are used and no second exchange is made.
   */
  refreshAccessToken(
    staleAccessToken: string | undefined = this.session()?.accessToken,
  ): Observable<string> {
    if (this.refreshInFlight$) return this.refreshInFlight$;
    if (!this.session())
      return throwError(() => new Error('Cannot refresh without an active session.'));

    const refreshRequest$ = defer(() => from(this.refreshExclusively(staleAccessToken))).pipe(
      finalize(() => {
        this.refreshInFlight$ = null;
      }),
      shareReplay({ bufferSize: 1, refCount: false }),
    );
    this.refreshInFlight$ = refreshRequest$;
    return refreshRequest$;
  }

  /** Runs one refresh while holding the cross-tab lock (when the browser offers it). */
  private refreshExclusively(staleAccessToken: string | undefined): Promise<string> {
    const refresh = () => firstValueFrom(this.refreshOnce(staleAccessToken));
    const locks: LockManager | undefined =
      typeof navigator === 'undefined' ? undefined : navigator.locks;
    return locks ? locks.request(REFRESH_LOCK_NAME, refresh) : refresh();
  }

  private refreshOnce(staleAccessToken: string | undefined): Observable<string> {
    // Another tab may have renewed the tokens while this one waited for the lock: its refresh token is the
    // only valid one now, the one in memory has already been used.
    this.adoptStoredSession(this.readStoredSession());

    const session = this.session();
    if (!session) return throwError(() => new Error('Cannot refresh without an active session.'));

    const alreadyRenewed =
      session.accessToken !== staleAccessToken &&
      (session.expiresAt ?? 0) > Date.now() + TOKEN_REFRESH_MARGIN_MS;
    if (alreadyRenewed) return of(session.accessToken);

    const refreshGrant = new HttpParams()
      .set('client_id', KEYCLOAK_CLIENT_ID)
      .set('grant_type', 'refresh_token')
      .set('refresh_token', session.refreshToken);

    return this.requestTokens(API_ENDPOINTS.auth.refresh, refreshGrant).pipe(
      map((tokens): AuthResponse => ({ ...tokens, user: session.user })),
      tap((renewedSession) => {
        this._refreshFailed.set(false);
        this.updateStoredSession(renewedSession);
      }),
      map((renewedSession) => renewedSession.accessToken),
      catchError((error: unknown) => {
        // 400 / 401: the refresh token is expired, revoked or already used.
        if (error instanceof HttpErrorResponse && (error.status === 400 || error.status === 401)) {
          this._refreshFailed.set(true);
          this.invalidateSession();
        }
        return throwError(() => error);
      }),
    );
  }

  /** Default landing route of the signed-in user, depending on the role. */
  homeRoute(): string {
    return this.isAdmin() ? '/admin' : '/wallet';
  }

  private startSession(response: AuthResponse, shouldRemember: boolean): void {
    const session = this.withExpiry(response);
    this.session.set(session);
    this.validatedAccessToken = session.accessToken;
    const targetStorage = shouldRemember ? localStorage : sessionStorage;
    targetStorage.setItem(SESSION_STORAGE_KEY, JSON.stringify(session));
    this.startProactiveRefresh();
  }

  /** Replaces the tokens of the current session, in the storage that already holds it. */
  private updateStoredSession(response: AuthResponse): void {
    const session = this.withExpiry(response);
    this.session.set(session);
    const targetStorage = localStorage.getItem(SESSION_STORAGE_KEY) ? localStorage : sessionStorage;
    targetStorage.setItem(SESSION_STORAGE_KEY, JSON.stringify(session));
  }

  /** Adds the expiry moment when the response only carries a lifetime (e.g. a stored session). */
  private withExpiry(response: AuthResponse): AuthResponse {
    return { ...response, expiresAt: response.expiresAt ?? Date.now() + response.expiresIn * 1000 };
  }

  private clearSession(): void {
    this.stopProactiveRefresh();
    this.session.set(null);
    this.validatedAccessToken = null;
    localStorage.removeItem(SESSION_STORAGE_KEY);
    sessionStorage.removeItem(SESSION_STORAGE_KEY);
  }

  /** Clears invalid credentials and immediately leaves any protected screen. */
  invalidateSession(): void {
    this.clearSession();
    void this.router.navigate(['/login']);
  }

  /** Posts a grant to the Keycloak token endpoint, reached through the gateway. */
  private requestTokens(endpoint: string, grant: HttpParams): Observable<SessionTokens> {
    return this.http
      .post<KeycloakTokenResponse>(`${this.appConfig.gatewayUrl}${endpoint}`, grant)
      .pipe(map(toSessionTokens));
  }

  private restoreSession(): AuthResponse | null {
    return this.parseSession(this.readStoredSession());
  }

  private readStoredSession(): string | null {
    return localStorage.getItem(SESSION_STORAGE_KEY) ?? sessionStorage.getItem(SESSION_STORAGE_KEY);
  }

  private parseSession(rawSession: string | null): AuthResponse | null {
    if (!rawSession) return null;
    try {
      const parsedSession = JSON.parse(rawSession) as AuthResponse;
      // A session saved without expiry is treated as expired: its token is refreshed on first use.
      return { ...parsedSession, expiresAt: parsedSession.expiresAt ?? 0 };
    } catch {
      return null; // corrupted storage: behave as signed out
    }
  }

  /** Takes the tokens stored by another tab when they are newer than the ones in memory. */
  private adoptStoredSession(rawSession: string | null): void {
    const current = this.session();
    const stored = this.parseSession(rawSession);
    if (!current || !stored || stored.accessToken === current.accessToken) return;
    if ((stored.expiresAt ?? 0) >= (current.expiresAt ?? 0)) this.session.set(stored);
  }

  private onStorageChange(event: StorageEvent): void {
    // Only a session kept in localStorage is shared between tabs; a sessionStorage one belongs to this tab.
    if (event.storageArea !== localStorage || event.key !== SESSION_STORAGE_KEY) return;
    if (sessionStorage.getItem(SESSION_STORAGE_KEY)) return;

    if (event.newValue === null) {
      // The user clicked "Se déconnecter" in another tab.
      if (!this.session()) return;
      this.stopProactiveRefresh();
      this.session.set(null);
      void this.router.navigate(['/login']);
      return;
    }
    this.adoptStoredSession(event.newValue);
  }
}
