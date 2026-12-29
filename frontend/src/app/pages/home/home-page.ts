import { HttpErrorResponse } from '@angular/common/http';
import { Component, DestroyRef, inject, OnInit, signal } from '@angular/core';
import { Router, RouterLink } from '@angular/router';
import { StatementEntry, UserProfile } from '../../core/api.models';
import { formatFictitiousBrl, formatSignedBrl } from '../../core/money';
import { mapApiError, SessionService } from '../../core/session.service';
import { StatementService } from '../../core/statement.service';

const dateTime = new Intl.DateTimeFormat('pt-BR', {
  day: '2-digit',
  month: '2-digit',
  year: 'numeric',
  hour: '2-digit',
  minute: '2-digit',
});

@Component({
  selector: 'app-home-page',
  imports: [RouterLink],
  templateUrl: './home-page.html',
  styleUrl: './home-page.scss',
})
export class HomePage implements OnInit {
  private readonly destroyRef = inject(DestroyRef);
  private readonly session = inject(SessionService);
  private readonly statement = inject(StatementService);
  private readonly router = inject(Router);
  protected readonly loading = signal(true);
  protected readonly error = signal('');
  protected readonly profile = signal<UserProfile | null>(null);
  protected readonly entries = signal<StatementEntry[]>([]);
  protected readonly formatFictitiousBrl = formatFictitiousBrl;
  protected readonly formatSignedBrl = formatSignedBrl;

  ngOnInit() {
    void this.loadData();
  }

  protected timestamp(value: string) {
    return dateTime.format(new Date(value)).replace(',', '');
  }

  protected async loadData() {
    this.loading.set(true);
    this.error.set('');
    try {
      const [profile, page] = await Promise.all([
        this.session.refreshProfile(),
        this.statement.getRecent(5),
      ]);
      this.profile.set(profile);
      this.entries.set(page.items);
    } catch (error) {
      if (this.destroyRef.destroyed) return;
      if (error instanceof HttpErrorResponse && error.status === 401) {
        this.session.user.set(null);
        await this.router.navigate(['/']);
        return;
      }
      this.error.set(mapApiError(error, { useServerDetail: false }));
    } finally {
      this.loading.set(false);
    }
  }
}
