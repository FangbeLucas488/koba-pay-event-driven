import { HttpErrorResponse, HttpInterceptorFn, HttpRequest } from '@angular/common/http';
import { inject } from '@angular/core';
import { catchError, switchMap, throwError } from 'rxjs';

import { API_ENDPOINTS } from '@/core/config/api-endpoints';
import { AuthService } from '@/core/auth/auth.service';

// The token endpoint serves both login and refresh, so it must never wait for (or trigger) a refresh itself.
// Logout is public too: the refresh token is its credential, and it must work with an expired access token.
const PUBLIC_ENDPOINTS: readonly string[] = [
  API_ENDPOINTS.auth.login,
  API_ENDPOINTS.auth.register,
  API_ENDPOINTS.auth.logout,
];

function withBearerToken(request: HttpRequest<unknown>, accessToken: string): HttpRequest<unknown> {
  return request.clone({ setHeaders: { Authorization: `Bearer ${accessToken}` } });
}

/**
 * Attaches a valid bearer token to every private request.
 * - If the access token expires within the refresh margin, it is renewed first.
 * - If the API still answers 401, the token is renewed once and the request is replayed.
 * - If Keycloak rejects the refresh token or the retry is still unauthorized, the local session is cleared.
 */
export const authInterceptor: HttpInterceptorFn = (request, next) => {
  const authService = inject(AuthService);
  const isPublicEndpoint = PUBLIC_ENDPOINTS.some((endpoint) => request.url.endsWith(endpoint));
  if (isPublicEndpoint) return next(request);

  return authService.getValidAccessToken().pipe(
    switchMap((accessToken) => {
      const authorizedRequest = accessToken ? withBearerToken(request, accessToken) : request;

      return next(authorizedRequest).pipe(
        catchError((error: unknown) => {
          if (!(error instanceof HttpErrorResponse) || error.status !== 401 || !accessToken) {
            return throwError(() => error);
          }

          return authService.refreshAccessToken(accessToken).pipe(
            // The renewal failed: AuthService already handled the session, report the original 401.
            catchError(() => throwError(() => error)),
            switchMap((renewedToken) =>
              next(withBearerToken(request, renewedToken)).pipe(
                catchError((retryError: unknown) => {
                  if (retryError instanceof HttpErrorResponse && retryError.status === 401) {
                    authService.invalidateSession();
                  }
                  return throwError(() => retryError);
                }),
              ),
            ),
          );
        }),
      );
    }),
  );
};
