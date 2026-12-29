import {
  HttpErrorResponse,
  HttpXsrfTokenExtractor,
  provideHttpClient,
  withXsrfConfiguration,
} from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { UserProfile } from './api.models';
import { mapApiError, SessionService } from './session.service';

const ALICE: UserProfile = {
  handle: 'alice',
  displayName: 'Alice',
  balanceCents: 100000,
  demo: false,
};

describe('SessionService', () => {
  let service: SessionService;
  let httpMock: HttpTestingController;
  let xsrfToken: string | null;

  beforeEach(() => {
    xsrfToken = null;
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(
          withXsrfConfiguration({ cookieName: 'XSRF-TOKEN', headerName: 'X-XSRF-TOKEN' }),
        ),
        provideHttpClientTesting(),
        { provide: HttpXsrfTokenExtractor, useValue: { getToken: () => xsrfToken } },
      ],
    });
    service = TestBed.inject(SessionService);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    httpMock.verify();
  });

  it('deduplicates concurrent ensureLoaded calls and treats 401 as signed out', async () => {
    const first = service.ensureLoaded();
    const second = service.ensureLoaded();

    const req = httpMock.expectOne('/api/me');
    req.flush({ detail: 'Authentication required' }, { status: 401, statusText: 'Unauthorized' });

    expect(await first).toBeNull();
    expect(await second).toBeNull();
    expect(service.initialized()).toBe(true);
    expect(service.user()).toBeNull();
  });

  it('rethrows non-401 ensureLoaded errors without caching initialized state', async () => {
    const first = service.ensureLoaded();
    httpMock
      .expectOne('/api/me')
      .flush(null, { status: 500, statusText: 'Internal Server Error' });

    await expect(first).rejects.toBeInstanceOf(HttpErrorResponse);
    expect(service.initialized()).toBe(false);

    const retry = service.ensureLoaded();
    httpMock.expectOne('/api/me').flush(ALICE);
    expect(await retry).toEqual(ALICE);
    expect(service.initialized()).toBe(true);
  });

  it('fetches CSRF token before creating a demo session when cookie is missing', async () => {
    const promise = service.startDemoSession();

    const csrfReq = httpMock.expectOne('/api/csrf');
    xsrfToken = 'fresh-token';
    csrfReq.flush({ token: 'fresh-token', headerName: 'X-XSRF-TOKEN' });

    await Promise.resolve();
    await Promise.resolve();

    const demoReq = httpMock.expectOne('/api/demo-sessions');
    expect(demoReq.request.method).toBe('POST');
    expect(demoReq.request.headers.get('X-XSRF-TOKEN')).toBe('fresh-token');
    demoReq.flush({ ...ALICE, handle: 'demo_123', demo: true });

    const profile = await promise;
    expect(profile.demo).toBe(true);
    expect(service.isAuthenticated()).toBe(true);
    expect(service.busy()).toBe(false);
  });

  it('skips /api/csrf when XSRF-TOKEN cookie is already present', async () => {
    xsrfToken = 'existing-token';
    const promise = service.signIn({ handle: 'alice', password: 'correct-password' });

    await Promise.resolve();
    const signInReq = httpMock.expectOne('/api/session');
    expect(signInReq.request.headers.get('X-XSRF-TOKEN')).toBe('existing-token');
    signInReq.flush(ALICE);

    const profile = await promise;
    expect(profile.handle).toBe('alice');
    expect(service.user()).toEqual(ALICE);
  });

  it('clears local session state on signOut even if backend returns 401', async () => {
    service.user.set(ALICE);
    xsrfToken = 'existing-token';

    const promise = service.signOut();
    await Promise.resolve();
    const deleteReq = httpMock.expectOne('/api/session');
    expect(deleteReq.request.method).toBe('DELETE');
    deleteReq.flush(null, { status: 401, statusText: 'Unauthorized' });

    await promise;
    expect(service.user()).toBeNull();
    expect(service.initialized()).toBe(true);
    expect(service.busy()).toBe(false);
  });

  it('rethrows 500 on signOut while still clearing local session state and busy', async () => {
    service.user.set(ALICE);
    xsrfToken = 'existing-token';

    const promise = service.signOut();
    await Promise.resolve();
    httpMock
      .expectOne('/api/session')
      .flush(null, { status: 500, statusText: 'Internal Server Error' });

    await expect(promise).rejects.toBeInstanceOf(HttpErrorResponse);
    expect(service.user()).toBeNull();
    expect(service.initialized()).toBe(true);
    expect(service.busy()).toBe(false);
  });

  it('clears user on 401 refreshProfile but ignores stale 401 after a newer login', async () => {
    service.user.set(ALICE);
    const activeRefresh = service.refreshProfile();
    httpMock.expectOne('/api/me').flush(null, { status: 401, statusText: 'Unauthorized' });
    await expect(activeRefresh).rejects.toBeInstanceOf(HttpErrorResponse);
    expect(service.user()).toBeNull();
    expect(service.initialized()).toBe(true);

    const staleRefresh = service.refreshProfile();
    const staleReq = httpMock.expectOne('/api/me');
    xsrfToken = 'existing-token';
    const login = service.signIn({ handle: 'alice', password: 'correct-password' });
    await Promise.resolve();
    httpMock.expectOne('/api/session').flush(ALICE);
    await login;
    staleReq.flush(null, { status: 401, statusText: 'Unauthorized' });
    await expect(staleRefresh).rejects.toBeInstanceOf(HttpErrorResponse);
    expect(service.user()).toEqual(ALICE);
  });

  it('ignora a consulta inicial se o login terminou antes dela', async () => {
    const pending = service.ensureLoaded();
    const initial = httpMock.expectOne('/api/me');
    xsrfToken = 'existing-token';
    const login = service.signIn({ handle: 'alice', password: 'correct-password' });
    await Promise.resolve();
    httpMock.expectOne('/api/session').flush(ALICE);
    await login;
    initial.flush(null, { status: 401, statusText: 'Unauthorized' });
    expect(await pending).toEqual(ALICE);
    expect(service.user()).toEqual(ALICE);
  });

  it('ignora uma atualização de perfil que terminou depois da saída', async () => {
    service.user.set(ALICE);
    const pending = service.refreshProfile();
    const refresh = httpMock.expectOne('/api/me');
    xsrfToken = 'existing-token';
    const logout = service.signOut();
    await Promise.resolve();
    httpMock.expectOne('/api/session').flush(null);
    await logout;
    refresh.flush(ALICE);
    await pending;
    expect(service.user()).toBeNull();
  });

  it('forces a fresh /api/csrf fetch when requested', async () => {
    xsrfToken = 'stale-token';
    const promise = service.ensureCsrfToken(true);

    const req = httpMock.expectOne('/api/csrf');
    xsrfToken = 'rotated-token';
    req.flush({ token: 'rotated-token', headerName: 'X-XSRF-TOKEN' });

    await promise;
    expect(xsrfToken).toBe('rotated-token');
  });

  it('updates cached balance immutably and discards older in-flight refreshProfile reads', async () => {
    service.user.set(ALICE);
    const staleRefresh = service.refreshProfile();
    const staleReq = httpMock.expectOne('/api/me');

    service.updateBalance(95000);
    expect(service.user()?.balanceCents).toBe(95000);

    staleReq.flush({ ...ALICE, balanceCents: 100000 });
    await staleRefresh;
    expect(service.user()?.balanceCents).toBe(95000);
  });

  it('maps API statuses to clear Portuguese messages without leaking backend English detail', () => {
    expect(mapApiError(new HttpErrorResponse({ status: 0 }))).toContain('Sem conexão');
    expect(mapApiError(new HttpErrorResponse({ status: 401 }))).toBe(
      'Apelido ou senha incorretos.',
    );
    expect(mapApiError(new HttpErrorResponse({ status: 409 }))).toContain('já está em uso');
    expect(mapApiError(new HttpErrorResponse({ status: 429 }))).toContain('Muitas tentativas');
    expect(
      mapApiError(new HttpErrorResponse({ status: 400, error: { detail: 'Handle is reserved' } })),
    ).toBe('Dados inválidos. Revise os campos e tente novamente.');
    expect(
      mapApiError(new HttpErrorResponse({ status: 422, error: { detail: 'Insufficient funds' } })),
    ).toBe('Operação recusada pelas regras da carteira.');
  });
});
