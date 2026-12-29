import { Component, inject, signal } from '@angular/core';
import { Router, RouterLink } from '@angular/router';
import { mapApiError, SessionService } from '../../core/session.service';
import { Landscape } from '../../shared/landscape/landscape';
import { Feedback } from '../../shared/feedback';
import { formatBrlCents, formatSignedBrl } from '../../core/money';
import { SimulationNotice } from '../../shared/simulation-notice/simulation-notice';

@Component({
  selector: 'app-entry-page',
  imports: [RouterLink, SimulationNotice, Landscape],
  templateUrl: './entry-page.html',
  styleUrl: './entry-page.scss',
})
export class EntryPage {
  protected readonly session = inject(SessionService);
  private readonly router = inject(Router);
  private readonly feedback = inject(Feedback);
  protected readonly formatBrlCents = formatBrlCents;
  protected readonly amount = signal(5000);
  protected readonly formatSignedBrl = formatSignedBrl;
  protected readonly error = signal('');

  protected async startDemo() {
    this.error.set('');
    try {
      await this.session.startDemoSession();
      this.feedback.confirm('Demonstração iniciada.');
      await this.router.navigate(['/inicio']);
    } catch (error) {
      this.error.set(mapApiError(error, { useServerDetail: false }));
    }
  }
}
