import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { SessionService } from '../../core/session.service';
import { TransferService } from '../../core/transfer.service';
import { Feedback } from '../../shared/feedback';
import { TransferPage } from './transfer-page';

describe('TransferPage', () => {
  const profile = { handle: 'lua', displayName: 'Lua', balanceCents: 6000, demo: false };
  const receipt = {
    transactionId: '00112233-4455-6677-8899-001122334455',
    fromHandle: 'lua',
    toHandle: 'ana',
    description: 'Livros',
    amountCents: 2500,
    balanceAfterCents: 3500,
    createdAt: '2026-12-29T10:15:00',
  };
  afterEach(() => vi.unstubAllGlobals());

  function setup() {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideRouter([])] });
    const session = TestBed.inject(SessionService);
    session.user.set(profile);
    vi.spyOn(session, 'refreshProfile').mockResolvedValue(profile);
    const service = TestBed.inject(TransferService);
    const contacts = vi.spyOn(service, 'getContacts').mockResolvedValue([
      { handle: 'ana', displayName: 'Ana' },
      { handle: 'bruno', displayName: 'Bruno' },
    ]);
    const lookup = vi
      .spyOn(service, 'lookupRecipient')
      .mockResolvedValue({ handle: 'sol', displayName: 'Sol' });
    const create = vi
      .spyOn(service, 'createTransfer')
      .mockResolvedValue({ receipt, replayed: false });
    const key = vi.spyOn(service, 'generateIdempotencyKey');
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const feedback = vi.spyOn(TestBed.inject(Feedback), 'confirm');
    const fixture = TestBed.createComponent(TransferPage);
    const root: HTMLElement = fixture.nativeElement;
    const button = (label: string) =>
      Array.from(root.querySelectorAll('button')).find((b) =>
        b.textContent.trim().startsWith(label),
      )!;
    const fill = (id: string, value: string) => {
      const field = root.querySelector<HTMLInputElement>('#' + id)!;
      field.value = value;
      field.dispatchEvent(new Event('input', { bubbles: true }));
      fixture.detectChanges();
    };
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
    const click = async (label: string) => {
      button(label).click();
      await settle();
    };
    const review = async () => {
      fill('recipient-handle', ' @ANA ');
      fill('transfer-amount', '25,00');
      fill('transfer-description', ' Livros ');
      await click('Revisar');
    };
    return {
      session,
      contacts,
      lookup,
      create,
      key,
      navigate,
      feedback,
      fixture,
      root,
      button,
      fill,
      settle,
      start,
      click,
      review,
    };
  }

  it('loads contacts and disables amounts beyond the balance', async () => {
    const { fixture, root, settle, button } = setup();
    fixture.detectChanges();
    expect(root.querySelector('.skeleton')).toBeTruthy();
    await settle();
    expect(root.textContent).toContain('R$ 60,00 fictícios');
    expect(button('R$ 100').disabled).toBe(true);
    button('Bruno').click();
    fixture.detectChanges();
    expect(button('Bruno').getAttribute('aria-pressed')).toBe('true');
    expect(root.querySelector<HTMLInputElement>('#recipient-handle')?.value).toBe('bruno');
  });

  it('submits the form through all steps, focuses headings and starts a fresh draft', async () => {
    const { start, click, fill, root, settle, lookup, create, key, review } = setup();
    await start();
    await click('Ana');
    await click('R$ 25');
    fill('transfer-description', 'Livros');
    expect(root.textContent).toContain('6 / 140');
    root.querySelector('form')!.requestSubmit();
    await settle();
    expect(root.querySelector('[aria-current=step]')?.textContent).toContain('Revisão');
    expect(document.activeElement).toBe(root.querySelector('h1'));
    expect(root.textContent).toContain('R$ 35,00 fictícios');
    expect(lookup).not.toHaveBeenCalled();
    await click('Confirmar');
    expect(create).toHaveBeenCalledWith(
      { toHandle: 'ana', amountCents: 2500, description: 'Livros' },
      key.mock.results[0].value,
    );
    expect(root.textContent).toContain('Transferência concluída');
    expect(document.activeElement).toBe(root.querySelector('h1'));
    expect(root.querySelector('a[href="/extrato"]')).toBeTruthy();
    await click('Nova transferência');
    expect(document.activeElement).toBe(root.querySelector('#recipient-handle'));
    expect(root.querySelector<HTMLInputElement>('#transfer-amount')!.value).toBe('');
    await review();
    expect(key).toHaveBeenCalledTimes(2);
  });
  it('blocks self transfer before lookup', async () => {
    const { start, fill, click, root, lookup, key } = setup();
    await start();
    fill('recipient-handle', ' @LuA ');
    fill('transfer-amount', '2');
    await click('Revisar');
    expect(root.textContent).toContain('Você não pode transferir para a própria conta.');
    expect(lookup).not.toHaveBeenCalled();
    expect(key).not.toHaveBeenCalled();
  });
  it.each(['', '0', '-1', '2.40', '60,01'])(
    'rejects invalid or excessive amount "%s"',
    async (value) => {
      const { start, fill, click, root, lookup } = setup();
      await start();
      fill('recipient-handle', 'sol');
      fill('transfer-amount', value);
      await click('Revisar');
      expect(root.querySelector('#transfer-amount')?.getAttribute('aria-invalid')).toBe('true');
      expect(lookup).not.toHaveBeenCalled();
    },
  );
  it.each([404, 429])('maps recipient lookup failure %i and allows correction', async (status) => {
    const { start, fill, click, root, lookup } = setup();
    await start();
    lookup.mockRejectedValueOnce(new HttpErrorResponse({ status }));
    fill('recipient-handle', ' @Sol ');
    fill('transfer-amount', '5');
    await click('Revisar');
    expect(lookup).toHaveBeenCalledWith('sol');
    expect(root.textContent).toContain(
      status === 404 ? 'Destinatário não encontrado.' : 'Muitas tentativas',
    );
    await click('Revisar');
    expect(root.querySelector('dl')?.textContent).toContain('Sol');
  });
  it('retries the same key after a failed confirmation and reports replay', async () => {
    const { start, review, click, create, root, key } = setup();
    await start();
    await review();
    create
      .mockRejectedValueOnce(new HttpErrorResponse({ status: 500 }))
      .mockResolvedValueOnce({ receipt, replayed: true });
    await click('Confirmar');
    expect(document.activeElement).toBe(root.querySelector('.alert-error'));
    await click('Tentar de novo');
    expect(key).toHaveBeenCalledOnce();
    expect(create.mock.calls[1]).toEqual(create.mock.calls[0]);
    expect(root.textContent).toContain('Resposta repetida (idempotente)');
  });
  it.each([false, true])('rotates the key only for changed data (changed: %s)', async (changed) => {
    const { start, review, click, fill, create, key } = setup();
    await start();
    await review();
    create.mockRejectedValueOnce(new HttpErrorResponse({ status: 500 }));
    await click('Confirmar');
    await click('Voltar e editar');
    fill('recipient-handle', 'ana');
    fill('transfer-amount', '25');
    fill('transfer-description', changed ? 'Café' : 'Livros');
    await click('Revisar');
    await click('Confirmar');
    expect(key).toHaveBeenCalledTimes(changed ? 2 : 1);
    expect(create.mock.calls[0][1] !== create.mock.calls[1][1]).toBe(changed);
  });
  it('prevents a second submit while confirmation is pending', async () => {
    const { start, review, button, create, fixture } = setup();
    await start();
    await review();
    let finish!: () => void;
    create.mockReturnValue(
      new Promise((resolve) => {
        finish = () => resolve({ receipt, replayed: false });
      }),
    );
    button('Confirmar').click();
    button('Confirmar').click();
    fixture.detectChanges();
    expect(create).toHaveBeenCalledOnce();
    expect(button('Confirmar').disabled).toBe(true);
    finish();
    await fixture.whenStable();
  });
  it('copies the transaction id and announces success', async () => {
    const { start, review, click, feedback } = setup();
    const writeText = vi.fn().mockResolvedValue(undefined);
    vi.stubGlobal('navigator', { clipboard: { writeText } });
    await start();
    await review();
    await click('Confirmar');
    await click('Copiar número');
    expect(writeText).toHaveBeenCalledWith(receipt.transactionId);
    expect(feedback).toHaveBeenCalledWith('Número copiado.');
  });
  it('offers manual copy when the clipboard is unavailable', async () => {
    const { start, review, click, feedback, root } = setup();
    vi.stubGlobal('navigator', {});
    await start();
    await review();
    await click('Confirmar');
    await click('Copiar número');
    expect(root.textContent).toContain('Copie o número manualmente.');
    expect(feedback).not.toHaveBeenCalled();
  });

  it('redirects on an expired session during confirmation', async () => {
    const { start, review, click, create, session, navigate } = setup();
    await start();
    await review();
    create.mockRejectedValueOnce(new HttpErrorResponse({ status: 401 }));
    await click('Confirmar');
    expect(session.user()).toBeNull();
    expect(navigate).toHaveBeenCalledWith(['/']);
  });

  it('retries the initial load and redirects on expired session', async () => {
    const { start, contacts, root, click, session, navigate } = setup();
    contacts
      .mockRejectedValueOnce(new HttpErrorResponse({ status: 500 }))
      .mockRejectedValueOnce(new HttpErrorResponse({ status: 401 }));
    await start();
    expect(root.querySelector('.alert-error')).toBeTruthy();
    await click('Tentar de novo');
    expect(session.user()).toBeNull();
    expect(navigate).toHaveBeenCalledWith(['/']);
  });
});
