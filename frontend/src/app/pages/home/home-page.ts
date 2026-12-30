import { Component, DestroyRef, inject, OnInit, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { StatementEntry, UserProfile } from '../../core/api.models';
import { formatFictitiousBrl } from '../../core/money';
import { mapApiError, SessionService } from '../../core/session.service';
import { StatementService } from '../../core/statement.service';
import { EntryList } from '../../shared/entry-list';
import { injectExpiredSessionHandler } from '../../shared/expired-session';
import { SurfaceSheen } from '../../shared/surface-sheen';

@Component({
  selector: 'app-home-page',
  imports: [RouterLink, EntryList, SurfaceSheen],
  templateUrl: './home-page.html',
  styleUrl: './home-page.scss',
})
export class HomePage implements OnInit {
  private readonly destroyRef = inject(DestroyRef);
  private readonly session = inject(SessionService);
  private readonly statement = inject(StatementService);
  private readonly expired = injectExpiredSessionHandler();
  protected readonly loading = signal(true);
  protected readonly error = signal('');
  protected readonly profile = signal<UserProfile | null>(null);
  protected readonly entries = signal<StatementEntry[]>([]);
  protected readonly formatFictitiousBrl = formatFictitiousBrl;
  private request = 0;

  ngOnInit() {
    void this.loadData();
  }

  protected async loadData() {
    const request = ++this.request;
    this.loading.set(true);
    this.error.set('');
    try {
      const [profile, page] = await Promise.all([
        this.session.refreshProfile(),
        this.statement.getRecent(5),
      ]);
      if (this.destroyRef.destroyed || request !== this.request) return;
      this.profile.set(profile);
      this.entries.set(page.items);
    } catch (error) {
      if (this.destroyRef.destroyed || request !== this.request) return;
      if (this.expired(error)) return;
      this.error.set(mapApiError(error));
    } finally {
      if (!this.destroyRef.destroyed && request === this.request) this.loading.set(false);
    }
  }
}
