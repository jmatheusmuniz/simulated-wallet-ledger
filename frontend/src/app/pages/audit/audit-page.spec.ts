import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { describe, expect, it, vi } from 'vitest';
import { SessionService } from '../../core/session.service';
import { AuditService } from '../../core/audit.service';
import { AuditPage } from './audit-page';

describe('AuditPage', () => {
  const healthy = {
    reconciliationId: 1,
    executedAt: '2026-12-29T10:25:00',
    accounts: 124,
    transactions: 324,
    mismatchedAccounts: 0,
    unbalancedTransactions: 0,
    totalCents: 0,
    healthy: true,
  };
  function setup() {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideRouter([])] });
    const session = TestBed.inject(SessionService);
    const get = vi.spyOn(TestBed.inject(AuditService), 'getSummary').mockResolvedValue(healthy);
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const fixture = TestBed.createComponent(AuditPage);
    const root: HTMLElement = fixture.nativeElement;
    const settle = async () => {
      await Promise.resolve();
      fixture.detectChanges();
      await fixture.whenStable();
    };
    const start = async () => {
      fixture.detectChanges();
      await settle();
    };
    const refresh = async () => {
      root.querySelector('button')!.click();
      await settle();
    };
    return { session, fixture, get, root, navigate, settle, start, refresh };
  }
  it('renders loading and then the healthy public snapshot', async () => {
    const { fixture, root, settle } = setup();
    fixture.detectChanges();
    expect(root.querySelector('.skeleton')).toBeTruthy();
    expect(root.querySelector('button')!.disabled).toBe(true);
    await settle();
    expect(root.textContent).toContain('Integridade verificada');
    expect(root.textContent).toContain('Soma geral igual a R$ 0,00');
    expect(root.textContent).toContain('29/12/2026 10:25');
    expect(root.querySelectorAll('dd')).toHaveLength(6);
    expect(root.querySelector('a[href="/entrar"]')).toBeTruthy();
    const report = root.querySelector(
      'a[href="https://jmatheusmuniz.github.io/simulated-wallet-ledger/"]',
    )!;
    expect(report.textContent).toContain('Ver relatório de concorrência');
    expect(report.getAttribute('target')).toBe('_blank');
    expect(report.getAttribute('rel')).toBe('noopener noreferrer');
  });
  it('never redirects on public errors and allows retry', async () => {
    const { get, start, root, navigate, settle } = setup();
    get.mockRejectedValueOnce(new HttpErrorResponse({ status: 401 }));
    await start();
    expect(navigate).not.toHaveBeenCalled();
    root.querySelector<HTMLButtonElement>('.alert-error button')!.click();
    await settle();
    expect(root.textContent).toContain('Integridade verificada');
  });
  it('shows the divergence alert and exact counts', async () => {
    const { get, start, root } = setup();
    get.mockResolvedValue({
      ...healthy,
      healthy: false,
      mismatchedAccounts: 3,
      unbalancedTransactions: 2,
      totalCents: -150,
    });
    await start();
    expect(root.querySelector('[role=alert]')?.textContent).toContain(
      'Divergência detectada na conferência',
    );
    expect(Array.from(root.querySelectorAll('dd'), (d) => d.textContent.trim())).toContainEqual(
      '− R$ 1,50',
    );
    expect(
      Array.from(root.querySelectorAll('dd'), (d) => d.textContent.trim()).slice(2, 4),
    ).toEqual(['3', '2']);
  });
  it('updates totals and shows authenticated actions without revealing handles', async () => {
    const { get, start, refresh, root, session } = setup();
    session.user.set({
      handle: 'secret_handle',
      displayName: 'Lua',
      balanceCents: 1234,
      demo: true,
    });
    await start();
    get.mockResolvedValue({ ...healthy, transactions: 521 });
    await refresh();
    expect(root.textContent).toContain('521');
    expect(root.textContent).not.toContain('secret_handle');
    expect(root.querySelector('a[href="/transferir"]')).toBeTruthy();
  });
  it('retains the latest snapshot on refresh failure', async () => {
    const { start, refresh, root, get } = setup();
    await start();
    get.mockRejectedValueOnce(new Error());
    await refresh();
    expect(root.textContent).toContain('324');
    expect(root.querySelector('.alert-error')?.textContent).toContain('conferência anterior');
  });
});
