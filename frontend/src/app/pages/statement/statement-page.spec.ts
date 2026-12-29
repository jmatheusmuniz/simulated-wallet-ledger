import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { describe, expect, it, vi } from 'vitest';
import { StatementEntry } from '../../core/api.models';
import { SessionService } from '../../core/session.service';
import { StatementService } from '../../core/statement.service';
import { StatementPage } from './statement-page';

describe('StatementPage', () => {
  const initial: StatementEntry = {
    entryId: 1,
    transactionId: 't1',
    kind: 'INITIAL_CREDIT',
    counterpartyHandle: 'issuer',
    counterpartyDisplayName: null,
    amountCents: 5000,
    balanceAfterCents: 5000,
    description: 'Initial fictitious credit',
    createdAt: '2026-12-29T12:30:00',
  };
  const debit: StatementEntry = {
    ...initial,
    entryId: 2,
    transactionId: 't2',
    kind: 'TRANSFER',
    counterpartyHandle: 'ana',
    amountCents: -1000,
    balanceAfterCents: 4000,
    description: 'Livros',
  };
  const first = { items: [debit], hasMore: true, nextBefore: 2 };
  const last = { items: [debit, initial], hasMore: false, nextBefore: null };
  function setup() {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideRouter([])] });
    const session = TestBed.inject(SessionService);
    const profile = { handle: 'lua', displayName: 'Lua', balanceCents: 4000, demo: true };
    session.user.set(profile);
    const refresh = vi.spyOn(session, 'refreshProfile').mockResolvedValue(profile);
    const get = vi.spyOn(TestBed.inject(StatementService), 'getPage').mockResolvedValue(first);
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const fixture = TestBed.createComponent(StatementPage);
    const root: HTMLElement = fixture.nativeElement;
    const settle = async () => {
      await Promise.resolve();
      await Promise.resolve();
      fixture.detectChanges();
      await fixture.whenStable();
    };
    const start = async () => {
      fixture.detectChanges();
      await settle();
    };
    const click = async () => {
      root.querySelector('button')!.click();
      await settle();
    };
    return { session, refresh, fixture, get, root, navigate, settle, start, click };
  }
  it('loads the balance, cursor and full-row receipt links', async () => {
    const { fixture, get, root, settle } = setup();
    fixture.detectChanges();
    expect(root.querySelector('.skeleton')).toBeTruthy();
    await settle();
    expect(get).toHaveBeenCalledWith(null, 20);
    expect(root.textContent).toContain('R$ 40,00 fictícios');
    expect(root.textContent).toContain('Débito');
    expect(root.querySelector('a.row-link')?.getAttribute('href')).toBe('/comprovante/t2');
  });
  it('deduplicates appended entries and suppresses the initial description', async () => {
    const { start, click, get, refresh, root } = setup();
    await start();
    get.mockResolvedValue(last);
    await click();
    expect(refresh).toHaveBeenCalledOnce();
    expect(get).toHaveBeenLastCalledWith(2, 20);
    expect(root.querySelectorAll('a.row-link')).toHaveLength(2);
    expect(document.activeElement).toBe(root.querySelector('a[href="/comprovante/t1"]'));
    expect(root.textContent).toContain('Crédito inicial');
    expect(root.textContent).not.toContain('Initial fictitious credit');
    expect(root.textContent).toContain('Fim do extrato.');
  });
  it('keeps rows on pagination failure and retries the same cursor', async () => {
    const { start, click, get, root } = setup();
    await start();
    get.mockRejectedValueOnce(new HttpErrorResponse({ status: 500 })).mockResolvedValueOnce(last);
    await click();
    expect(root.textContent).toContain('Livros');
    expect(root.textContent).toContain('Tentar de novo');
    await click();
    expect(get.mock.calls.slice(1)).toEqual([
      [2, 20],
      [2, 20],
    ]);
    expect(root.querySelectorAll('li')).toHaveLength(2);
  });
  it('recovers from an initial error into the empty state', async () => {
    const { start, click, get, root } = setup();
    get.mockRejectedValueOnce(new Error()).mockResolvedValueOnce({ ...last, items: [] });
    await start();
    expect(root.querySelector('.alert-error')).toBeTruthy();
    await click();
    expect(root.textContent).toContain('Nenhum lançamento encontrado');
  });
  it('redirects on session expiry during pagination', async () => {
    const { start, click, get, session, navigate } = setup();
    await start();
    get.mockRejectedValueOnce(new HttpErrorResponse({ status: 401 }));
    await click();
    expect(session.user()).toBeNull();
    expect(navigate).toHaveBeenCalledWith(['/']);
  });
});
