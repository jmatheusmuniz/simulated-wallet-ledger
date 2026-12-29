import { HttpClient, HttpErrorResponse, HttpXsrfTokenExtractor } from '@angular/common/http';
import { computed, inject, Injectable, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { SignInPayload, SignUpPayload, UserProfile } from './api.models';

@Injectable({ providedIn: 'root' })
export class SessionService {
  private readonly http = inject(HttpClient);
  private readonly xsrfTokenExtractor = inject(HttpXsrfTokenExtractor);

  readonly user = signal<UserProfile | null>(null);
  readonly initialized = signal(false);
  readonly busy = signal(false);
  readonly isAuthenticated = computed(() => this.user() !== null);

  private loadPromise: Promise<UserProfile | null> | null = null;

  ensureLoaded(): Promise<UserProfile | null> {
    if (this.initialized()) {
      return Promise.resolve(this.user());
    }
    if (this.loadPromise) {
      return this.loadPromise;
    }

    this.loadPromise = firstValueFrom(this.http.get<UserProfile>('/api/me'))
      .then((profile) => {
        if (this.initialized()) return this.user();
        this.user.set(profile);
        this.initialized.set(true);
        return profile;
      })
      .catch((error: unknown) => {
        if (this.initialized()) return this.user();
        if (error instanceof HttpErrorResponse && error.status === 401) {
          this.user.set(null);
          this.initialized.set(true);
          return null;
        }
        throw error;
      })
      .finally(() => {
        this.loadPromise = null;
      });

    return this.loadPromise;
  }

  async refreshProfile(): Promise<UserProfile> {
    // Ignore stale reads that finish after a newer session update.
    const previous = this.user();
    try {
      const profile = await firstValueFrom(this.http.get<UserProfile>('/api/me'));
      if (this.user() === previous) {
        this.user.set(profile);
        this.initialized.set(true);
      }
      return profile;
    } catch (error: unknown) {
      if (this.user() === previous && error instanceof HttpErrorResponse && error.status === 401) {
        this.user.set(null);
        this.initialized.set(true);
      }
      throw error;
    }
  }

  startDemoSession(): Promise<UserProfile> {
    return this.establishSession('/api/demo-sessions', {});
  }

  signIn(payload: SignInPayload): Promise<UserProfile> {
    return this.establishSession('/api/session', payload);
  }

  signUp(payload: SignUpPayload): Promise<UserProfile> {
    return this.establishSession('/api/users', payload);
  }

  async signOut(): Promise<void> {
    this.busy.set(true);
    try {
      await this.ensureCsrfToken();
      await firstValueFrom(this.http.delete<void>('/api/session'));
    } catch (error: unknown) {
      if (!(error instanceof HttpErrorResponse && error.status === 401)) {
        throw error;
      }
    } finally {
      this.user.set(null);
      this.initialized.set(true);
      this.busy.set(false);
    }
  }

  private async establishSession(url: string, body: unknown): Promise<UserProfile> {
    this.busy.set(true);
    try {
      await this.ensureCsrfToken();
      const profile = await firstValueFrom(this.http.post<UserProfile>(url, body));
      this.user.set(profile);
      this.initialized.set(true);
      return profile;
    } finally {
      this.busy.set(false);
    }
  }

  updateBalance(balanceCents: number): void {
    this.user.update((current) => (current ? { ...current, balanceCents } : current));
  }

  async ensureCsrfToken(force = false): Promise<void> {
    if (!force && this.xsrfTokenExtractor.getToken()?.trim()) {
      return;
    }
    await firstValueFrom(this.http.get('/api/csrf'));
  }
}

export function mapApiError(error: unknown): string {
  if (!(error instanceof HttpErrorResponse)) {
    return 'Não foi possível concluir a ação. Tente novamente.';
  }

  switch (error.status) {
    case 0:
      return 'Sem conexão com o servidor. Confira se a API está ligada e tente novamente.';
    case 400:
      return 'Dados inválidos. Revise os campos e tente novamente.';
    case 401:
      return 'Apelido ou senha incorretos.';
    case 403:
      return 'Token de segurança expirado. Recarregue a ação e tente novamente.';
    case 404:
      return 'Registro não encontrado.';
    case 409:
      return 'Este apelido já está em uso. Escolha outro apelido fictício.';
    case 422:
      return 'Operação recusada pelas regras da carteira.';
    case 429:
      return 'Muitas tentativas em sequência. Aguarde alguns segundos e tente novamente.';
    default:
      return 'Erro inesperado no servidor. Tente novamente em instantes.';
  }
}
