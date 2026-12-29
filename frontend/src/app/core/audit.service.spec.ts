import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { AuditSummary } from './api.models';
import { AuditService } from './audit.service';

const SUMMARY: AuditSummary = {
  reconciliationId: 7,
  executedAt: '2026-06-15T14:30:00Z',
  accounts: 5,
  transactions: 4,
  mismatchedAccounts: 0,
  unbalancedTransactions: 0,
  totalCents: 0,
  healthy: true,
};

describe('AuditService', () => {
  let service: AuditService;
  let httpMock: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    service = TestBed.inject(AuditService);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    httpMock.verify();
  });

  it('requests the public audit summary endpoint', async () => {
    const promise = service.getSummary();
    const req = httpMock.expectOne('/api/audit/summary');
    expect(req.request.method).toBe('GET');
    req.flush(SUMMARY);
    expect(await promise).toEqual(SUMMARY);
  });
});
