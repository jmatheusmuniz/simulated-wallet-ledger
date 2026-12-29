import {
  HttpErrorResponse,
  HttpXsrfTokenExtractor,
  provideHttpClient,
  withXsrfConfiguration,
} from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { TransferReceiptView, TransferResponse } from './api.models';
import { SessionService } from './session.service';
import { mapTransferError, TransferService } from './transfer.service';

const RESPONSE: TransferResponse = {
  transactionId: '550e8400-e29b-41d4-a716-446655440000',
  fromHandle: 'demo_1',
  toHandle: 'ana',
  amountCents: 5000,
  description: 'Almoço',
  balanceAfterCents: 95000,
  createdAt: '2026-06-15T14:30:00Z',
};

describe('TransferService', () => {
  let service: TransferService;
  let session: SessionService;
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
    service = TestBed.inject(TransferService);
    session = TestBed.inject(SessionService);
    httpMock = TestBed.inject(HttpTestingController);
    session.user.set({ handle: 'demo_1', displayName: 'Demo', balanceCents: 100000, demo: true });
  });

  afterEach(() => {
    httpMock.verify();
  });

  it('fetches contacts and looks up normalized recipients', async () => {
    const contactsPromise = service.getContacts();
    httpMock.expectOne('/api/contacts').flush([{ handle: 'ana', displayName: 'Ana' }]);
    expect(await contactsPromise).toEqual([{ handle: 'ana', displayName: 'Ana' }]);

    const lookupPromise = service.lookupRecipient('  Ana  ');
    httpMock.expectOne('/api/recipients/ana').flush({ handle: 'ana', displayName: 'Ana' });
    expect(await lookupPromise).toEqual({ handle: 'ana', displayName: 'Ana' });
  });

  it('fetches CSRF token before POST, sends Idempotency-Key, and updates cached balance', async () => {
    const key = '11111111-1111-4111-8111-111111111111';
    const promise = service.createTransfer(
      { toHandle: 'ana', amountCents: 5000, description: 'Almoço' },
      key,
    );

    const csrfReq = httpMock.expectOne('/api/csrf');
    xsrfToken = 'fresh-csrf';
    csrfReq.flush({ token: 'fresh-csrf', headerName: 'X-XSRF-TOKEN' });

    await Promise.resolve();
    await Promise.resolve();

    const transferReq = httpMock.expectOne('/api/transfers');
    expect(transferReq.request.method).toBe('POST');
    expect(transferReq.request.headers.get('Idempotency-Key')).toBe(key);
    expect(transferReq.request.headers.get('X-XSRF-TOKEN')).toBe('fresh-csrf');
    transferReq.flush(RESPONSE, { status: 201, statusText: 'Created' });

    const result = await promise;
    expect(result.replayed).toBe(false);
    expect(result.receipt).toEqual(RESPONSE);
    expect(session.user()?.balanceCents).toBe(95000);
  });

  it('flags replayed responses when Idempotent-Replayed header is true', async () => {
    xsrfToken = 'existing-csrf';
    const key = '22222222-2222-4222-8222-222222222222';
    const promise = service.createTransfer({ toHandle: 'ana', amountCents: 5000 }, key);

    await Promise.resolve();
    const transferReq = httpMock.expectOne('/api/transfers');
    transferReq.flush(RESPONSE, {
      status: 200,
      statusText: 'OK',
      headers: { 'Idempotent-Replayed': 'true' },
    });

    const result = await promise;
    expect(result.replayed).toBe(true);
    expect(session.user()?.balanceCents).toBe(95000);
  });

  it('forces a CSRF token refresh after a 403 error before rethrowing', async () => {
    xsrfToken = 'expired-csrf';
    const key = '33333333-3333-4333-8333-333333333333';
    const promise = service.createTransfer({ toHandle: 'ana', amountCents: 5000 }, key);

    await Promise.resolve();
    httpMock
      .expectOne('/api/transfers')
      .flush({ detail: 'Invalid CSRF token' }, { status: 403, statusText: 'Forbidden' });

    await Promise.resolve();
    const refreshCsrf = httpMock.expectOne('/api/csrf');
    xsrfToken = 'rotated-csrf';
    refreshCsrf.flush({ token: 'rotated-csrf', headerName: 'X-XSRF-TOKEN' });

    await expect(promise).rejects.toBeInstanceOf(HttpErrorResponse);
    expect(xsrfToken).toBe('rotated-csrf');
  });

  it('fetches a receipt by transaction id', async () => {
    const receipt: TransferReceiptView = {
      transactionId: RESPONSE.transactionId,
      fromHandle: 'demo_1',
      fromDisplayName: 'Demo',
      toHandle: 'ana',
      toDisplayName: 'Ana',
      amountCents: 5000,
      description: 'Almoço',
      balanceAfterCents: 95000,
      createdAt: RESPONSE.createdAt,
    };
    const promise = service.getReceipt(RESPONSE.transactionId);
    httpMock.expectOne(`/api/transfers/${RESPONSE.transactionId}`).flush(receipt);
    expect(await promise).toEqual(receipt);
  });

  it('maps transfer errors to Portuguese messages without leaking English detail', () => {
    expect(
      mapTransferError(
        new HttpErrorResponse({
          status: 422,
          error: { detail: 'Insufficient funds on account 1' },
        }),
      ),
    ).toBe('Saldo fictício insuficiente para concluir esta transferência.');
    expect(
      mapTransferError(
        new HttpErrorResponse({
          status: 422,
          error: { detail: 'Idempotency key conflict' },
        }),
      ),
    ).toBe('Esta chave de segurança já foi usada com outros dados. Volte e revise os campos.');
    expect(
      mapTransferError(new HttpErrorResponse({ status: 422, error: { detail: 'Unknown rule' } })),
    ).toBe('Operação recusada pelas regras da carteira.');
    expect(mapTransferError(new HttpErrorResponse({ status: 404 }))).toBe(
      'Destinatário não encontrado.',
    );
    expect(mapTransferError(new HttpErrorResponse({ status: 403 }))).toContain(
      'Token de segurança expirado',
    );
  });
});
