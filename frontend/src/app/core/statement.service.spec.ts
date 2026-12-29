import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { StatementPage } from './api.models';
import { StatementService } from './statement.service';

const PAGE: StatementPage = { items: [], nextBefore: 42, hasMore: true };

describe('StatementService', () => {
  let service: StatementService;
  let httpMock: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    service = TestBed.inject(StatementService);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    httpMock.verify();
  });

  it('requests the first page with limit only', async () => {
    const promise = service.getPage(null, 20);
    const req = httpMock.expectOne('/api/statement?limit=20');
    expect(req.request.method).toBe('GET');
    req.flush(PAGE);
    expect(await promise).toEqual(PAGE);
  });

  it('passes before cursor when loading older entries', async () => {
    const promise = service.getPage(42, 20);
    const req = httpMock.expectOne('/api/statement?limit=20&before=42');
    req.flush({ items: [], nextBefore: null, hasMore: false });
    expect(await promise).toEqual({ items: [], nextBefore: null, hasMore: false });
  });

  it('delegates getRecent to getPage with default limit 5', async () => {
    const promise = service.getRecent();
    httpMock.expectOne('/api/statement?limit=5').flush(PAGE);
    expect(await promise).toEqual(PAGE);
  });
});
