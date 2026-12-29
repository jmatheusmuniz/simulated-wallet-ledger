import { Component, DestroyRef, inject, OnInit, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { StatementEntry } from '../../core/api.models';
import { formatFictitiousBrl } from '../../core/money';
import { mapApiError, SessionService } from '../../core/session.service';
import { StatementService } from '../../core/statement.service';
import { EntryList } from '../../shared/entry-list';
import { injectExpiredSessionHandler } from '../../shared/expired-session';
import { FocusOnRender } from '../../shared/focus-on-render';

@Component({
  selector: 'app-statement-page',
  imports: [RouterLink, EntryList, FocusOnRender],
  templateUrl: './statement-page.html',
  styleUrl: './statement-page.scss',
})
export class StatementPage implements OnInit {
  private readonly destroyRef = inject(DestroyRef);
  private readonly session = inject(SessionService);
  private readonly statement = inject(StatementService);
  private readonly expired = injectExpiredSessionHandler();
  private before: number | null = null;
  private request = 0;
  protected readonly balance = signal<number | null>(null);
  protected firstNewIndex = -1;
  protected readonly entries = signal<StatementEntry[]>([]);
  protected readonly loading = signal(true);
  protected readonly loadingMore = signal(false);
  protected readonly hasMore = signal(false);
  protected readonly error = signal('');
  protected readonly formatFictitiousBrl = formatFictitiousBrl;

  ngOnInit() {
    void this.load();
  }

  protected async load(more = false) {
    if (more && (!this.hasMore() || this.loadingMore())) return;
    const request = ++this.request;
    this.loading.set(!more);
    this.loadingMore.set(more);
    this.error.set('');
    try {
      const [profile, page] = await Promise.all([
        more ? null : this.session.refreshProfile(),
        this.statement.getPage(more ? this.before : null, 20),
      ]);
      if (this.destroyRef.destroyed || request !== this.request) return;
      if (profile) this.balance.set(profile.balanceCents);
      const rows = more ? this.entries() : [];
      const byId = new Map(rows.map((entry) => [entry.entryId, entry]));
      for (const entry of page.items) byId.set(entry.entryId, entry);
      this.firstNewIndex = more ? rows.length : -1;
      this.entries.set([...byId.values()]);
      this.before = page.nextBefore;
      this.hasMore.set(page.hasMore && page.nextBefore !== null);
    } catch (error) {
      if (this.destroyRef.destroyed || request !== this.request || this.expired(error)) return;
      this.error.set(mapApiError(error));
    } finally {
      if (!this.destroyRef.destroyed && request === this.request) {
        this.loading.set(false);
        this.loadingMore.set(false);
      }
    }
  }
}
