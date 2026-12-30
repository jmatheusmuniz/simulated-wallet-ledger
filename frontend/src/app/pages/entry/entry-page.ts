import { Component, DestroyRef, inject, signal } from '@angular/core';
import { Router, RouterLink } from '@angular/router';
import { mapApiError, SessionService } from '../../core/session.service';
import { Landscape } from '../../shared/landscape/landscape';
import { Feedback } from '../../shared/feedback';
import { formatBrlCents, formatSignedBrl } from '../../core/money';
import { SimulationNotice } from '../../shared/simulation-notice/simulation-notice';
import { SurfaceSheen } from '../../shared/surface-sheen';

@Component({
  selector: 'app-entry-page',
  imports: [RouterLink, SimulationNotice, Landscape, SurfaceSheen],
  templateUrl: './entry-page.html',
  styleUrl: './entry-page.scss',
})
export class EntryPage {
  private readonly destroyRef = inject(DestroyRef);
  protected readonly session = inject(SessionService);
  private readonly router = inject(Router);
  private readonly feedback = inject(Feedback);
  protected readonly formatBrlCents = formatBrlCents;
  protected readonly amount = signal(5000);
  protected readonly formatSignedBrl = formatSignedBrl;
  protected readonly error = signal('');

  protected async startDemo() {
    if (this.session.busy()) return;
    this.error.set('');
    try {
      await this.session.startDemoSession();
      if (this.destroyRef.destroyed) return;
      this.feedback.confirm('Demonstração iniciada.');
      await this.router.navigate(['/inicio']);
    } catch (error) {
      if (this.destroyRef.destroyed) return;
      this.error.set(mapApiError(error));
    }
  }
}
