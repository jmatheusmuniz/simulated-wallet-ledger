import { Component, computed, effect, inject, OnInit, signal } from '@angular/core';
import { Router, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { SessionService } from './core/session.service';
import { Feedback } from './shared/feedback';
import { SimulationNotice } from './shared/simulation-notice/simulation-notice';

@Component({
  imports: [RouterOutlet, RouterLink, RouterLinkActive, SimulationNotice],
  selector: 'app-root',
  styleUrl: './app.scss',
  templateUrl: './app.html',
})
export class App implements OnInit {
  protected readonly session = inject(SessionService);
  private readonly router = inject(Router);
  protected readonly feedback = inject(Feedback);
  protected readonly navigation = this.router.lastSuccessfulNavigation;
  protected readonly pending = computed(
    () => this.session.busy() || !!this.router.currentNavigation(),
  );
  protected readonly signingOut = signal(false);
  protected readonly signOutFailed = signal(false);

  constructor() {
    effect(() => {
      if (this.session.isAuthenticated()) {
        this.signOutFailed.set(false);
      }
    });
  }

  ngOnInit() {
    void this.session.ensureLoaded().catch(() => null);
  }

  protected async signOut() {
    this.signingOut.set(true);
    this.feedback.message.set('');
    this.signOutFailed.set(false);
    try {
      await this.session.signOut();
      this.feedback.confirm('Sessão encerrada.');
    } catch {
      this.signOutFailed.set(true);
    } finally {
      this.signingOut.set(false);
    }
    await this.router.navigate(['/']);
  }
}
