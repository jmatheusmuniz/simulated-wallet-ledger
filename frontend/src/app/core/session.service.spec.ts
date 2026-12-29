import { DOCUMENT } from '@angular/common';
import { HttpErrorResponse, provideHttpClient, withXsrfConfiguration } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it, afterEach, beforeEach } from 'vitest';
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
  let mockDoc: Document;

  beforeEach(() => {
    mockDoc = { cookie: '' } as Document;
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(
          withXsrfConfiguration({ cookieName: 'XSRF-TOKEN', headerName: 'X-XSRF-TOKEN' }),
        ),
        provideHttpClientTesting(),
        { provide: DOCUMENT, useValue: mockDoc },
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

  it('fetches CSRF token before creating a demo session when cookie is missing', async () => {
    const promise = service.startDemoSession();

    const csrfReq = httpMock.expectOne('/api/csrf');
    mockDoc.cookie = 'XSRF-TOKEN=fresh-token';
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
    mockDoc.cookie = 'XSRF-TOKEN=existing-token';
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
    mockDoc.cookie = 'XSRF-TOKEN=existing-token';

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

  it('ignora a consulta inicial se o login terminou antes dela', async () => {
    const pending = service.ensureLoaded();
    const initial = httpMock.expectOne('/api/me');
    mockDoc.cookie = 'XSRF-TOKEN=existing-token';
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
    mockDoc.cookie = 'XSRF-TOKEN=existing-token';
    const logout = service.signOut();
    await Promise.resolve();
    httpMock.expectOne('/api/session').flush(null);
    await logout;
    refresh.flush(ALICE);
    await pending;
    expect(service.user()).toBeNull();
  });

  it('maps API statuses to clear Portuguese messages', () => {
    expect(mapApiError(new HttpErrorResponse({ status: 0 }))).toContain('Sem conexão');
    expect(mapApiError(new HttpErrorResponse({ status: 401 }))).toBe(
      'Apelido ou senha incorretos.',
    );
    expect(mapApiError(new HttpErrorResponse({ status: 409 }))).toContain('já está em uso');
    expect(mapApiError(new HttpErrorResponse({ status: 429 }))).toContain('Muitas tentativas');
    expect(
      mapApiError(new HttpErrorResponse({ status: 400, error: { detail: 'Handle is reserved' } })),
    ).toBe('Handle is reserved');
  });
});
