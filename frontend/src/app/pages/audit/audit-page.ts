import { Component, DestroyRef, inject, OnInit, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { AuditSummary } from '../../core/api.models';
import { AuditService } from '../../core/audit.service';
import { formatBrlCents, formatDateTimePtBr } from '../../core/money';
import { SessionService } from '../../core/session.service';
import { FocusOnRender } from '../../shared/focus-on-render';
import { SurfaceSheen } from '../../shared/surface-sheen';

@Component({
  selector: 'app-audit-page',
  imports: [RouterLink, FocusOnRender, SurfaceSheen],
  templateUrl: './audit-page.html',
  styleUrl: './audit-page.scss',
})
export class AuditPage implements OnInit {
  private readonly destroyRef = inject(DestroyRef);
  private readonly audit = inject(AuditService);
  protected readonly session = inject(SessionService);
  protected readonly formatDateTimePtBr = formatDateTimePtBr;
  protected readonly formatBrlCents = formatBrlCents;
  protected readonly count = new Intl.NumberFormat('pt-BR');
  protected readonly summary = signal<AuditSummary | null>(null);
  protected readonly loading = signal(false);
  protected readonly error = signal('');

  ngOnInit() {
    void this.refresh();
  }
  protected async refresh() {
    if (this.loading()) return;
    this.loading.set(true);
    this.error.set('');
    try {
      const summary = await this.audit.getSummary();
      if (this.destroyRef.destroyed) return;
      this.summary.set(summary);
    } catch {
      if (this.destroyRef.destroyed) return;
      this.error.set(
        this.summary()
          ? 'Não foi possível atualizar. Os dados da conferência anterior continuam visíveis.'
          : 'Não foi possível consultar a auditoria agora.',
      );
    } finally {
      if (!this.destroyRef.destroyed) this.loading.set(false);
    }
  }
}
