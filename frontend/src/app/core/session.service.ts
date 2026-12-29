import { DOCUMENT } from '@angular/common';
import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { computed, inject, Injectable, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { ProblemDetail, SignInPayload, SignUpPayload, UserProfile } from './api.models';

const XSRF_COOKIE_PATTERN = /(?:^|;\s*)XSRF-TOKEN=([^;]+)/;

@Injectable({ providedIn: 'root' })
export class SessionService {
  private readonly http = inject(HttpClient);
  private readonly document = inject(DOCUMENT);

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

  async startDemoSession(): Promise<UserProfile> {
    this.busy.set(true);
    try {
      await this.ensureCsrfToken();
      const profile = await firstValueFrom(this.http.post<UserProfile>('/api/demo-sessions', {}));
      this.user.set(profile);
      this.initialized.set(true);
      return profile;
    } finally {
      this.busy.set(false);
    }
  }

  async signIn(payload: SignInPayload): Promise<UserProfile> {
    this.busy.set(true);
    try {
      await this.ensureCsrfToken();
      const profile = await firstValueFrom(this.http.post<UserProfile>('/api/session', payload));
      this.user.set(profile);
      this.initialized.set(true);
      return profile;
    } finally {
      this.busy.set(false);
    }
  }

  async signUp(payload: SignUpPayload): Promise<UserProfile> {
    this.busy.set(true);
    try {
      await this.ensureCsrfToken();
      const profile = await firstValueFrom(this.http.post<UserProfile>('/api/users', payload));
      this.user.set(profile);
      this.initialized.set(true);
      return profile;
    } finally {
      this.busy.set(false);
    }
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

  private async ensureCsrfToken(): Promise<void> {
    const match = XSRF_COOKIE_PATTERN.exec(this.document.cookie);
    if (match && match[1].trim().length > 0) {
      return;
    }
    await firstValueFrom(this.http.get('/api/csrf'));
  }
}

export function mapApiError(error: unknown, { useServerDetail = true } = {}): string {
  if (!(error instanceof HttpErrorResponse)) {
    return 'Não foi possível concluir a ação. Tente novamente.';
  }

  const problem = error.error as ProblemDetail | null;
  const detail = useServerDetail && typeof problem?.detail === 'string' ? problem.detail : '';

  switch (error.status) {
    case 0:
      return 'Sem conexão com o servidor. Confira se a API está ligada e tente novamente.';
    case 400:
      return detail || 'Dados inválidos. Revise os campos e tente novamente.';
    case 401:
      return 'Apelido ou senha incorretos.';
    case 403:
      return 'Token de segurança expirado. Recarregue a ação e tente novamente.';
    case 404:
      return 'Registro não encontrado.';
    case 409:
      return 'Este apelido já está em uso. Escolha outro apelido fictício.';
    case 422:
      return detail || 'Operação recusada pelas regras da carteira.';
    case 429:
      return 'Muitas tentativas em sequência. Aguarde alguns segundos e tente novamente.';
    default:
      return 'Erro inesperado no servidor. Tente novamente em instantes.';
  }
}
