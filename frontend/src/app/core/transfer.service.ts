import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import {
  ContactView,
  CreateTransferPayload,
  TransferReceiptView,
  TransferResponse,
} from './api.models';
import { SessionService } from './session.service';

@Injectable({ providedIn: 'root' })
export class TransferService {
  private readonly http = inject(HttpClient);
  private readonly session = inject(SessionService);

  getContacts(): Promise<ContactView[]> {
    return firstValueFrom(this.http.get<ContactView[]>('/api/contacts'));
  }

  lookupRecipient(handle: string): Promise<ContactView> {
    const normalized = handle.trim().toLowerCase();
    return firstValueFrom(
      this.http.get<ContactView>(`/api/recipients/${encodeURIComponent(normalized)}`),
    );
  }

  async createTransfer(
    payload: CreateTransferPayload,
    idempotencyKey: string,
  ): Promise<{ receipt: TransferResponse; replayed: boolean }> {
    await this.session.ensureCsrfToken();
    try {
      const response = await firstValueFrom(
        this.http.post<TransferResponse>('/api/transfers', payload, {
          headers: { 'Idempotency-Key': idempotencyKey },
          observe: 'response',
        }),
      );
      if (!response.body) {
        throw new Error('Empty transfer response');
      }
      const replayed = response.headers.get('Idempotent-Replayed') === 'true';
      this.session.updateBalance(response.body.balanceAfterCents);
      return { receipt: response.body, replayed };
    } catch (error: unknown) {
      if (error instanceof HttpErrorResponse && error.status === 403) {
        await this.session.ensureCsrfToken(true).catch(() => {});
      }
      throw error;
    }
  }

  getReceipt(transactionId: string): Promise<TransferReceiptView> {
    return firstValueFrom(
      this.http.get<TransferReceiptView>(`/api/transfers/${encodeURIComponent(transactionId)}`),
    );
  }

  generateIdempotencyKey(): string {
    return crypto.randomUUID();
  }
}

export function mapTransferError(error: unknown): string {
  if (!(error instanceof HttpErrorResponse)) {
    return 'Não foi possível concluir a transferência. Tente novamente.';
  }

  switch (error.status) {
    case 0:
      return 'Sem conexão com o servidor. Confira se a API está ligada e tente novamente.';
    case 400:
      return 'Dados da transferência inválidos. Revise destinatário, valor e descrição.';
    case 401:
      return 'Sua sessão expirou. Entre novamente para continuar.';
    case 403:
      return 'Token de segurança expirado. Tente confirmar novamente.';
    case 404:
      return 'Destinatário não encontrado.';
    case 422: {
      const detail =
        typeof error.error?.detail === 'string' ? error.error.detail.toLowerCase() : '';
      if (detail.includes('insufficient')) {
        return 'Saldo fictício insuficiente para concluir esta transferência.';
      }
      if (detail.includes('idempotency')) {
        return 'Esta chave de segurança já foi usada com outros dados. Volte e revise os campos.';
      }
      return 'Operação recusada pelas regras da carteira.';
    }
    case 429:
      return 'Muitas tentativas em sequência. Aguarde alguns segundos e tente novamente.';
    default:
      return 'Erro inesperado no servidor. Tente novamente em instantes.';
  }
}
