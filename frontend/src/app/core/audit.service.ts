import { HttpClient } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { AuditSummary } from './api.models';

@Injectable({ providedIn: 'root' })
export class AuditService {
  private readonly http = inject(HttpClient);

  getSummary(): Promise<AuditSummary> {
    return firstValueFrom(this.http.get<AuditSummary>('/api/audit/summary'));
  }
}
