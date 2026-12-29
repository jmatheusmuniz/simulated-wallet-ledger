import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { describe, expect, it, vi } from 'vitest';
import { SessionService } from '../../core/session.service';
import { StatementService } from '../../core/statement.service';
import { StatementEntry } from '../../core/api.models';
import { HomePage } from './home-page';

describe('HomePage', () => {
  const profile = { handle: 'demo_lua', displayName: 'Lua', demo: true, balanceCents: 100000 };
  const initial: StatementEntry = {
    entryId: 1,
    transactionId: 't1',
    kind: 'INITIAL_CREDIT',
    counterpartyHandle: 'issuer',
    counterpartyDisplayName: null,
    amountCents: 100000,
    balanceAfterCents: 100000,
    description: 'Initial fictitious credit',
    createdAt: '2026-12-28T12:30:00',
  };
  function setup(items: StatementEntry[] = []) {
    TestBed.configureTestingModule({ providers: [provideRouter([]), provideHttpClient()] });
    const refresh = vi
      .spyOn(TestBed.inject(SessionService), 'refreshProfile')
      .mockResolvedValue(profile);
    const recent = vi
      .spyOn(TestBed.inject(StatementService), 'getRecent')
      .mockResolvedValue({ items, nextBefore: null, hasMore: false });
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const fixture = TestBed.createComponent(HomePage);
    const root: HTMLElement = fixture.nativeElement;
    const loaded = () =>
      vi.waitFor(() => expect(root.querySelector('[aria-busy=false]')).toBeTruthy());
    return { root, fixture, refresh, recent, navigate, loaded };
  }

  it('shows the demo label and empty state after loading', async () => {
    const { root, fixture, loaded, recent } = setup();
    fixture.detectChanges();
    expect(root.querySelectorAll('[aria-busy=true] .skeleton').length).toBeGreaterThanOrEqual(3);
    await loaded();
    expect(recent).toHaveBeenCalledWith(5);
    expect(root.textContent).toContain('R$ 1.000,00 fictícios');
    expect(root.textContent).toContain('Conta de demonstração');
    expect(root.textContent).toContain('Nenhum lançamento');
    expect(root.querySelector('a[href="/transferir"]')).toBeTruthy();
  });

  it('links each recent entry to its receipt with direction, time and balance', async () => {
    const { root, fixture, loaded, refresh } = setup([
      {
        ...initial,
        entryId: 2,
        kind: 'TRANSFER',
        counterpartyHandle: 'sol',
        amountCents: -5000,
        balanceAfterCents: 95000,
        description: 'Livros',
      },
      initial,
    ]);
    refresh.mockResolvedValue({ ...profile, demo: false, balanceCents: 95000 });
    fixture.detectChanges();
    await loaded();
    expect(root.textContent).not.toContain('Conta de demonstração');
    expect(root.textContent).not.toContain('Initial fictitious credit');
    for (const text of [
      'Crédito inicial',
      '+ R$ 1.000,00',
      '− R$ 50,00',
      '@sol',
      'Livros',
      '28/12/2026 12:30',
      'Saldo após: R$ 950,00 fictícios',
    ])
      expect(root.textContent).toContain(text);
    expect(root.querySelector('a.row-link')?.getAttribute('href')).toBe('/comprovante/t1');
    expect(Array.from(root.querySelectorAll('.direction'), (el) => el.textContent.trim())).toEqual([
      'Débito',
      'Crédito',
    ]);
  });

  it.each(['refresh', 'recent'] as const)('retries after a %s error', async (source) => {
    const ctx = setup();
    ctx[source].mockRejectedValueOnce(new HttpErrorResponse({ status: 500 }));
    ctx.fixture.detectChanges();
    await ctx.loaded();
    expect(ctx.root.querySelector('[role=alert]')?.textContent).toContain('Tentar de novo');
    ctx.root.querySelector<HTMLButtonElement>('[role=alert] button')!.click();
    ctx.fixture.detectChanges();
    await ctx.loaded();
    expect(ctx.recent).toHaveBeenCalledTimes(2);
    expect(ctx.root.textContent).toContain('Nenhum lançamento');
  });

  it('redirects when the session expires', async () => {
    const { fixture, recent, navigate } = setup();
    recent.mockRejectedValue(new HttpErrorResponse({ status: 401 }));
    fixture.detectChanges();
    await vi.waitFor(() => expect(navigate).toHaveBeenCalledWith(['/']));
  });
});
