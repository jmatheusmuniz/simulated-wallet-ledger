import { TestBed } from '@angular/core/testing';
import { ActivatedRouteSnapshot, Router, RouterStateSnapshot, UrlTree } from '@angular/router';
import { describe, expect, it, vi } from 'vitest';
import { authGuard } from './auth.guard';
import { SessionService } from './session.service';

describe('authGuard', () => {
  const route = {} as ActivatedRouteSnapshot;
  const state = { url: '/inicio' } as RouterStateSnapshot;

  it('allows navigation when session is authenticated', async () => {
    const ensureLoaded = vi.fn().mockResolvedValue({
      handle: 'alice',
      displayName: 'Alice',
      balanceCents: 100000,
      demo: false,
    });
    const createUrlTree = vi.fn();

    TestBed.configureTestingModule({
      providers: [
        { provide: SessionService, useValue: { ensureLoaded } },
        { provide: Router, useValue: { createUrlTree } },
      ],
    });

    const result = await TestBed.runInInjectionContext(() => authGuard(route, state));
    expect(result).toBe(true);
    expect(createUrlTree).not.toHaveBeenCalled();
  });

  it('redirects unauthenticated users to entry route', async () => {
    const tree = {} as UrlTree;
    const ensureLoaded = vi.fn().mockResolvedValue(null);
    const createUrlTree = vi.fn().mockReturnValue(tree);

    TestBed.configureTestingModule({
      providers: [
        { provide: SessionService, useValue: { ensureLoaded } },
        { provide: Router, useValue: { createUrlTree } },
      ],
    });

    const result = await TestBed.runInInjectionContext(() => authGuard(route, state));
    expect(result).toBe(tree);
    expect(createUrlTree).toHaveBeenCalledWith(['/']);
  });
});
