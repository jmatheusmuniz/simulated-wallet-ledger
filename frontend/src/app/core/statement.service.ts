import { HttpClient, HttpParams } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { StatementPage } from './api.models';

@Injectable({ providedIn: 'root' })
export class StatementService {
  private readonly http = inject(HttpClient);

  getPage(before?: number | null, limit = 20): Promise<StatementPage> {
    let params = new HttpParams().set('limit', limit);
    if (before != null) {
      params = params.set('before', before);
    }
    return firstValueFrom(this.http.get<StatementPage>('/api/statement', { params }));
  }

  getRecent(limit = 5): Promise<StatementPage> {
    return this.getPage(null, limit);
  }
}
