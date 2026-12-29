import { HttpClient } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { StatementPage } from './api.models';

@Injectable({ providedIn: 'root' })
export class StatementService {
  private readonly http = inject(HttpClient);

  getRecent(limit = 5): Promise<StatementPage> {
    return firstValueFrom(this.http.get<StatementPage>(`/api/statement?limit=${limit}`));
  }
}
