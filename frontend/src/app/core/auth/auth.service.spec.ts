import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { AuthService } from '@/core/auth/auth.service';
import { API_ENDPOINTS } from '@/core/config/api-endpoints';
import { AppConfigService } from '@/core/config/app-config.service';
import { AuthResponse } from '@/core/models/auth.model';
import { User } from '@/core/models/user.model';

const USER: User = {
  id: 8,
  firstName: 'Awa',
  lastName: 'Kone',
  email: 'awa@example.com',
  phoneNumber: '+2250712345678',
  role: 'USER',
  createdAt: '2026-01-01T00:00:00Z',
  walletId: 12,
};

function storedSession(): AuthResponse {
  return {
    accessToken: 'stale-access-token',
    refreshToken: 'stale-refresh-token',
    tokenType: 'Bearer',
    expiresIn: 300,
    expiresAt: Date.now() + 120_000,
    user: USER,
  };
}

describe('AuthService restored session', () => {
  let service: AuthService;
  let http: HttpTestingController;
  let navigate: ReturnType<typeof vi.fn>;

  beforeEach(() => {
    localStorage.clear();
    sessionStorage.clear();
    localStorage.setItem('kobapay.session', JSON.stringify(storedSession()));
    navigate = vi.fn();

    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: AppConfigService, useValue: { gatewayUrl: 'http://localhost:8000' } },
        { provide: Router, useValue: { navigate } },
      ],
    });
    service = TestBed.inject(AuthService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    http.verify();
    localStorage.clear();
    sessionStorage.clear();
  });

  it('clears a restored session rejected by the backend', () => {
    let authenticated: boolean | undefined;
    service.validateSession().subscribe((valid) => (authenticated = valid));

    const request = http.expectOne(API_ENDPOINTS.auth.me);
    expect(request.request.method).toBe('GET');
    expect(request.request.headers.get('Authorization')).toBe('Bearer stale-access-token');
    request.flush(null, { status: 401, statusText: 'Unauthorized' });

    expect(authenticated).toBe(false);
    expect(service.isAuthenticated()).toBe(false);
    expect(localStorage.getItem('kobapay.session')).toBeNull();
  });

  it('clears a restored session when its user profile no longer exists', () => {
    let authenticated: boolean | undefined;
    service.validateSession().subscribe((valid) => (authenticated = valid));

    http
      .expectOne(API_ENDPOINTS.auth.me)
      .flush(null, { status: 404, statusText: 'Not Found' });

    expect(authenticated).toBe(false);
    expect(service.isAuthenticated()).toBe(false);
    expect(localStorage.getItem('kobapay.session')).toBeNull();
  });

  it('keeps a restored session when the backend confirms its profile', () => {
    let authenticated: boolean | undefined;
    service.validateSession().subscribe((valid) => (authenticated = valid));

    http.expectOne(API_ENDPOINTS.auth.me).flush(USER);

    expect(authenticated).toBe(true);
    expect(service.isAuthenticated()).toBe(true);
    expect(service.currentUser()).toEqual(USER);
  });

  it('clears the session and redirects when Keycloak rejects the refresh token', async () => {
    let failed = false;
    service.refreshAccessToken().subscribe({ error: () => (failed = true) });

    http
      .expectOne('http://localhost:8000/identity-service/token')
      .flush(null, { status: 401, statusText: 'Unauthorized' });

    await vi.waitFor(() => expect(failed).toBe(true));
    expect(failed).toBe(true);
    expect(service.isAuthenticated()).toBe(false);
    expect(localStorage.getItem('kobapay.session')).toBeNull();
    expect(navigate).toHaveBeenCalledWith(['/login']);
  });
});