import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter, Router } from '@angular/router';
import { BehaviorSubject } from 'rxjs';
import { describe, expect, it, vi } from 'vitest';
import { SessionService } from '../../core/session.service';
import { TransferService } from '../../core/transfer.service';
import { ReceiptPage } from './receipt-page';

describe('ReceiptPage', () => {
  const transactionId = '00112233-4455-6677-8899-001122334455';
  const receipt = {
    transactionId,
    fromHandle: 'lua',
    fromDisplayName: 'Lua',
    toHandle: 'ana',
    toDisplayName: 'Ana',
    description: 'Livros',
    amountCents: 2500,
    balanceAfterCents: 3500,
    createdAt: '2026-12-29T10:15:00',
  };
  function setup(handle = 'lua', id = transactionId) {
    const params = new BehaviorSubject(convertToParamMap({ id }));
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideRouter([]),
        { provide: ActivatedRoute, useValue: { paramMap: params } },
      ],
    });
    const session = TestBed.inject(SessionService);
    session.user.set({ handle, displayName: handle, balanceCents: 8000, demo: false });
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const get = vi.spyOn(TestBed.inject(TransferService), 'getReceipt').mockResolvedValue(receipt);
    const render = async () => {
      const fixture = TestBed.createComponent(ReceiptPage);
      const root: HTMLElement = fixture.nativeElement;
      fixture.detectChanges();
      await Promise.resolve();
      await fixture.whenStable();
      return { root, fixture };
    };
    return { session, get, navigate, render, params };
  }
  it.each([
    ['lua', 'Débito', '−'],
    ['ana', 'Crédito', '+'],
  ])('shows the correct direction for %s', async (handle, label, sign) => {
    const { render, get } = setup(handle);
    const { root } = await render();
    expect(get).toHaveBeenCalledWith(transactionId);
    expect(root.textContent).toContain(label);
    expect(root.textContent).toContain(sign + ' R$ 25,00 fictícios');
    expect(root.textContent).toContain('R$ 35,00 fictícios');
    expect(root.querySelector('a[href="/extrato"]')).toBeTruthy();
  });
  it('hides the issuer handle and English initial credit description', async () => {
    const { get, render } = setup('ana');
    get.mockResolvedValue({
      ...receipt,
      fromHandle: 'issuer',
      description: 'Initial fictitious credit',
    });
    const { root } = await render();
    expect(root.textContent).toContain('Crédito inicial');
    expect(root.textContent).not.toMatch(/issuer|Initial fictitious credit|Descrição/);
  });
  it('does not fetch a malformed id', async () => {
    const { get, render } = setup('lua', 'invalid');
    const { root } = await render();
    expect(get).not.toHaveBeenCalled();
    expect(root.textContent).toContain('Comprovante não encontrado');
  });
  it.each([400, 404])('shows not found for status %i', async (status) => {
    const { get, render } = setup();
    get.mockRejectedValue(new HttpErrorResponse({ status }));
    const { root } = await render();
    expect(root.textContent).toContain('Comprovante não encontrado');
    expect(root.querySelector('a[href="/inicio"]')).toBeTruthy();
  });
  it('retries transient errors', async () => {
    const { get, render } = setup();
    get.mockRejectedValueOnce(new HttpErrorResponse({ status: 500 }));
    const { root, fixture } = await render();
    root.querySelector<HTMLButtonElement>('.alert-error button')!.click();
    await Promise.resolve();
    await fixture.whenStable();
    expect(get).toHaveBeenCalledTimes(2);
    expect(root.textContent).toContain(transactionId);
  });
  it('ignores a late result after the route id changes', async () => {
    const { get, render, params } = setup();
    let finish!: () => void;
    get.mockReturnValueOnce(
      new Promise((resolve) => {
        finish = () => resolve(receipt);
      }),
    );
    const { fixture, root } = await render();
    expect(root.querySelector('.skeleton')).toBeTruthy();
    params.next(convertToParamMap({ id: 'invalid' }));
    finish();
    await Promise.resolve();
    await fixture.whenStable();
    expect(root.textContent).toContain('Comprovante não encontrado');
    expect(root.textContent).not.toContain(transactionId);
  });
  it('clears an expired session', async () => {
    const { get, render, session, navigate } = setup();
    get.mockRejectedValueOnce(new HttpErrorResponse({ status: 401 }));
    await render();
    expect(session.user()).toBeNull();
    expect(navigate).toHaveBeenCalledWith(['/']);
  });
});
